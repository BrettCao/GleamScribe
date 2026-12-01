package service

import (
	"bytes"
	"database/sql"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"strings"
	"unicode/utf8"
)

func (s *Server) createTask(w http.ResponseWriter, r *http.Request) {
	var body struct {
		AgentID         string          `json:"agentId"`
		ClientReference string          `json:"clientReference"`
		Input           json.RawMessage `json:"input"`
		Consent         bool            `json:"consentToCloud"`
	}
	if !readJSON(w, r, &body) {
		return
	}
	if !body.Consent {
		problem(w, 400, "consent_required", "提交云端分析前需取得用户确认")
		return
	}
	if strings.TrimSpace(body.AgentID) == "" || len(body.AgentID) > 100 || len(body.ClientReference) > 200 || len(body.Input) == 0 || len(body.Input) > 256*1024 || bytes.Equal(bytes.TrimSpace(body.Input), []byte("null")) {
		problem(w, 400, "validation_failed", "Agent 标识或分析内容无效")
		return
	}
	now := s.now().UnixMilli()
	secret := randomToken(32)
	t := Task{ID: randomToken(18), UserID: identity(r).UserID, AgentID: body.AgentID, ClientReference: body.ClientReference, Status: "pending", CreatedAt: now, UpdatedAt: now}
	t.InputCipher = s.vault.Seal(t.UserID, "task-input:"+t.ID, body.Input)
	t.CallbackCipher = s.vault.Seal(t.UserID, "task-callback:"+t.ID, []byte(secret))
	if e := s.store.CreateTask(r.Context(), t); e != nil {
		s.internal(w, e)
		return
	}
	jsonResponse(w, 201, map[string]any{"task": t, "callbackUrl": s.settings.PublicURL + "/callbacks/agent/tasks/" + t.ID, "callbackSecret": secret})
}
func (s *Server) decorateTask(t *Task) error {
	if len(t.ResultCipher) > 0 {
		plain, e := s.vault.Open(t.UserID, "task-result:"+t.ID, t.ResultCipher)
		if e != nil {
			return e
		}
		var event TaskEvent
		if e = json.Unmarshal(plain, &event); e != nil {
			return e
		}
		t.Result = event.Result
		t.Failure = event.Failure
	}
	return nil
}
func (s *Server) listTasks(w http.ResponseWriter, r *http.Request) {
	tasks, e := s.store.Tasks(r.Context(), identity(r).UserID)
	if e != nil {
		s.internal(w, e)
		return
	}
	for i := range tasks {
		if e = s.decorateTask(&tasks[i]); e != nil {
			s.internal(w, e)
			return
		}
	}
	jsonResponse(w, 200, map[string]any{"items": tasks})
}
func (s *Server) getTask(w http.ResponseWriter, r *http.Request) {
	t, e := s.store.Task(r.Context(), r.PathValue("id"), identity(r).UserID)
	if errors.Is(e, sql.ErrNoRows) {
		problem(w, 404, "not_found", "任务不存在")
		return
	}
	if e != nil {
		s.internal(w, e)
		return
	}
	if e = s.decorateTask(&t); e != nil {
		s.internal(w, e)
		return
	}
	jsonResponse(w, 200, t)
}
func (s *Server) cancelTask(w http.ResponseWriter, r *http.Request) {
	owner := identity(r).UserID
	id := r.PathValue("id")
	if _, e := s.store.Task(r.Context(), id, owner); errors.Is(e, sql.ErrNoRows) {
		problem(w, 404, "not_found", "任务不存在")
		return
	} else if e != nil {
		s.internal(w, e)
		return
	}
	if e := s.store.CancelTask(r.Context(), id, owner, s.now().UnixMilli()); errors.Is(e, ErrConflict) {
		problem(w, 409, "task_finished", "任务已结束")
		return
	} else if e != nil {
		s.internal(w, e)
		return
	}
	w.WriteHeader(204)
}
func (s *Server) taskCallback(w http.ResponseWriter, r *http.Request) {
	if !strings.HasPrefix(strings.ToLower(r.Header.Get("Content-Type")), "application/json") {
		problem(w, 415, "unsupported_media_type", "请使用 application/json")
		return
	}
	body, e := io.ReadAll(http.MaxBytesReader(w, r.Body, 256*1024))
	if e != nil {
		problem(w, 413, "body_too_large", "回调内容过大")
		return
	}
	t, e := s.store.Task(r.Context(), r.PathValue("id"), "")
	if errors.Is(e, sql.ErrNoRows) {
		problem(w, 401, "invalid_signature", "回调验证失败")
		return
	}
	if e != nil {
		s.internal(w, e)
		return
	}
	secret, e := s.vault.Open(t.UserID, "task-callback:"+t.ID, t.CallbackCipher)
	if e != nil {
		s.internal(w, e)
		return
	}
	eventID := r.Header.Get("X-Callback-Event-Id")
	if !verifyCallback(string(secret), r.Header.Get("X-Callback-Timestamp"), eventID, r.Header.Get("X-Callback-Signature"), body, s.now().Unix()) {
		problem(w, 401, "invalid_signature", "回调验证失败或已过期")
		return
	}
	var event TaskEvent
	decoder := json.NewDecoder(bytes.NewReader(body))
	decoder.DisallowUnknownFields()
	if decoder.Decode(&event) != nil || decoder.Decode(new(any)) != io.EOF || utf8.RuneCountInString(event.Failure) > 2000 {
		problem(w, 400, "invalid_event", "回调格式无效")
		return
	}
	if event.Status != "running" && event.Status != "succeeded" && event.Status != "failed" {
		problem(w, 400, "invalid_event", "无效任务状态")
		return
	}
	if event.Status == "succeeded" && (len(event.Result) == 0 || bytes.Equal(bytes.TrimSpace(event.Result), []byte("null"))) {
		problem(w, 400, "invalid_event", "成功回调必须包含 result")
		return
	}
	if event.Status == "failed" && strings.TrimSpace(event.Failure) == "" {
		problem(w, 400, "invalid_event", "失败回调必须包含 failure")
		return
	}
	encrypted := s.vault.Seal(t.UserID, "task-result:"+t.ID, body)
	duplicate, e := s.store.TaskEvent(r.Context(), t.ID, eventID, digest(string(body)), event.Status, encrypted, "", s.now().UnixMilli())
	if errors.Is(e, ErrConflict) {
		problem(w, 409, "event_conflict", "事件已处理或任务已经结束")
		return
	}
	if e != nil {
		s.internal(w, e)
		return
	}
	jsonResponse(w, 200, map[string]any{"accepted": true, "duplicate": duplicate})
}
