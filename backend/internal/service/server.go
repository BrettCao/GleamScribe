package service

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"net"
	"net/http"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"
	"unicode"
	"unicode/utf8"
)

type Server struct {
	store      *Store
	vault      *Vault
	settings   Settings
	httpClient *http.Client
	now        func() time.Time
	dummyHash  string
	authSlots  chan struct{}
	limits     *limiter
	audioMu    sync.Mutex
}

func NewServer(store *Store, vault *Vault, settings Settings) *Server {
	return &Server{store: store, vault: vault, settings: settings, httpClient: &http.Client{Timeout: 20 * time.Second, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}, now: time.Now, dummyHash: passwordHash(randomToken(24)), authSlots: make(chan struct{}, 4), limits: &limiter{items: map[string]bucket{}}}
}

type identityKey struct{}

func identity(r *http.Request) Session { return r.Context().Value(identityKey{}).(Session) }
func jsonResponse(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}
func problem(w http.ResponseWriter, status int, code, message string) {
	jsonResponse(w, status, map[string]any{"error": map[string]string{"code": code, "message": message}, "requestId": w.Header().Get("X-Request-Id")})
}
func readJSON(w http.ResponseWriter, r *http.Request, v any) bool {
	if !strings.HasPrefix(strings.ToLower(r.Header.Get("Content-Type")), "application/json") {
		problem(w, 415, "unsupported_media_type", "请使用 application/json")
		return false
	}
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	decoder := json.NewDecoder(r.Body)
	decoder.DisallowUnknownFields()
	if err := decoder.Decode(v); err != nil {
		problem(w, 400, "invalid_body", "请求内容无效或超过大小限制")
		return false
	}
	var tail any
	if decoder.Decode(&tail) != io.EOF {
		problem(w, 400, "invalid_body", "请求必须只有一个 JSON 对象")
		return false
	}
	return true
}
func (s *Server) Handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /healthz", func(w http.ResponseWriter, r *http.Request) { jsonResponse(w, 200, map[string]string{"status": "ok"}) })
	mux.HandleFunc("GET /readyz", func(w http.ResponseWriter, r *http.Request) {
		ctx, cancel := context.WithTimeout(r.Context(), 2*time.Second)
		defer cancel()
		if s.store.Ping(ctx) != nil {
			problem(w, 503, "not_ready", "数据库暂不可用")
			return
		}
		jsonResponse(w, 200, map[string]string{"status": "ready"})
	})
	mux.HandleFunc("POST /api/v1/auth/register", s.authGuard(s.register))
	mux.HandleFunc("POST /api/v1/auth/login", s.authGuard(s.login))
	mux.HandleFunc("POST /api/v1/auth/refresh", s.authGuard(s.refresh))
	mux.HandleFunc("POST /api/v1/auth/logout", s.authorized(s.logout))
	mux.HandleFunc("POST /api/v1/auth/password", s.authorized(s.authGuard(s.changePassword)))
	mux.HandleFunc("GET /api/v1/users/me", s.authorized(s.me))
	mux.HandleFunc("PATCH /api/v1/users/me", s.authorized(s.updateMe))
	mux.HandleFunc("DELETE /api/v1/users/me", s.authorized(s.authGuard(s.deleteMe)))
	mux.HandleFunc("GET /api/v1/users/me/config", s.authorized(s.getConfig))
	mux.HandleFunc("PUT /api/v1/users/me/config", s.authorized(s.putConfig))
	mux.HandleFunc("POST /api/v1/agent/tasks", s.authorized(s.createTask))
	mux.HandleFunc("GET /api/v1/agent/tasks", s.authorized(s.listTasks))
	mux.HandleFunc("GET /api/v1/agent/tasks/{id}", s.authorized(s.getTask))
	mux.HandleFunc("POST /api/v1/agent/tasks/{id}/cancel", s.authorized(s.cancelTask))
	mux.HandleFunc("POST /callbacks/agent/tasks/{id}", s.taskCallback)
	mux.HandleFunc("POST /api/v1/agent/oauth/{provider}/start", s.authorized(s.startOAuth))
	mux.HandleFunc("GET /api/v1/agent/oauth/flows/{id}", s.authorized(s.flowStatus))
	mux.HandleFunc("GET /callbacks/oauth/{provider}", s.oauthCallback)
	mux.HandleFunc("GET /api/v1/agent/connections", s.authorized(s.connections))
	mux.HandleFunc("POST /api/v1/speech/uploads/{id}/recognize", s.authGuard(s.recognizeSpeechUpload))
	mux.HandleFunc("GET /api/v1/speech/uploads/{id}/task", s.getSpeechTask)
	mux.HandleFunc("POST /api/v1/speech/uploads", s.authGuard(s.createSpeechUpload))
	mux.HandleFunc("DELETE /api/v1/speech/uploads/{id}", s.authGuard(s.deleteSpeechUpload))
	mux.HandleFunc("DELETE /api/v1/agent/connections/{id}", s.authorized(s.disconnect))
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) { problem(w, 404, "not_found", "接口不存在") })
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-Request-Id", randomToken(12))
		w.Header().Set("Cache-Control", "no-store")
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("Referrer-Policy", "no-referrer")
		w.Header().Set("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'")
		defer func() {
			if recover() != nil {
				slog.Error("request failed", "requestId", w.Header().Get("X-Request-Id"))
				problem(w, 500, "internal_error", "服务暂不可用")
			}
		}()
		ctx, cancel := context.WithTimeout(r.Context(), 25*time.Second)
		defer cancel()
		mux.ServeHTTP(w, r.WithContext(ctx))
	})
}
func (s *Server) internal(w http.ResponseWriter, err error) {
	slog.Error("storage operation failed", "requestId", w.Header().Get("X-Request-Id"))
	problem(w, 500, "internal_error", "服务暂不可用")
}
func (s *Server) authorized(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		header := r.Header.Get("Authorization")
		if !strings.HasPrefix(header, "Bearer ") || len(header) > 256 {
			problem(w, 401, "unauthorized", "请重新登录")
			return
		}
		v, e := s.store.Session(r.Context(), digest(strings.TrimPrefix(header, "Bearer ")), s.now().Unix())
		if errors.Is(e, sql.ErrNoRows) {
			problem(w, 401, "unauthorized", "登录已失效，请重新登录")
			return
		}
		if e != nil {
			s.internal(w, e)
			return
		}
		next(w, r.WithContext(context.WithValue(r.Context(), identityKey{}, v)))
	}
}

