package service

import (
	"bytes"
	"context"
	"crypto/rand"
	"crypto/subtle"
	"database/sql"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"
	"time"

	cos "github.com/tencentyun/cos-go-sdk-v5"
)

const speechKeyPurpose = "speech-volc-key"

type speechUpload struct {
	id, key, format string
	expires         int64
	deleted         int64
}

func (s *Server) speechCapability(w http.ResponseWriter, r *http.Request) (speechUpload, bool) {
	var v speechUpload
	var hash string
	id := r.PathValue("id")
	token := strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer ")
	if len(id) != 32 || len(token) != 43 {
		problem(w, 404, "not_found", "临时音频不存在")
		return v, false
	}
	e := s.store.db.QueryRowContext(r.Context(), `SELECT id,object_key,audio_format,expires_at,deleted_at,delete_hash FROM speech_uploads WHERE id=$1 AND created_at>$2`, id, s.now().Unix()-7*86400).Scan(&v.id, &v.key, &v.format, &v.expires, &v.deleted, &hash)
	actual := digest(token)
	if e != nil || subtle.ConstantTimeCompare([]byte(hash), []byte(actual)) != 1 {
		problem(w, 404, "not_found", "临时音频不存在")
		return v, false
	}
	return v, true
}
func speechUUID() string {
	var b [16]byte
	if _, e := rand.Read(b[:]); e != nil {
		panic(e)
	}
	b[6] = (b[6] & 15) | 64
	b[8] = (b[8] & 63) | 128
	return fmt.Sprintf("%x-%x-%x-%x-%x", b[:4], b[4:6], b[6:8], b[8:10], b[10:])
}
func (s *Server) recognizeSpeechUpload(w http.ResponseWriter, r *http.Request) {
	upload, ok := s.speechCapability(w, r)
	if !ok {
		return
	}
	var body struct {
		Channels   int    `json:"channels"`
		Duration   int64  `json:"durationMs"`
		VolcAPIKey string `json:"volcApiKey"`
	}
	if !readJSON(w, r, &body) {
		return
	}
	if body.Channels < 1 || body.Channels > 2 || body.Duration <= 0 || body.Duration > 18_000_000 {
		problem(w, 400, "invalid_audio", "音频声道数或时长无效")
		return
	}
	// Idempotent start: an App retry can only retrieve the existing task.
	var existing string
	if e := s.store.db.QueryRowContext(r.Context(), `SELECT status FROM speech_tasks WHERE id=$1`, upload.id).Scan(&existing); e == nil {
		jsonResponse(w, 202, map[string]string{"status": existing})
		return
	} else if e != sql.ErrNoRows {
		s.internal(w, e)
		return
	}
	var keyCipher []byte
	if body.VolcAPIKey != "" {
		if len(body.VolcAPIKey) > 512 || strings.ContainsFunc(body.VolcAPIKey, func(c rune) bool { return c < '!' || c > '~' }) {
			problem(w, 400, "invalid_asr_key", "火山 API Key 格式无效")
			return
		}
		keyCipher = s.vault.Seal(upload.id, speechKeyPurpose, []byte(body.VolcAPIKey))
	} else if s.settings.VolcASRKey == "" {
		problem(w, 503, "asr_unavailable", "请在服务配置中填写火山语音 API Key，或由后端管理员配置默认密钥")
		return
	}
	if upload.deleted > 0 || upload.expires <= s.now().Unix() {
		problem(w, 409, "audio_expired", "临时音频已过期，请重新上传")
		return
	}
	client, e := s.cosClient()
	if e != nil {
		s.internal(w, e)
		return
	}
	head, e := client.Object.Head(r.Context(), upload.key, nil)
	if head != nil && head.Body != nil {
		head.Body.Close()
	}
	if e != nil {
		problem(w, 409, "audio_missing", "请先完成音频上传")
		return
	}
	tx, e := s.store.db.BeginTx(r.Context(), nil)
	if e != nil {
		s.internal(w, e)
		return
	}
	defer tx.Rollback()
	e = tx.QueryRowContext(r.Context(), `SELECT expires_at,deleted_at FROM speech_uploads WHERE id=$1`+s.store.lock(), upload.id).Scan(&upload.expires, &upload.deleted)
	if e == sql.ErrNoRows || e == nil && (upload.deleted > 0 || upload.expires <= s.now().Unix()) {
		problem(w, 409, "audio_expired", "临时音频已过期，请重新上传")
		return
	}
	if e != nil {
		s.internal(w, e)
		return
	}
	now := s.now().UnixMilli()
	_, e = tx.ExecContext(r.Context(), `INSERT INTO speech_tasks(id,request_id,status,channels,duration_ms,next_poll,created_at,updated_at,volc_key_cipher) VALUES($1,$2,'queued',$3,$4,$5,$5,$5,$6) ON CONFLICT(id) DO NOTHING`, upload.id, speechUUID(), body.Channels, body.Duration, now, keyCipher)
	if e == nil {
		e = tx.Commit()
	}
	if e != nil {
		s.internal(w, e)
		return
	}
	jsonResponse(w, 202, map[string]string{"status": "queued"})
}
func (s *Server) getSpeechTask(w http.ResponseWriter, r *http.Request) {
	upload, ok := s.speechCapability(w, r)
	if !ok {
		return
	}
	var status, code string
	var cipher []byte
	var updated int64
	e := s.store.db.QueryRowContext(r.Context(), `SELECT status,status_code,result_cipher,updated_at FROM speech_tasks WHERE id=$1`, upload.id).Scan(&status, &code, &cipher, &updated)
	if e == sql.ErrNoRows {
		problem(w, 404, "task_missing", "识别任务尚未创建")
		return
	}
	if e != nil {
		s.internal(w, e)
		return
	}
	response := map[string]any{"status": status, "code": code, "updatedAt": updated}
	if status == "done" {
		plain, e := s.vault.Open(upload.id, "speech-result", cipher)
		if e != nil {
			s.internal(w, e)
			return
		}
		response["response"] = json.RawMessage(plain)
	}
	jsonResponse(w, 200, response)
}

