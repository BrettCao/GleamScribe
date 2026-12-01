package service

import (
	"context"
	"encoding/json"
	"io"
	"net/http"
	"strings"
	"testing"
	"time"
)

type speechTransport func(*http.Request) (*http.Response, error)

func (f speechTransport) RoundTrip(r *http.Request) (*http.Response, error) { return f(r) }
func speechResponse(r *http.Request, status int, code, body string) *http.Response {
	return &http.Response{StatusCode: status, Header: http.Header{"X-Api-Status-Code": {code}}, Body: io.NopCloser(strings.NewReader(body)), Request: r}
}
func setupSpeech(t *testing.T) (*fixture, *time.Time) {
	f := setup(t)
	f.s.settings.COSURL = "https://example-audio-1234567890.cos.ap-shanghai.myqcloud.com"
	f.s.settings.COSSecretID = "fake-cos-id"
	f.s.settings.COSSecretKey = "fake-cos-secret"
	f.s.settings.VolcASRKey = "fake-volc-key"
	now := time.Now()
	f.s.now = func() time.Time { return now }
	return f, &now
}
func speechTicket(t *testing.T, f *fixture) map[string]any {
	t.Helper()
	r := f.request("POST", "/api/v1/speech/uploads", "", map[string]any{"size": 1044, "format": "wav", "md5": "AAAAAAAAAAAAAAAAAAAAAA=="}, nil)
	if r.Code != 201 {
		t.Fatalf("ticket HTTP %d %s", r.Code, r.Body.String())
	}
	var ticket map[string]any
	if json.Unmarshal(r.Body.Bytes(), &ticket) != nil {
		t.Fatal("invalid ticket")
	}
	return ticket
}
func startSpeech(t *testing.T, f *fixture, ticket map[string]any) {
	t.Helper()
	id := ticket["id"].(string)
	token := ticket["deleteToken"].(string)
	r := f.request("POST", "/api/v1/speech/uploads/"+id+"/recognize", token, map[string]any{"channels": 1, "durationMs": 1000}, nil)
	if r.Code != 202 {
		t.Fatalf("start HTTP %d %s", r.Code, r.Body.String())
	}
}
func TestSpeechPrivateCOSAndDurablePolling(t *testing.T) {
	f, now := setupSpeech(t)
	submits, queries, deletes := 0, 0, 0
	var requestID string
	transport := speechTransport(func(r *http.Request) (*http.Response, error) {
		if strings.HasSuffix(r.URL.Host, "myqcloud.com") {
			if r.Header.Get("Authorization") == "" {
				t.Error("COS request is not signed")
			}
			if !strings.HasPrefix(r.URL.Path, "/"+speechPrefix) {
				t.Error("object outside temporary prefix")
			}
			if r.Method == "DELETE" {
				deletes++
				return speechResponse(r, 204, "", ""), nil
			}
			if r.Method == "HEAD" {
				return speechResponse(r, 200, "", ""), nil
			}
			t.Fatalf("unexpected COS method %s", r.Method)
		}
		if r.Header.Get("X-Api-Resource-Id") != "volc.seedasr.auc" || r.Header.Get("X-Api-Key") != "fake-volc-key" {
			t.Error("wrong ASR 2.0 credentials/resource")
		}
		if strings.HasSuffix(r.URL.Path, "submit") {
			submits++
			requestID = r.Header.Get("X-Api-Request-Id")
			var body map[string]any
			json.NewDecoder(r.Body).Decode(&body)
			options := body["request"].(map[string]any)
			if options["enable_speaker_info"] != true || options["show_utterances"] != true || options["enable_punc"] != true {
				t.Error("missing transcript layout options")
			}
			if !strings.Contains(body["audio"].(map[string]any)["url"].(string), "q-signature=") {
				t.Error("private download link is not signed")
			}
			return speechResponse(r, 200, "20000000", `{}`), nil
		}
		queries++
		if r.Header.Get("X-Api-Request-Id") != requestID {
			t.Error("query changed task ID")
		}
		if queries == 1 {
			return speechResponse(r, 200, "20000002", `{}`), nil
		}
		return speechResponse(r, 200, "20000000", `{"result":{"text":"persistent test transcript","utterances":[]}}`), nil
	})
	f.s.httpClient.Transport = transport
	ticket := speechTicket(t, f)
	encoded, _ := json.Marshal(ticket)
	if strings.Contains(string(encoded), "fake-cos-secret") || strings.Contains(string(encoded), "fake-volc-key") {
		t.Fatal("server credential escaped into ticket")
	}
	put := ticket["uploadUrl"].(string)
	if !strings.Contains(put, "content-length%3Bcontent-md5%3Bcontent-type%3Bhost") && !strings.Contains(put, "content-length;content-md5;content-type;host") {
		t.Fatalf("upload constraints not signed")
	}
	startSpeech(t, f, ticket)
	startSpeech(t, f, ticket)
	if e := f.s.ProcessSpeechQueue(context.Background()); e != nil {
		t.Fatal(e)
	}
	// Construct a fresh service against the same database: server restart.
	f.s = NewServer(f.store, f.s.vault, f.s.settings)
	f.s.httpClient.Transport = transport
	f.s.now = func() time.Time { return *now }
	f.h = f.s.Handler()
	*now = now.Add(2 * time.Second)
	if e := f.s.ProcessSpeechQueue(context.Background()); e != nil {
		t.Fatal(e)
	}
	*now = now.Add(6 * time.Second)
	if e := f.s.ProcessSpeechQueue(context.Background()); e != nil {
		t.Fatal(e)
	}
	if submits != 1 || queries != 2 || deletes != 1 {
		t.Fatalf("submit/query/delete=%d/%d/%d", submits, queries, deletes)
	}
	id := ticket["id"].(string)
	r := f.request("GET", "/api/v1/speech/uploads/"+id+"/task", ticket["deleteToken"].(string), nil, nil)
	if r.Code != 200 || !strings.Contains(r.Body.String(), "persistent test transcript") {
		t.Fatalf("result retrieval HTTP %d %s", r.Code, r.Body.String())
	}
	var cipher []byte
	f.store.db.QueryRow(`SELECT result_cipher FROM speech_tasks WHERE id=$1`, id).Scan(&cipher)
	if strings.Contains(string(cipher), "persistent test transcript") {
		t.Fatal("transcript stored in plaintext")
	}
	denied := f.request("GET", "/api/v1/speech/uploads/"+id+"/task", "wrong-token", nil, nil)
	if denied.Code != 404 {
		t.Fatal("wrong capability could read transcript")
	}
	startSpeech(t, f, ticket)
	*now = now.Add(time.Minute)
	f.s.ProcessSpeechQueue(context.Background())
	if submits != 1 {
		t.Fatal("completed task resubmitted")
	}
}