type bucket struct {
	at     time.Time
	tokens float64
}
type limiter struct {
	mu    sync.Mutex
	items map[string]bucket
}

func (l *limiter) allow(key string, now time.Time) bool {
	l.mu.Lock()
	defer l.mu.Unlock()
	if len(l.items) >= 10000 {
		for k, b := range l.items {
			if now.Sub(b.at) > 5*time.Minute {
				delete(l.items, k)
			}
		}
		if _, exists := l.items[key]; !exists && len(l.items) >= 10000 {
			return false
		}
	}
	b, ok := l.items[key]
	if !ok {
		b = bucket{now, 20}
	}
	b.tokens = min(20, b.tokens+max(0, now.Sub(b.at).Seconds())/3)
	b.at = now
	allowed := b.tokens >= 1
	if allowed {
		b.tokens--
	}
	l.items[key] = b
	return allowed
}
func (s *Server) authGuard(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		ip, _, e := net.SplitHostPort(r.RemoteAddr)
		if e != nil {
			ip = r.RemoteAddr
		}
		if !s.limits.allow(ip, s.now()) {
			w.Header().Set("Retry-After", "60")
			problem(w, 429, "rate_limited", "操作过于频繁，请稍后重试")
			return
		}
		select {
		case s.authSlots <- struct{}{}:
			defer func() { <-s.authSlots }()
		default:
			problem(w, 429, "busy", "请稍后重试")
			return
		}
		next(w, r)
	}
}

var usernamePattern = regexp.MustCompile(`^[\p{L}\p{N}_][\p{L}\p{N}_.-]{1,63}$`)

