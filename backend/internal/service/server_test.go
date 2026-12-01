package service

import (
	"bytes"
	"context"
	"crypto/sha256"
	"database/sql"
	"encoding/base64"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"
)

type fixture struct {
	t     *testing.T
	s     *Server
	h     http.Handler
	store *Store
}

func setup(t *testing.T) *fixture {
	t.Helper()
	dsn := "sqlite:" + filepath.Join(t.TempDir(), "test.db")
	if v := os.Getenv("TEST_DATABASE_URL"); v != "" {
		dsn = v
	}
	store, e := OpenStore(context.Background(), dsn)
	if e != nil {
		t.Fatal(e)
	}
	t.Cleanup(func() { store.Close() })
	vault, e := NewVault(bytes.Repeat([]byte{7}, 32))
	if e != nil {
		t.Fatal(e)
	}
	s := NewServer(store, vault, Settings{PublicURL: "https://api.example.test", Providers: map[string]Provider{}})
	return &fixture{t, s, s.Handler(), store}
}
func (f *fixture) request(method, path, token string, body any, headers map[string]string) *httptest.ResponseRecorder {
	f.t.Helper()
	var data []byte
	if body != nil {
		var e error
		data, e = json.Marshal(body)
		if e != nil {
			f.t.Fatal(e)
		}
	}
	r := httptest.NewRequest(method, path, bytes.NewReader(data))
	r.Header.Set("Content-Type", "application/json")
	if token != "" {
		r.Header.Set("Authorization", "Bearer "+token)
	}
	for k, v := range headers {
		r.Header.Set(k, v)
	}
	w := httptest.NewRecorder()
	f.h.ServeHTTP(w, r)
	return w
}
func expect(t *testing.T, w *httptest.ResponseRecorder, status int) {
	t.Helper()
	if w.Code != status {
		t.Fatalf("status %d, expected %d: %s", w.Code, status, w.Body.String())
	}
}
func (f *fixture) account() Tokens {
	f.t.Helper()
	name := "test_" + randomToken(8)
	name = strings.ReplaceAll(name, "-", "a")
	w := f.request("POST", "/api/v1/auth/register", "", map[string]string{"username": name, "password": "test-password-123"}, nil)
	expect(f.t, w, 201)
	var tokens Tokens
	if e := json.Unmarshal(w.Body.Bytes(), &tokens); e != nil {
		f.t.Fatal(e)
	}
	f.t.Cleanup(func() { _, _ = f.store.db.Exec("DELETE FROM users WHERE id=$1", tokens.User.ID) })
	return tokens
}
func TestAccountsAndSessions(t *testing.T) {
	f := setup(t)
	a := f.account()
	if a.User.Gender != "" || a.User.PasswordHash != "" {
		t.Fatal("unexpected public user data")
	}
	w := f.request("GET", "/api/v1/users/me", a.AccessToken, nil, nil)
	expect(t, w, 200)
	var public map[string]any
	_ = json.Unmarshal(w.Body.Bytes(), &public)
	for _, name := range []string{"password", "passwordHash", "displayName"} {
		if _, ok := public[name]; ok {
			t.Fatal("unwanted profile field", name)
		}
	}
	expect(t, f.request("POST", "/api/v1/auth/register", "", map[string]string{"username": strings.ToUpper(a.User.Username), "password": "another-password-1"}, nil), 409)
	expect(t, f.request("POST", "/api/v1/auth/login", "", map[string]string{"username": a.User.Username, "password": "incorrect-password"}, nil), 401)
	expect(t, f.request("POST", "/api/v1/auth/login", "", map[string]string{"username": "missing_user", "password": "incorrect-password"}, nil), 401)
	login := f.request("POST", "/api/v1/auth/login", "", map[string]string{"username": strings.ToUpper(a.User.Username), "password": "test-password-123"}, nil)
	expect(t, login, 200)
	var other Tokens
	_ = json.Unmarshal(login.Body.Bytes(), &other)
	expect(t, f.request("PATCH", "/api/v1/users/me", a.AccessToken, map[string]string{"gender": "female"}, nil), 200)
	expect(t, f.request("PATCH", "/api/v1/users/me", a.AccessToken, map[string]string{"birthday": "2000-01-01"}, nil), 200)
	expect(t, f.request("PATCH", "/api/v1/users/me", a.AccessToken, map[string]string{"gender": "invalid"}, nil), 400)
	refresh := f.request("POST", "/api/v1/auth/refresh", "", map[string]string{"refreshToken": a.RefreshToken}, nil)
	expect(t, refresh, 200)
	var rotated Tokens
	_ = json.Unmarshal(refresh.Body.Bytes(), &rotated)
	expect(t, f.request("GET", "/api/v1/users/me", a.AccessToken, nil, nil), 401)
	expect(t, f.request("POST", "/api/v1/auth/refresh", "", map[string]string{"refreshToken": a.RefreshToken}, nil), 401)
	expect(t, f.request("GET", "/api/v1/users/me", rotated.AccessToken, nil, nil), 200)
	expect(t, f.request("POST", "/api/v1/auth/logout", rotated.AccessToken, nil, nil), 204)
	expect(t, f.request("GET", "/api/v1/users/me", rotated.AccessToken, nil, nil), 401)
	expect(t, f.request("POST", "/api/v1/auth/password", other.AccessToken, map[string]string{"currentPassword": "test-password-123", "newPassword": "replacement-password-1"}, nil), 204)
	expect(t, f.request("GET", "/api/v1/users/me", other.AccessToken, nil, nil), 401)
	expect(t, f.request("POST", "/api/v1/auth/refresh", "", map[string]string{"refreshToken": other.RefreshToken}, nil), 401)
	var hash string
	if e := f.store.db.QueryRow("SELECT password_hash FROM users WHERE id=$1", a.User.ID).Scan(&hash); e != nil {
		t.Fatal(e)
	}
	if strings.Contains(hash, "replacement-password-1") || !passwordMatches(hash, "replacement-password-1") {
		t.Fatal("password hashing failed")
	}
}
func TestProfileFields(t *testing.T) {
	f := setup(t)
	a, b := f.account(), f.account()
	path := "/api/v1/users/me"
	read := func(token string) User {
		w := f.request("GET", path, token, nil, nil)
		expect(t, w, 200)
		var u User
		if e := json.Unmarshal(w.Body.Bytes(), &u); e != nil {
			t.Fatal(e)
		}
		return u
	}
	expect(t, f.request("PATCH", path, a.AccessToken, map[string]string{"gender": "female", "birthday": "2000-02-29", "region": "中国香港"}, nil), 200)
	expect(t, f.request("PATCH", path, a.AccessToken, map[string]string{"region": " 中国大陆 "}, nil), 200)
	u := read(a.AccessToken)
	if u.Gender != "female" || u.Birthday != "2000-02-29" || u.Region != "中国大陆" {
		t.Fatalf("profile partial update lost fields: %+v", u)
	}
	if other := read(b.AccessToken); other.Birthday != "" || other.Region != "" {
		t.Fatal("profile leaked to another user")
	}
	for _, body := range []map[string]string{{"birthday": "2001-02-29"}, {"birthday": "2000-2-01"}, {"birthday": "1899-12-31"}, {"birthday": "2999-01-01"}, {"region": strings.Repeat("地", 101)}, {"region": "a\nb"}, {}} {
		expect(t, f.request("PATCH", path, a.AccessToken, body, nil), 400)
	}
	if read(a.AccessToken).Birthday != "2000-02-29" {
		t.Fatal("invalid update changed birthday")
	}
	expect(t, f.request("PATCH", path, "", map[string]string{"birthday": "2000-01-01"}, nil), 401)
	expect(t, f.request("PATCH", path, a.AccessToken, map[string]string{"birthday": "", "region": ""}, nil), 200)
	if u = read(a.AccessToken); u.Birthday != "" || u.Region != "" || u.Gender != "female" {
		t.Fatal("clear failed or changed unrelated field")
	}
}
func TestProfileMigrationPreservesLegacyUser(t *testing.T) {
	if os.Getenv("TEST_DATABASE_URL") != "" {
		t.Skip("SQLite legacy migration")
	}
	file := filepath.Join(t.TempDir(), "legacy.db")
	db, e := sql.Open("sqlite", file)
	if e != nil {
		t.Fatal(e)
	}
	for _, q := range schema {
		if _, e = db.Exec(q); e != nil {
			db.Close()
			t.Fatal(e)
		}
	}
	_, e = db.Exec(`INSERT INTO users(id,username,username_normalized,password_hash,gender,created_at) VALUES('legacy','Legacy','legacy','hash','male',123)`)
	if e != nil {
		t.Fatal(e)
	}
	db.Close()
	var savedAvatar string
	for i := 0; i < 2; i++ {
		store, e := OpenStore(context.Background(), "sqlite:"+file)
		if e != nil {
			t.Fatal(e)
		}
		u, e := store.UserByID(context.Background(), "legacy")
		store.Close()
		if e != nil || u.Username != "Legacy" || u.Gender != "male" || u.Birthday != "" || u.Region != "" {
			t.Fatalf("legacy migration failed: %+v %v", u, e)
		}
		if !validAvatarSeed(u.AvatarSeed) || (i > 0 && u.AvatarSeed != savedAvatar) {
			t.Fatal("legacy avatar missing or changed on restart")
		}
		savedAvatar = u.AvatarSeed
	}
}
func TestAvatarRegistrationAndPersistence(t *testing.T) {
	f := setup(t)
	a, b := f.account(), f.account()
	if !validAvatarSeed(a.User.AvatarSeed) || !validAvatarSeed(b.User.AvatarSeed) || a.User.AvatarSeed == b.User.AvatarSeed {
		t.Fatal("server avatar assignment failed")
	}
	name := "avatar_" + randomToken(8)
	const seed = "fedcba9876543210"
	w := f.request("POST", "/api/v1/auth/register", "", map[string]string{"username": name, "password": "avatar-test-password1", "avatarSeed": strings.ToUpper(seed)}, nil)
	expect(t, w, 201)
	var account Tokens
	if e := json.Unmarshal(w.Body.Bytes(), &account); e != nil {
		t.Fatal(e)
	}
	t.Cleanup(func() { _, _ = f.store.db.Exec("DELETE FROM users WHERE id=$1", account.User.ID) })
	if account.User.AvatarSeed != seed {
		t.Fatal("guest avatar not preserved")
	}
	expect(t, f.request("PATCH", "/api/v1/users/me", account.AccessToken, map[string]string{"avatarSeed": "0123456789abcdef"}, nil), 400)
	expect(t, f.request("PATCH", "/api/v1/users/me", account.AccessToken, map[string]string{"gender": "male"}, nil), 200)
	w = f.request("POST", "/api/v1/auth/refresh", "", map[string]string{"refreshToken": account.RefreshToken}, nil)
	expect(t, w, 200)
	if e := json.Unmarshal(w.Body.Bytes(), &account); e != nil {
		t.Fatal(e)
	}
	if account.User.AvatarSeed != seed {
		t.Fatal("refresh changed avatar")
	}
	expect(t, f.request("POST", "/api/v1/auth/logout", account.AccessToken, nil, nil), 204)
	w = f.request("POST", "/api/v1/auth/login", "", map[string]string{"username": name, "password": "avatar-test-password1"}, nil)
	expect(t, w, 200)
	if e := json.Unmarshal(w.Body.Bytes(), &account); e != nil {
		t.Fatal(e)
	}
	if account.User.AvatarSeed != seed {
		t.Fatal("login changed avatar")
	}
	for _, bad := range []string{"123", "xxxxxxxxxxxxxxxx", strings.Repeat("a", 17)} {
		expect(t, f.request("POST", "/api/v1/auth/register", "", map[string]string{"username": "invalid_" + randomToken(6), "password": "avatar-test-password1", "avatarSeed": bad}, nil), 400)
	}
}
func TestConfigurationOwnershipEncryptionAndConflicts(t *testing.T) {
	f := setup(t)
	a, b := f.account(), f.account()
	document := map[string]any{"data": map[string]any{"agents": map[string]any{"selected": "agent1", "configs": []any{map[string]string{"id": "agent1", "apiKey": "private-test-credential"}}}}}
	expect(t, f.request("PUT", "/api/v1/users/me/config", a.AccessToken, document, nil), 428)
	first := f.request("PUT", "/api/v1/users/me/config", a.AccessToken, document, map[string]string{"If-Match": `"0"`})
	expect(t, first, 200)
	if first.Header().Get("ETag") != `"1"` {
		t.Fatal("missing revision")
	}
	_, _, cipher, e := f.store.GetConfig(context.Background(), a.User.ID)
	if e != nil {
		t.Fatal(e)
	}
	if bytes.Contains(cipher, []byte("private-test-credential")) {
		t.Fatal("plaintext configuration")
	}
	if _, e = f.s.vault.Open(b.User.ID, "config", cipher); e == nil {
		t.Fatal("ciphertext owner not bound")
	}
	second := f.request("GET", "/api/v1/users/me/config", b.AccessToken, nil, nil)
	expect(t, second, 200)
	if strings.Contains(second.Body.String(), "private-test-credential") {
		t.Fatal("cross-user config exposed")
	}
	expect(t, f.request("PUT", "/api/v1/users/me/config", a.AccessToken, document, map[string]string{"If-Match": "0"}), 409)
	var wg sync.WaitGroup
	statuses := make(chan int, 2)
	for i := 0; i < 2; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			statuses <- f.request("PUT", "/api/v1/users/me/config", a.AccessToken, document, map[string]string{"If-Match": "1"}).Code
		}()
	}
	wg.Wait()
	close(statuses)
	successes, conflicts := 0, 0
	for status := range statuses {
		if status == 200 {
			successes++
		}
		if status == 409 {
			conflicts++
		}
	}
	if successes != 1 || conflicts != 1 {
		t.Fatalf("lost update: %d success, %d conflict", successes, conflicts)
	}
	expect(t, f.request("GET", "/api/v1/users/me/config", "", nil, nil), 401)
	expect(t, f.request("DELETE", "/api/v1/users/me", a.AccessToken, map[string]string{"password": "test-password-123"}, nil), 204)
	var count int
	if e = f.store.db.QueryRow("SELECT count(*) FROM user_configs WHERE user_id=$1", a.User.ID).Scan(&count); e != nil || count != 0 {
		t.Fatal("account deletion did not remove config")
	}
}
func TestSessionExpiryAndPasswordRace(t *testing.T) {
	f := setup(t)
	a := f.account()
	u, e := f.store.UserByID(context.Background(), a.User.ID)
	if e != nil {
		t.Fatal(e)
	}
	base := f.s.now()
	f.s.now = func() time.Time { return base.Add(16 * time.Minute) }
	expect(t, f.request("GET", "/api/v1/users/me", a.AccessToken, nil, nil), 401)
	expect(t, f.request("POST", "/api/v1/auth/refresh", "", map[string]string{"refreshToken": a.RefreshToken}, nil), 200)
	_, replacement := f.s.newTokens(u.ID)
	newHash := passwordHash("replacement-password")
	if e = f.store.ChangePassword(context.Background(), u.ID, u.PasswordHash, newHash); e != nil {
		t.Fatal(e)
	}
	if e = f.store.NewSession(context.Background(), replacement, u.PasswordHash); e != ErrConflict {
		t.Fatal("stale password login recreated session", e)
	}
}
func TestAgentCallbackSigningReplayAndOwnership(t *testing.T) {
	f := setup(t)
	a, b := f.account(), f.account()
	payload := map[string]any{"agentId": "agent1", "input": map[string]string{"text": "private-test-input"}, "consentToCloud": true}
	expect(t, f.request("POST", "/api/v1/agent/tasks", a.AccessToken, map[string]any{"agentId": "agent1", "input": "text"}, nil), 400)
	w := f.request("POST", "/api/v1/agent/tasks", a.AccessToken, payload, nil)
	expect(t, w, 201)
	var created struct {
		Task   Task   `json:"task"`
		Secret string `json:"callbackSecret"`
	}
	_ = json.Unmarshal(w.Body.Bytes(), &created)
	path := "/callbacks/agent/tasks/" + created.Task.ID
	event := TaskEvent{Status: "succeeded", Result: json.RawMessage(`{"summary":"private-test-summary","tags":["test"]}`)}
	body, _ := json.Marshal(event)
	timestamp := strconv.FormatInt(f.s.now().Unix(), 10)
	eventID := "result-1"
	headers := map[string]string{"X-Callback-Timestamp": timestamp, "X-Callback-Event-Id": eventID, "X-Callback-Signature": callbackSignature(created.Secret, timestamp, eventID, body)}
	expect(t, f.request("GET", "/api/v1/agent/tasks/"+created.Task.ID, b.AccessToken, nil, nil), 404)
	expect(t, f.request("POST", path, "", event, nil), 401)
	stale := strconv.FormatInt(f.s.now().Unix()-301, 10)
	bad := map[string]string{"X-Callback-Timestamp": stale, "X-Callback-Event-Id": eventID, "X-Callback-Signature": callbackSignature(created.Secret, stale, eventID, body)}
	expect(t, f.request("POST", path, "", event, bad), 401)
	expect(t, f.request("POST", path, "", event, headers), 200)
	repeat := f.request("POST", path, "", event, headers)
	expect(t, repeat, 200)
	if !strings.Contains(repeat.Body.String(), `"duplicate":true`) {
		t.Fatal("retry was not idempotent")
	}
	changed := TaskEvent{Status: "running"}
	changedBody, _ := json.Marshal(changed)
	headers["X-Callback-Signature"] = callbackSignature(created.Secret, timestamp, eventID, changedBody)
	expect(t, f.request("POST", path, "", changed, headers), 409)
	headers["X-Callback-Event-Id"] = "late-event"
	headers["X-Callback-Signature"] = callbackSignature(created.Secret, timestamp, "late-event", changedBody)
	expect(t, f.request("POST", path, "", changed, headers), 409)
	result := f.request("GET", "/api/v1/agent/tasks/"+created.Task.ID, a.AccessToken, nil, nil)
	expect(t, result, 200)
	if !strings.Contains(result.Body.String(), "private-test-summary") || strings.Contains(result.Body.String(), created.Secret) || strings.Contains(result.Body.String(), "private-test-input") {
		t.Fatal("incorrect task representation")
	}
	tsk, e := f.store.Task(context.Background(), created.Task.ID, a.User.ID)
	if e != nil {
		t.Fatal(e)
	}
	for _, cipher := range [][]byte{tsk.ResultCipher, tsk.InputCipher, tsk.CallbackCipher} {
		if bytes.Contains(cipher, []byte("private-test")) || bytes.Contains(cipher, []byte(created.Secret)) {
			t.Fatal("plaintext task secret")
		}
	}
	w = f.request("POST", "/api/v1/agent/tasks", a.AccessToken, payload, nil)
	expect(t, w, 201)
	_ = json.Unmarshal(w.Body.Bytes(), &created)
	expect(t, f.request("POST", "/api/v1/agent/tasks/"+created.Task.ID+"/cancel", a.AccessToken, nil, nil), 204)
	body, _ = json.Marshal(event)
	headers["X-Callback-Event-Id"] = "cancelled-result"
	headers["X-Callback-Signature"] = callbackSignature(created.Secret, timestamp, "cancelled-result", body)
	expect(t, f.request("POST", "/callbacks/agent/tasks/"+created.Task.ID, "", event, headers), 409)
}
func TestOAuthPKCEStateAndEncryptedTokens(t *testing.T) {
	f := setup(t)
	a, b := f.account(), f.account()
	var expectedChallenge string
	var exchanges int
	upstream := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		exchanges++
		if r.Method != "POST" {
			t.Error("token exchange must use POST")
		}
		_ = r.ParseForm()
		verifier := r.Form.Get("code_verifier")
		sum := sha256.Sum256([]byte(verifier))
		if base64.RawURLEncoding.EncodeToString(sum[:]) != expectedChallenge || r.Form.Get("redirect_uri") != "https://api.example.test/callbacks/oauth/test" {
			t.Error("invalid PKCE or redirect")
		}
		jsonResponse(w, 200, map[string]any{"access_token": "private-upstream-token", "refresh_token": "private-refresh-token", "token_type": "Bearer", "expires_in": 3600})
	}))
	defer upstream.Close()
	f.s.httpClient = upstream.Client()
	f.s.settings.Providers["test"] = Provider{ClientID: "registered-client", AuthorizeURL: upstream.URL + "/authorize", TokenURL: upstream.URL + "/token", Scopes: []string{"read"}}
	expect(t, f.request("POST", "/api/v1/agent/oauth/codex/start", a.AccessToken, map[string]string{"agentId": "agent1"}, nil), 503)
	w := f.request("POST", "/api/v1/agent/oauth/test/start", a.AccessToken, map[string]string{"agentId": "agent1"}, nil)
	expect(t, w, 201)
	var start struct {
		FlowID string `json:"flowId"`
		URL    string `json:"authorizationUrl"`
	}
	_ = json.Unmarshal(w.Body.Bytes(), &start)
	authorization, _ := url.Parse(start.URL)
	state := authorization.Query().Get("state")
	expectedChallenge = authorization.Query().Get("code_challenge")
	expect(t, f.request("GET", "/api/v1/agent/oauth/flows/"+start.FlowID, b.AccessToken, nil, nil), 404)
	expect(t, f.request("GET", "/callbacks/oauth/test?state="+randomToken(32)+"&code=anything", "", nil, nil), 400)
	callback := "/callbacks/oauth/test?state=" + url.QueryEscape(state) + "&code=valid-code"
	expect(t, f.request("GET", callback, "", nil, nil), 200)
	expect(t, f.request("GET", callback, "", nil, nil), 400)
	if exchanges != 1 {
		t.Fatal("authorization code was exchanged more than once")
	}
	status := f.request("GET", "/api/v1/agent/oauth/flows/"+start.FlowID, a.AccessToken, nil, nil)
	expect(t, status, 200)
	if !strings.Contains(status.Body.String(), "succeeded") {
		t.Fatal("missing OAuth success")
	}
	connections := f.request("GET", "/api/v1/agent/connections", a.AccessToken, nil, nil)
	expect(t, connections, 200)
	if strings.Contains(connections.Body.String(), "private-") {
		t.Fatal("upstream token exposed")
	}
	var cipher []byte
	if e := f.store.db.QueryRow("SELECT token_cipher FROM agent_connections WHERE user_id=$1", a.User.ID).Scan(&cipher); e != nil {
		t.Fatal(e)
	}
	if bytes.Contains(cipher, []byte("private-")) {
		t.Fatal("plaintext upstream token")
	}
	plain, e := f.s.vault.Open(a.User.ID, "connection:test:agent1", cipher)
	if e != nil || !bytes.Contains(plain, []byte("private-upstream-token")) {
		t.Fatal("upstream token storage failed")
	}
}
func TestValidationAndLimits(t *testing.T) {
	f := setup(t)
	expect(t, f.request("POST", "/api/v1/auth/register", "", map[string]string{"username": "ab", "password": "weak"}, nil), 400)
	expect(t, f.request("POST", "/api/v1/auth/register", "", map[string]string{"username": "valid_name", "password": "valid-password", "email": "not-supported@example.test"}, nil), 400)
	for i := 0; i < 18; i++ {
		_ = f.request("POST", "/api/v1/auth/login", "", map[string]string{}, nil)
	}
	expect(t, f.request("POST", "/api/v1/auth/login", "", map[string]string{}, nil), 429)
	expect(t, f.request("GET", "/readyz", "", nil, nil), 200)
}
func TestPersistenceAndVaultIntegrity(t *testing.T) {
	path := "sqlite:" + filepath.Join(t.TempDir(), "persistent.db")
	store, e := OpenStore(context.Background(), path)
	if e != nil {
		t.Fatal(e)
	}
	owner := User{ID: randomToken(18), Username: "persistent", PasswordHash: passwordHash("persistent-password"), CreatedAt: 1}
	session := Session{ID: randomToken(18), UserID: owner.ID, AccessHash: randomToken(32), RefreshHash: randomToken(32), AccessExpiresAt: 100, RefreshExpiresAt: 200}
	if e = store.CreateAccount(context.Background(), owner, session); e != nil {
		t.Fatal(e)
	}
	vault, _ := NewVault(bytes.Repeat([]byte{8}, 32))
	cipher := vault.Seal(owner.ID, "config", []byte(`{"value":"persistent"}`))
	if e = store.PutConfig(context.Background(), owner.ID, 0, 1, cipher); e != nil {
		t.Fatal(e)
	}
	store.Close()
	store, e = OpenStore(context.Background(), path)
	if e != nil {
		t.Fatal(e)
	}
	defer store.Close()
	_, _, stored, e := store.GetConfig(context.Background(), owner.ID)
	if e != nil {
		t.Fatal(e)
	}
	plain, e := vault.Open(owner.ID, "config", stored)
	if e != nil || !bytes.Contains(plain, []byte("persistent")) {
		t.Fatal("persistence failed")
	}
	stored[len(stored)-1] ^= 1
	if _, e = vault.Open(owner.ID, "config", stored); e == nil {
		t.Fatal("tampering accepted")
	}
	wrong, _ := NewVault(bytes.Repeat([]byte{9}, 32))
	if _, e = wrong.Open(owner.ID, "config", cipher); e == nil {
		t.Fatal("wrong master key accepted")
	}
}
func TestSettingsRejectUnsafeProduction(t *testing.T) {
	t.Setenv("ALLOW_INSECURE_HTTP", "true")
	t.Setenv("DATA_ENCRYPTION_KEY", base64.StdEncoding.EncodeToString(bytes.Repeat([]byte{1}, 32)))
	t.Setenv("APP_MODE", "production")
	t.Setenv("DATABASE_URL", "postgres://example.invalid/test")
	t.Setenv("PUBLIC_BASE_URL", "http://127.0.0.1:8080")
	if _, e := LoadSettings(); e == nil {
		t.Fatal("production plaintext public callback accepted")
	}
	t.Setenv("PUBLIC_BASE_URL", "https://api.example.test")
	t.Setenv("OAUTH_PROVIDERS_JSON", `{"test":{"clientId":"registered","authorizeUrl":"http://unsafe.test/auth","tokenUrl":"https://safe.test/token"}}`)
	if _, e := LoadSettings(); e == nil {
		t.Fatal("insecure provider accepted")
	}
	t.Setenv("OAUTH_PROVIDERS_JSON", "{}")
	if _, e := LoadSettings(); e != nil {
		t.Fatal(e)
	}
}