type speechWork struct {
	id, request, status, object, format string
	channels, attempts                  int
	created, lease                      int64
	keyCipher                           []byte
}

func (s *Server) claimSpeech(ctx context.Context) (speechWork, error) {
	now := s.now().UnixMilli()
	var v speechWork
	e := s.store.db.QueryRowContext(ctx, `SELECT t.id,t.request_id,t.status,u.object_key,u.audio_format,t.channels,t.attempts,t.created_at,t.volc_key_cipher FROM speech_tasks t JOIN speech_uploads u ON u.id=t.id WHERE t.status IN ('queued','submitting','processing') AND t.next_poll<=$1 AND t.lease_until<=$1 AND ($2 OR t.volc_key_cipher IS NOT NULL) ORDER BY t.next_poll LIMIT 1`, now, s.settings.VolcASRKey != "").Scan(&v.id, &v.request, &v.status, &v.object, &v.format, &v.channels, &v.attempts, &v.created, &v.keyCipher)
	if e != nil {
		return v, e
	}
	v.lease = now + 60000
	result, e := s.store.db.ExecContext(ctx, `UPDATE speech_tasks SET lease_until=$1,status=CASE WHEN status='queued' THEN 'submitting' ELSE status END WHERE id=$2 AND lease_until<=$3 AND status IN ('queued','submitting','processing')`, v.lease, v.id, now)
	if e != nil {
		return v, e
	}
	count, _ := result.RowsAffected()
	if count != 1 {
		return v, sql.ErrNoRows
	}
	return v, nil
}
func (s *Server) updateSpeech(ctx context.Context, v speechWork, status, code string, next time.Duration, cipher []byte) error {
	now := s.now().UnixMilli()
	_, e := s.store.db.ExecContext(ctx, `UPDATE speech_tasks SET status=$1,status_code=$2,next_poll=$3,lease_until=0,attempts=attempts+1,result_cipher=$4,updated_at=$5,volc_key_cipher=CASE WHEN $1 IN ('done','failed','cancelled') THEN NULL ELSE volc_key_cipher END WHERE id=$6 AND lease_until=$7 AND status!='cancelled'`, status, code, now+next.Milliseconds(), cipher, now, v.id, v.lease)
	return e
}
func (s *Server) speechExchange(ctx context.Context, operation, id, apiKey string, body any) (string, json.RawMessage, error) {
	data, e := json.Marshal(body)
	if e != nil {
		return "", nil, e
	}
	request, e := http.NewRequestWithContext(ctx, http.MethodPost, "https://openspeech.bytedance.com/api/v3/auc/bigmodel/"+operation, bytes.NewReader(data))
	if e != nil {
		return "", nil, e
	}
	request.Header.Set("Content-Type", "application/json")
	request.Header.Set("X-Api-Key", apiKey)
	request.Header.Set("X-Api-Resource-Id", "volc.seedasr.auc")
	request.Header.Set("X-Api-Request-Id", id)
	request.Header.Set("X-Api-Sequence", "-1")
	response, e := s.httpClient.Do(request)
	if e != nil {
		return "", nil, e
	}
	defer response.Body.Close()
	code := response.Header.Get("X-Api-Status-Code")
	if response.StatusCode == 401 || response.StatusCode == 403 {
		return "auth_denied", nil, nil
	}
	if response.StatusCode == 429 || response.StatusCode >= 500 {
		return "", nil, fmt.Errorf("retryable speech response")
	}
	if response.StatusCode != 200 {
		return "http_error", nil, nil
	}
	raw, e := io.ReadAll(io.LimitReader(response.Body, 8_000_001))
	if e != nil {
		return "", nil, e
	}
	if len(raw) > 8_000_000 || len(raw) > 0 && !json.Valid(raw) {
		return "invalid_response", nil, nil
	}
	if len(raw) == 0 {
		raw = []byte(`{}`)
	}
	if code == "" {
		return "invalid_response", nil, nil
	}
	return code, raw, nil
}
func (s *Server) ProcessSpeechQueue(ctx context.Context) error {
	// One worker owns each lease. Restarted 'submitting' jobs query their saved ID,
	// rather than resubmitting an ambiguous HTTP request and charging twice.
	for n := 0; n < 2; n++ {
		v, e := s.claimSpeech(ctx)
		if e == sql.ErrNoRows {
			return nil
		}
		if e != nil {
			return e
		}
		if s.now().UnixMilli()-v.created > int64((6 * time.Hour).Milliseconds()) {
			if e = s.updateSpeech(ctx, v, "failed", "processing_timeout", 0, nil); e != nil {
				return e
			}
			continue
		}
		apiKey := s.settings.VolcASRKey
		if len(v.keyCipher) != 0 {
			plain, err := s.vault.Open(v.id, speechKeyPurpose, v.keyCipher)
			if err != nil {
				if e = s.updateSpeech(ctx, v, "failed", "asr_key_unavailable", 0, nil); e != nil {
					return e
				}
				continue
			}
			apiKey = string(plain)
		}
		operation := "query"
		var payload any = map[string]any{}
		if v.status == "queued" {
			operation = "submit"
			client, err := s.cosClient()
			if err != nil {
				return err
			}
			query := s.cosQuery()
			link, err := client.Object.GetPresignedURL(ctx, http.MethodGet, v.object, s.settings.COSSecretID, s.settings.COSSecretKey, 6*time.Hour, &cos.PresignedURLOptions{Query: &query}, true)
			if err != nil {
				return err
			}
			codec := "raw"
			if v.format == "ogg" {
				codec = "opus"
			}
			payload = map[string]any{"user": map[string]string{"uid": "shiguang"}, "audio": map[string]any{"url": link.String(), "format": v.format, "codec": codec, "rate": 16000, "bits": 16, "channel": v.channels}, "request": map[string]any{"model_name": "bigmodel", "enable_itn": true, "enable_punc": true, "enable_ddc": false, "show_utterances": true, "enable_speaker_info": true}}
		}
		code, raw, err := s.speechExchange(ctx, operation, v.request, apiKey, payload)
		if err != nil {
			delay := time.Duration(min(60, 5+v.attempts*5)) * time.Second
			if e = s.updateSpeech(ctx, v, "processing", "network_retry", delay, nil); e != nil {
				return e
			}
			continue
		}
		if operation == "submit" && code == "20000000" {
			var reply struct {
				ID string `json:"task_id"`
			}
			_ = json.Unmarshal(raw, &reply)
			if reply.ID != "" && len(reply.ID) < 200 {
				_, e = s.store.db.ExecContext(ctx, `UPDATE speech_tasks SET request_id=$1 WHERE id=$2 AND lease_until=$3`, reply.ID, v.id, v.lease)
				if e != nil {
					return e
				}
			}
			if e = s.updateSpeech(ctx, v, "processing", code, time.Second, nil); e != nil {
				return e
			}
			continue
		}
		if code == "20000001" || code == "20000002" {
			if e = s.updateSpeech(ctx, v, "processing", code, 5*time.Second, nil); e != nil {
				return e
			}
			continue
		}
		if operation == "query" && (code == "20000000" || code == "20000003") {
			var result map[string]json.RawMessage
			if json.Unmarshal(raw, &result) != nil {
				code = "invalid_response"
			} else {
				if code == "20000003" && result["result"] == nil {
					result["result"] = json.RawMessage(`{"text":"","utterances":[]}`)
					raw, _ = json.Marshal(result)
				}
				if result["result"] != nil {
					if e = s.updateSpeech(ctx, v, "done", code, 0, s.vault.Seal(v.id, "speech-result", raw)); e != nil {
						return e
					}
					_ = s.CleanupSpeechUploads(ctx)
					continue
				}
				code = "invalid_response"
			}
		}
		if e = s.updateSpeech(ctx, v, "failed", code, 0, nil); e != nil {
			return e
		}
		_ = s.CleanupSpeechUploads(ctx)
	}
	return nil
}