func TestSpeechRestartAfterAmbiguousSubmission(t *testing.T) {
	f, now := setupSpeech(t)
	submits, queries := 0, 0
	f.s.httpClient.Transport = speechTransport(func(r *http.Request) (*http.Response, error) {
		if strings.HasSuffix(r.URL.Host, "myqcloud.com") {
			return speechResponse(r, 200, "", ""), nil
		}
		if strings.HasSuffix(r.URL.Path, "submit") {
			submits++
			return nil, io.ErrUnexpectedEOF
		}
		queries++
		return speechResponse(r, 200, "20000003", `{}`), nil
	})
	ticket := speechTicket(t, f)
	startSpeech(t, f, ticket)
	f.s.ProcessSpeechQueue(context.Background())
	*now = now.Add(time.Minute)
	f.s.ProcessSpeechQueue(context.Background())
	if submits != 1 || queries != 1 {
		t.Fatalf("ambiguous submit was replayed: %d/%d", submits, queries)
	}
	id := ticket["id"].(string)
	r := f.request("GET", "/api/v1/speech/uploads/"+id+"/task", ticket["deleteToken"].(string), nil, nil)
	if !strings.Contains(r.Body.String(), `"status":"done"`) || !strings.Contains(r.Body.String(), `"text":""`) {
		t.Fatal("silence did not complete")
	}
}

