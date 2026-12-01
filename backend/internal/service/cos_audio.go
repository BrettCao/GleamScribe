package service

import (
	"context"
	"crypto/subtle"
	"encoding/base64"
	"errors"
	"net"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"

	cos "github.com/tencentyun/cos-go-sdk-v5"
)

const speechPrefix = "shiguang-asr-temp/"
const speechMaxSize = int64(200 << 20)

func (s *Server) cosClient() (*cos.Client, error) {
	if s.settings.COSURL == "" || s.settings.COSSecretID == "" || s.settings.COSSecretKey == "" {
		return nil, errors.New("COS credentials unavailable")
	}
	u, e := url.Parse(s.settings.COSURL)
	if e != nil {
		return nil, e
	}
	return cos.NewClient(&cos.BaseURL{BucketURL: u}, &http.Client{Timeout: 20 * time.Second, Transport: &cos.AuthorizationTransport{SecretID: s.settings.COSSecretID, SecretKey: s.settings.COSSecretKey, SessionToken: s.settings.COSSessionToken, Transport: s.httpClient.Transport}}), nil
}

func (s *Server) cosQuery() url.Values {
	query := url.Values{}
	if s.settings.COSSessionToken != "" {
		query.Set("x-cos-security-token", s.settings.COSSessionToken)
	}
	return query
}

// Anonymous and signed-in clients both use narrowly scoped, rate-limited capabilities.
// Credentials and user-selected object names never leave or enter this endpoint.
func (s *Server) createSpeechUpload(w http.ResponseWriter, r *http.Request) {
	client, e := s.cosClient()
	if e != nil {
		problem(w, 503, "storage_unavailable", "语音临时存储尚未配置")
		return
	}
	var body struct {
		Size             int64  `json:"size"`
		Format           string `json:"format"`
		MD5              string `json:"md5"`
		UseCustomVolcKey bool   `json:"useCustomVolcKey"`
	}
	if !readJSON(w, r, &body) {
		return
	}
	sum, e := base64.StdEncoding.DecodeString(body.MD5)
	if body.Size <= 0 || body.Size > speechMaxSize || body.Format != "ogg" && body.Format != "wav" || e != nil || len(sum) != 16 {
		problem(w, 400, "invalid_audio", "音频大小、格式或校验信息无效")
		return
	}
	if !body.UseCustomVolcKey && s.settings.VolcASRKey == "" {
		problem(w, 503, "asr_unavailable", "请在服务配置中填写火山语音 API Key，或由后端管理员配置默认密钥")
		return
	}
	ip, _, e := net.SplitHostPort(r.RemoteAddr)
	if e != nil {
		ip = r.RemoteAddr
	}
	ipHash := digest(string(s.settings.EncryptionKey) + ip)
	now := s.now().Unix()
	expires := now + int64((6 * time.Hour).Seconds())
	s.audioMu.Lock()
	defer s.audioMu.Unlock()
	var active, total, count int64
	e = s.store.db.QueryRowContext(r.Context(), `SELECT COUNT(*) FROM speech_uploads WHERE ip_hash=$1 AND expires_at>$2 AND deleted_at=0`, ipHash, now).Scan(&active)
	if e == nil {
		e = s.store.db.QueryRowContext(r.Context(), `SELECT COALESCE(SUM(size),0) FROM speech_uploads WHERE expires_at>$1 AND deleted_at=0`, now).Scan(&total)
	}
	if e == nil {
		e = s.store.db.QueryRowContext(r.Context(), `SELECT COUNT(*) FROM speech_uploads WHERE ip_hash=$1 AND created_at>$2`, ipHash, now-3600).Scan(&count)
	}
	if e != nil {
		s.internal(w, e)
		return
	}
	if active >= 3 || total+body.Size > 2<<30 || count >= 60 {
		problem(w, 429, "audio_quota", "语音上传任务过多，请稍后重试")
		return
	}
	id, token := randomToken(24), randomToken(32)
	object := speechPrefix + id + "." + body.Format
	media := map[string]string{"ogg": "audio/ogg", "wav": "audio/wav"}[body.Format]
	headers := http.Header{"Content-Type": {media}, "Content-Md5": {body.MD5}, "Content-Length": {strconv.FormatInt(body.Size, 10)}}
	query := s.cosQuery()
	put, e := client.Object.GetPresignedURL(r.Context(), http.MethodPut, object, s.settings.COSSecretID, s.settings.COSSecretKey, 15*time.Minute, &cos.PresignedURLOptions{Header: &headers, Query: &query}, true)
	if e != nil {
		s.internal(w, e)
		return
	}
	get, e := client.Object.GetPresignedURL(r.Context(), http.MethodGet, object, s.settings.COSSecretID, s.settings.COSSecretKey, 6*time.Hour, &cos.PresignedURLOptions{Query: &query}, true)
	if e != nil {
		s.internal(w, e)
		return
	}
	_, e = s.store.db.ExecContext(r.Context(), `INSERT INTO speech_uploads(id,object_key,delete_hash,ip_hash,size,audio_format,created_at,expires_at,deleted_at) VALUES($1,$2,$3,$4,$5,$6,$7,$8,0)`, id, object, digest(token), ipHash, body.Size, body.Format, now, expires)
	if e != nil {
		s.internal(w, e)
		return
	}
	jsonResponse(w, 201, map[string]any{"id": id, "uploadUrl": put.String(), "downloadUrl": get.String(), "deleteToken": token, "expiresAt": expires, "headers": map[string]string{"Content-Type": media, "Content-MD5": body.MD5}})
}