func TestExplicitPublicHTTP(t *testing.T) {
	t.Setenv("DATA_ENCRYPTION_KEY", base64.StdEncoding.EncodeToString(bytes.Repeat([]byte{1}, 32)))
	t.Setenv("APP_MODE", "development")
	t.Setenv("DATABASE_URL", "sqlite:data/test.db")
	t.Setenv("OAUTH_PROVIDERS_JSON", "{}")
	t.Setenv("PUBLIC_BASE_URL", "http://192.0.2.10")
	t.Setenv("ALLOW_INSECURE_HTTP", "false")
	if _, e := LoadSettings(); e == nil {
		t.Fatal("public HTTP needs explicit opt-in")
	}
	t.Setenv("ALLOW_INSECURE_HTTP", "true")
	if _, e := LoadSettings(); e != nil {
		t.Fatal(e)
	}
	for _, invalid := range []string{"http://name:example@192.0.2.10", "http://192.0.2.10?test=1", "http://192.0.2.10#fragment", "ftp://192.0.2.10"} {
		t.Setenv("PUBLIC_BASE_URL", invalid)
		if _, e := LoadSettings(); e == nil {
			t.Fatalf("invalid public URL accepted: %s", invalid)
		}
	}
}

// Keep the same integration suite usable against an explicitly supplied, isolated
// PostgreSQL test database. Never point TEST_DATABASE_URL at production.
