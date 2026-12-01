package service

import (
	"crypto/sha256"
	"database/sql"
	"encoding/base64"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/url"
	"strings"
)

func (s *Server) startOAuth(w http.ResponseWriter, r *http.Request) {
	name := r.PathValue("provider")
	provider, ok := s.settings.Providers[name]
	if !ok {
		problem(w, 503, "provider_not_configured", "尚未配置该服务的正式授权信息")
		return
	}
	var body struct {
		AgentID string `json:"agentId"`
	}
	if !readJSON(w, r, &body) {
		return
	}
	if strings.TrimSpace(body.AgentID) == "" || len(body.AgentID) > 100 {
		problem(w, 400, "validation_failed", "Agent 标识无效")
		return
	}
	state, verifier := randomToken(32), randomToken(32)
	now := s.now().Unix()
	flow := OAuthFlow{ID: randomToken(18), StateHash: digest(state), UserID: identity(r).UserID, Provider: name, AgentID: body.AgentID, Status: "pending", ExpiresAt: now + 600, CreatedAt: now}
	flow.VerifierCipher = s.vault.Seal(flow.UserID, "oauth-verifier:"+flow.ID, []byte(verifier))
	if e := s.store.CreateFlow(r.Context(), flow); e != nil {
		s.internal(w, e)
		return
	}
	endpoint, _ := url.Parse(provider.AuthorizeURL)
	q := endpoint.Query()
	challenge := sha256.Sum256([]byte(verifier))
	q.Set("response_type", "code")
	q.Set("client_id", provider.ClientID)
	q.Set("redirect_uri", s.settings.PublicURL+"/callbacks/oauth/"+name)
	q.Set("state", state)
	q.Set("code_challenge", base64.RawURLEncoding.EncodeToString(challenge[:]))
	q.Set("code_challenge_method", "S256")
	if len(provider.Scopes) > 0 {
		q.Set("scope", strings.Join(provider.Scopes, " "))
	}
	endpoint.RawQuery = q.Encode()
	jsonResponse(w, 201, map[string]any{"flowId": flow.ID, "authorizationUrl": endpoint.String(), "expiresIn": 600})
}
func (s *Server) flowStatus(w http.ResponseWriter, r *http.Request) {
	status, e := s.store.FlowStatus(r.Context(), r.PathValue("id"), identity(r).UserID, s.now().Unix())
	if errors.Is(e, sql.ErrNoRows) {
		problem(w, 404, "not_found", "授权会话不存在")
		return
	}
	if e != nil {
		s.internal(w, e)
		return
	}
	jsonResponse(w, 200, map[string]string{"status": status})
}
func oauthPage(w http.ResponseWriter, status int, message string) {
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.WriteHeader(status)
	_, _ = io.WriteString(w, "<!doctype html><html lang=zh-CN><meta charset=utf-8><meta name=viewport content='width=device-width, initial-scale=1'><title>拾光随记</title><h1>拾光随记</h1><p>"+message+"</p></html>")
}
func (s *Server) oauthCallback(w http.ResponseWriter, r *http.Request) {
	name := r.PathValue("provider")
	provider, ok := s.settings.Providers[name]
	if !ok {
		oauthPage(w, 400, "该授权服务尚未配置，请返回 App。")
		return
	}
	state := r.URL.Query().Get("state")
	if len(state) != 43 {
		oauthPage(w, 400, "授权会话无效，请重新发起登录。")
		return
	}
	flow, e := s.store.ClaimFlow(r.Context(), digest(state), name, s.now().Unix())
	if errors.Is(e, sql.ErrNoRows) {
		oauthPage(w, 400, "授权会话已使用或过期，请重新发起登录。")
		return
	}
	if e != nil {
		s.internal(w, e)
		return
	}
	failed := func() {
		_ = s.store.FinishFlow(r.Context(), flow.ID, "failed", nil)
		oauthPage(w, 400, "授权未完成，请返回 App 重试。")
	}
	code := r.URL.Query().Get("code")
	if r.URL.Query().Get("error") != "" || code == "" || len(code) > 8192 {
		failed()
		return
	}
	verifier, e := s.vault.Open(flow.UserID, "oauth-verifier:"+flow.ID, flow.VerifierCipher)
	if e != nil {
		failed()
		return
	}
	form := url.Values{"grant_type": {"authorization_code"}, "code": {code}, "code_verifier": {string(verifier)}, "redirect_uri": {s.settings.PublicURL + "/callbacks/oauth/" + name}, "client_id": {provider.ClientID}}
	method := provider.TokenAuthMethod
	if method == "" {
		if provider.ClientSecret != "" {
			method = "client_secret_basic"
		} else {
			method = "none"
		}
	}
	if method == "client_secret_post" {
		form.Set("client_secret", provider.ClientSecret)
	}
	req, e := http.NewRequestWithContext(r.Context(), http.MethodPost, provider.TokenURL, strings.NewReader(form.Encode()))
	if e != nil {
		failed()
		return
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	req.Header.Set("Accept", "application/json")
	if method == "client_secret_basic" {
		req.SetBasicAuth(provider.ClientID, provider.ClientSecret)
	}
	response, e := s.httpClient.Do(req)
	if e != nil {
		failed()
		return
	}
	defer response.Body.Close()
	raw, e := io.ReadAll(io.LimitReader(response.Body, 128*1024+1))
	if e != nil || len(raw) > 128*1024 || response.StatusCode != 200 {
		failed()
		return
	}
	var token struct {
		AccessToken string      `json:"access_token"`
		TokenType   string      `json:"token_type"`
		ExpiresIn   json.Number `json:"expires_in"`
	}
	if json.Unmarshal(raw, &token) != nil || token.AccessToken == "" || !strings.EqualFold(token.TokenType, "bearer") {
		failed()
		return
	}
	var expires int64
	if token.ExpiresIn != "" {
		seconds, e := token.ExpiresIn.Int64()
		if e != nil || seconds <= 0 || seconds > 366*24*3600 {
			failed()
			return
		}
		expires = s.now().Unix() + seconds
	}
	connection := Connection{ID: randomToken(18), Provider: name, AgentID: flow.AgentID, UserID: flow.UserID, ExpiresAt: expires, UpdatedAt: s.now().UnixMilli(), TokenCipher: s.vault.Seal(flow.UserID, "connection:"+name+":"+flow.AgentID, raw)}
	if e = s.store.FinishFlow(r.Context(), flow.ID, "succeeded", &connection); e != nil {
		s.internal(w, e)
		return
	}
	oauthPage(w, 200, "授权已完成，请返回 App。")
}
func (s *Server) connections(w http.ResponseWriter, r *http.Request) {
	items, e := s.store.Connections(r.Context(), identity(r).UserID)
	if e != nil {
		s.internal(w, e)
		return
	}
	jsonResponse(w, 200, map[string]any{"items": items})
}
func (s *Server) disconnect(w http.ResponseWriter, r *http.Request) {
	e := s.store.Disconnect(r.Context(), r.PathValue("id"), identity(r).UserID)
	if errors.Is(e, ErrNotFound) {
		problem(w, 404, "not_found", "授权不存在")
		return
	}
	if e != nil {
		s.internal(w, e)
		return
	}
	w.WriteHeader(204)
}