func (s *Server) deleteCOSAudio(ctx context.Context, object string) error {
	if !strings.HasPrefix(object, speechPrefix) || strings.Contains(object, "..") {
		return errors.New("invalid temporary object")
	}
	client, e := s.cosClient()
	if e != nil {
		return e
	}
	response, e := client.Object.Delete(ctx, object)
	if response != nil && response.Body != nil {
		response.Body.Close()
	}
	return e
}
func (s *Server) deleteSpeechUpload(w http.ResponseWriter, r *http.Request) {
	id := r.PathValue("id")
	if len(id) != 32 {
		problem(w, 404, "not_found", "临时音频不存在")
		return
	}
	var object, hash string
	e := s.store.db.QueryRowContext(r.Context(), `SELECT object_key,delete_hash FROM speech_uploads WHERE id=$1`, id).Scan(&object, &hash)
	token := strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer ")
	actual := digest(token)
	if e != nil || len(token) > 200 || subtle.ConstantTimeCompare([]byte(hash), []byte(actual)) != 1 {
		problem(w, 404, "not_found", "临时音频不存在")
		return
	}
	if e = s.deleteCOSAudio(r.Context(), object); e != nil {
		problem(w, 502, "storage_unavailable", "临时音频清理失败，将自动重试")
		return
	}
	tx, e := s.store.db.BeginTx(r.Context(), nil)
	if e != nil {
		s.internal(w, e)
		return
	}
	defer tx.Rollback()
	_, e = tx.ExecContext(r.Context(), `UPDATE speech_uploads SET deleted_at=$1 WHERE id=$2`, s.now().Unix(), id)
	if e == nil {
		_, e = tx.ExecContext(r.Context(), `UPDATE speech_tasks SET status='cancelled',lease_until=0,volc_key_cipher=NULL WHERE id=$1 AND status NOT IN ('done','failed')`, id)
	}
	if e == nil {
		e = tx.Commit()
	}
	if e != nil {
		s.internal(w, e)
		return
	}
	w.WriteHeader(204)
}

// Expired uploads are removed even if the App was closed or the earlier deletion failed.
// Keep records until the PUT URL has expired, so an early-deleted object is swept again.
func (s *Server) CleanupSpeechUploads(ctx context.Context) error {
	if s.settings.COSURL == "" {
		return nil
	}
	now := s.now().Unix()
	rows, e := s.store.db.QueryContext(ctx, `SELECT id,object_key FROM speech_uploads WHERE (deleted_at<expires_at AND expires_at<=$1) OR (deleted_at=0 AND id IN (SELECT id FROM speech_tasks WHERE status IN ('done','failed','cancelled'))) LIMIT 100`, now)
	if e != nil {
		return e
	}
	type item struct{ id, key string }
	var pending []item
	for rows.Next() {
		var v item
		if e = rows.Scan(&v.id, &v.key); e != nil {
			rows.Close()
			return e
		}
		pending = append(pending, v)
	}
	e = rows.Err()
	rows.Close()
	if e != nil {
		return e
	}
	for _, v := range pending {
		if e = s.deleteCOSAudio(ctx, v.key); e != nil {
			return e
		}
		if _, e = s.store.db.ExecContext(ctx, `UPDATE speech_uploads SET deleted_at=$1 WHERE id=$2`, now, v.id); e != nil {
			return e
		}
	}
	_, e = s.store.db.ExecContext(ctx, `DELETE FROM speech_uploads WHERE created_at<$1 AND deleted_at>0`, now-7*86400)
	return e
}