func TestSpeechUsesEncryptedCustomKeyAcrossRestart(t *testing.T) {
	f, now := setupSpeech(t)
	f.s.settings.VolcASRKey = ""
	f.s.settings.COSSessionToken = "fake-session-token"
	const key = "fake-user-key"
	submits, queries := 0, 0
	transport := speechTransport(func(r *http.Request) (*http.Response, error) {
		if strings.HasSuffix(r.URL.Host, ".myqcloud.com") {
			return speechResponse(r, 200, "", ""), nil
		}
		if r.Header.Get("X-Api-Key") != key {
			t.Error("worker did not use the original custom key")
		}
		if strings.HasSuffix(r.URL.Path, "/submit") {
			submits++
			var body struct {
				Audio struct{ URL string }
			}
			if err := json.NewDecoder(r.Body).Decode(&body); err != nil ||
				!strings.Contains(body.Audio.URL, "x-cos-security-token=fake-session-token") {
				t.Error("temporary COS token missing from ASR download URL")
			}
			return speechResponse(r, 200, "20000000", `{}`), nil
		}
		queries++
		return speechResponse(r, 200, "20000000", `{"result":{"text":"test","utterances":[]}}`), nil
	})
	f.s.httpClient.Transport = transport
	uploadPath := "/api/v1/speech/uploads"
	body := map[string]any{"size": 1044, "format": "wav", "md5": "AAAAAAAAAAAAAAAAAAAAAA=="}
	if r := f.request("POST", uploadPath, "", body, nil); r.Code != 503 {
		t.Fatalf("upload without configured ASR: HTTP %d", r.Code)
	}
	body["useCustomVolcKey"] = true
	r := f.request("POST", uploadPath, "", body, nil)
	var cap struct{ ID, DeleteToken string }
	if r.Code != 201 || json.Unmarshal(r.Body.Bytes(), &cap) != nil {
		t.Fatalf("custom key upload: HTTP %d", r.Code)
	}
	path := uploadPath + "/" + cap.ID
	start := func(k string) int {
		r := f.request("POST", path+"/recognize", cap.DeleteToken, map[string]any{
			"channels": 1, "durationMs": 1000, "volcApiKey": k,
		}, nil)
		if strings.Contains(r.Body.String(), key) {
			t.Fatal("custom API key appeared in a response")
		}
		return r.Code
	}
	if start("invalid\r\nvalue") != 400 || start(key) != 202 || start("fake-replacement-key") != 202 {
		t.Fatal("custom key validation or idempotent start failed")
	}
	readKey := func() []byte {
		t.Helper()
		var cipher []byte
		if err := f.store.db.QueryRow(`SELECT volc_key_cipher FROM speech_tasks WHERE id=$1`, cap.ID).Scan(&cipher); err != nil {
			t.Fatal(err)
		}
		return cipher
	}
	cipher := readKey()
	plain, err := f.s.vault.Open(cap.ID, speechKeyPurpose, cipher)
	if err != nil || string(plain) != key || strings.Contains(string(cipher), key) {
		t.Fatal("original custom key was not stored with authenticated encryption")
	}
	if err := f.s.ProcessSpeechQueue(context.Background()); err != nil {
		t.Fatal(err)
	}
	f.s = NewServer(f.store, f.s.vault, f.s.settings)
	f.s.httpClient.Transport = transport
	f.s.now = func() time.Time { return *now }
	*now = now.Add(2 * time.Second)
	if err := f.s.ProcessSpeechQueue(context.Background()); err != nil {
		t.Fatal(err)
	}
	if submits != 1 || queries != 1 || len(readKey()) != 0 {
		t.Fatal("custom-key task did not complete and clear the credential")
	}
}

func TestSpeechExpiredAudioCleanupAndQuota(t *testing.T) {
	f, now := setupSpeech(t)
	deletes := 0
	f.s.httpClient.Transport = speechTransport(func(r *http.Request) (*http.Response, error) {
		if r.Method == "DELETE" {
			deletes++
		}
		return speechResponse(r, 204, "", ""), nil
	})
	for i := 0; i < 3; i++ {
		speechTicket(t, f)
	}
	r := f.request("POST", "/api/v1/speech/uploads", "", map[string]any{"size": 100, "format": "wav", "md5": "AAAAAAAAAAAAAAAAAAAAAA=="}, nil)
	if r.Code != 429 {
		t.Fatal("outstanding upload quota ignored")
	}
	*now = now.Add(7 * time.Hour)
	if e := f.s.CleanupSpeechUploads(context.Background()); e != nil {
		t.Fatal(e)
	}
	if deletes != 3 {
		t.Fatalf("expired files not removed: %d", deletes)
	}
	if e := f.s.CleanupSpeechUploads(context.Background()); e != nil {
		t.Fatal(e)
	}
	if deletes != 3 {
		t.Fatal("cleanup repeats already expired deletions")
	}
}