func validPassword(value string) bool {
	n := utf8.RuneCountInString(value)
	if n < 6 || n > 128 || len(value) > 1024 {
		return false
	}
	var letter, digit bool
	for _, r := range value {
		letter = letter || (r >= 'a' && r <= 'z') || (r >= 'A' && r <= 'Z')
		digit = digit || (r >= '0' && r <= '9')
	}
	return letter && digit
}
func (s *Server) newTokens(owner string) (Tokens, Session) {
	now := s.now().Unix()
	t := Tokens{AccessToken: randomToken(32), RefreshToken: randomToken(32), TokenType: "Bearer", ExpiresIn: 900}
	v := Session{ID: randomToken(18), UserID: owner, AccessHash: digest(t.AccessToken), RefreshHash: digest(t.RefreshToken), AccessExpiresAt: now + 900, RefreshExpiresAt: now + 30*24*3600, CreatedAt: now}
	return t, v
}
func (s *Server) register(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Username   string `json:"username"`
		Password   string `json:"password"`
		AvatarSeed string `json:"avatarSeed"`
	}
	if !readJSON(w, r, &body) {
		return
	}
	body.Username = strings.TrimSpace(body.Username)
	if !usernamePattern.MatchString(body.Username) {
		problem(w, 400, "validation_failed", "用户名需为 2–64 个字符，支持中文、字母、数字及 _.-，不能以点或短横线开头")
		return
	}
	if !validPassword(body.Password) {
		problem(w, 400, "validation_failed", "密码需为 6–128 位，包含字母和数字")
		return
	}
	if body.AvatarSeed != "" && !validAvatarSeed(body.AvatarSeed) {
		problem(w, 400, "validation_failed", "头像参数格式错误")
		return
	}
	seed := strings.ToLower(body.AvatarSeed)
	if seed == "" {
		seed = newAvatarSeed()
	}
	u := User{ID: randomToken(18), Username: body.Username, PasswordHash: passwordHash(body.Password), AvatarSeed: seed, CreatedAt: s.now().UnixMilli()}
	tokens, session := s.newTokens(u.ID)
	if e := s.store.CreateAccount(r.Context(), u, session); errors.Is(e, ErrConflict) {
		problem(w, 409, "username_taken", "用户名已被使用")
		return
	} else if e != nil {
		s.internal(w, e)
		return
	}
	tokens.User = u
	jsonResponse(w, 201, tokens)
}
func (s *Server) login(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Username string `json:"username"`
		Password string `json:"password"`
	}
	if !readJSON(w, r, &body) {
		return
	}
	body.Username = strings.TrimSpace(body.Username)
	if len(body.Username) > 256 || len(body.Password) > 1024 {
		problem(w, 401, "invalid_credentials", "用户名或密码错误")
		return
	}
	u, e := s.store.UserByName(r.Context(), body.Username)
	if e != nil && !errors.Is(e, sql.ErrNoRows) {
		s.internal(w, e)
		return
	}
	hash := u.PasswordHash
	if e != nil {
		hash = s.dummyHash
	}
	matches := passwordMatches(hash, body.Password)
	if e != nil || !matches {
		problem(w, 401, "invalid_credentials", "用户名或密码错误")
		return
	}
	tokens, v := s.newTokens(u.ID)
	if e = s.store.NewSession(r.Context(), v, u.PasswordHash); errors.Is(e, ErrConflict) {
		problem(w, 401, "invalid_credentials", "用户名或密码错误")
		return
	} else if e != nil {
		s.internal(w, e)
		return
	}
	tokens.User = u
	jsonResponse(w, 200, tokens)
}
func (s *Server) refresh(w http.ResponseWriter, r *http.Request) {
	var body struct {
		RefreshToken string `json:"refreshToken"`
	}
	if !readJSON(w, r, &body) {
		return
	}
	if len(body.RefreshToken) != 43 {
		problem(w, 401, "invalid_refresh_token", "登录已失效")
		return
	}
	tokens, replacement := s.newTokens("")
	owner, e := s.store.Rotate(r.Context(), digest(body.RefreshToken), replacement, s.now().Unix())
	if errors.Is(e, sql.ErrNoRows) {
		problem(w, 401, "invalid_refresh_token", "登录已失效")
		return
	}
	if e != nil {
		s.internal(w, e)
		return
	}
	u, e := s.store.UserByID(r.Context(), owner)
	if e != nil {
		s.internal(w, e)
		return
	}
	tokens.User = u
	jsonResponse(w, 200, tokens)
}
func (s *Server) logout(w http.ResponseWriter, r *http.Request) {
	if e := s.store.Logout(r.Context(), identity(r).ID); e != nil {
		s.internal(w, e)
		return
	}
	w.WriteHeader(204)
}
func (s *Server) me(w http.ResponseWriter, r *http.Request) {
	u, e := s.store.UserByID(r.Context(), identity(r).UserID)
	if e != nil {
		s.internal(w, e)
		return
	}
	jsonResponse(w, 200, u)
}
func (s *Server) updateMe(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Gender   *string `json:"gender"`
		Birthday *string `json:"birthday"`
		Region   *string `json:"region"`
	}
	if !readJSON(w, r, &body) {
		return
	}
	if body.Gender == nil && body.Birthday == nil && body.Region == nil {
		problem(w, 400, "validation_failed", "请至少填写一项个人资料")
		return
	}
	if body.Gender != nil && (*body.Gender != "" && *body.Gender != "male" && *body.Gender != "female" && *body.Gender != "unspecified") {
		problem(w, 400, "validation_failed", "请选择 male、female 或 unspecified")
		return
	}
	if body.Birthday != nil && *body.Birthday != "" {
		day, e := time.Parse("2006-01-02", *body.Birthday)
		if e != nil || day.Year() < 1900 || day.Format("2006-01-02") > s.now().In(time.FixedZone("UTC+8", 8*3600)).Format("2006-01-02") {
			problem(w, 400, "validation_failed", "生日须为 1900 年至今天的有效日期（YYYY-MM-DD）")
			return
		}
	}
	if body.Region != nil {
		value := strings.TrimSpace(*body.Region)
		if utf8.RuneCountInString(value) > 100 || strings.IndexFunc(value, unicode.IsControl) >= 0 {
			problem(w, 400, "validation_failed", "地区最多 100 字，不能含控制字符")
			return
		}
		body.Region = &value
	}
	if e := s.store.UpdateUser(r.Context(), identity(r).UserID, body.Gender, body.Birthday, body.Region); e != nil {
		s.internal(w, e)
		return
	}
	u, e := s.store.UserByID(r.Context(), identity(r).UserID)
	if e != nil {
		s.internal(w, e)
		return
	}
	jsonResponse(w, 200, u)
}
func (s *Server) changePassword(w http.ResponseWriter, r *http.Request) {
	var body struct {
		CurrentPassword string `json:"currentPassword"`
		NewPassword     string `json:"newPassword"`
	}
	if !readJSON(w, r, &body) {
		return
	}
	if !validPassword(body.NewPassword) || len(body.CurrentPassword) > 1024 {
		problem(w, 400, "validation_failed", "新密码需为 6–128 位，包含字母和数字")
		return
	}
	u, e := s.store.UserByID(r.Context(), identity(r).UserID)
	if e != nil {
		s.internal(w, e)
		return
	}
	if !passwordMatches(u.PasswordHash, body.CurrentPassword) {
		problem(w, 401, "invalid_credentials", "当前密码错误")
		return
	}
	if e = s.store.ChangePassword(r.Context(), u.ID, u.PasswordHash, passwordHash(body.NewPassword)); errors.Is(e, ErrConflict) {
		problem(w, 409, "conflict", "账号状态已改变，请重新登录")
		return
	} else if e != nil {
		s.internal(w, e)
		return
	}
	w.WriteHeader(204)
}
func (s *Server) deleteMe(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Password string `json:"password"`
	}
	if !readJSON(w, r, &body) {
		return
	}
	u, e := s.store.UserByID(r.Context(), identity(r).UserID)
	if e != nil {
		s.internal(w, e)
		return
	}
	if len(body.Password) > 1024 || !passwordMatches(u.PasswordHash, body.Password) {
		problem(w, 401, "invalid_credentials", "密码错误")
		return
	}
	if e = s.store.DeleteUser(r.Context(), u.ID, u.PasswordHash); e != nil {
		s.internal(w, e)
		return
	}
	w.WriteHeader(204)
}
func (s *Server) getConfig(w http.ResponseWriter, r *http.Request) {
	owner := identity(r).UserID
	rev, at, cipher, e := s.store.GetConfig(r.Context(), owner)
	if errors.Is(e, sql.ErrNoRows) {
		w.Header().Set("ETag", `"0"`)
		jsonResponse(w, 200, ConfigDocument{Data: json.RawMessage(`{}`)})
		return
	}
	if e != nil {
		s.internal(w, e)
		return
	}
	plain, e := s.vault.Open(owner, "config", cipher)
	if e != nil {
		s.internal(w, e)
		return
	}
	w.Header().Set("ETag", `"`+strconv.FormatInt(rev, 10)+`"`)
	jsonResponse(w, 200, ConfigDocument{rev, at, plain})
}
func (s *Server) putConfig(w http.ResponseWriter, r *http.Request) {
	header := r.Header.Get("If-Match")
	if header == "" {
		problem(w, 428, "precondition_required", "请提供配置版本 If-Match")
		return
	}
	rev, e := strconv.ParseInt(strings.Trim(header, `"`), 10, 64)
	if e != nil || rev < 0 || rev >= 1<<62 {
		problem(w, 400, "invalid_revision", "配置版本无效")
		return
	}
	var body struct {
		Data json.RawMessage `json:"data"`
	}
	if !readJSON(w, r, &body) {
		return
	}
	var obj map[string]json.RawMessage
	if len(body.Data) == 0 || json.Unmarshal(body.Data, &obj) != nil || obj == nil {
		problem(w, 400, "validation_failed", "data 必须是 JSON 对象")
		return
	}
	owner := identity(r).UserID
	now := s.now().UnixMilli()
	if e = s.store.PutConfig(r.Context(), owner, rev, now, s.vault.Seal(owner, "config", body.Data)); errors.Is(e, ErrConflict) {
		problem(w, 409, "revision_conflict", "配置已在其他设备修改，请重新读取后合并")
		return
	} else if e != nil {
		s.internal(w, e)
		return
	}
	w.Header().Set("ETag", `"`+strconv.FormatInt(rev+1, 10)+`"`)
	jsonResponse(w, 200, ConfigDocument{rev + 1, now, body.Data})
}
