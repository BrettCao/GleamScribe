package service

import (
	"context"
	"database/sql"
)

const taskColumns = "id,user_id,agent_id,client_reference,status,input_cipher,result_cipher,callback_cipher,failure,created_at,updated_at"

func scanTask(row rowScanner) (Task, error) {
	var t Task
	e := row.Scan(&t.ID, &t.UserID, &t.AgentID, &t.ClientReference, &t.Status, &t.InputCipher, &t.ResultCipher, &t.CallbackCipher, &t.Failure, &t.CreatedAt, &t.UpdatedAt)
	return t, e
}
func (s *Store) CreateTask(ctx context.Context, t Task) error {
	_, e := s.db.ExecContext(ctx, `INSERT INTO agent_tasks(id,user_id,agent_id,client_reference,status,input_cipher,callback_cipher,created_at,updated_at) VALUES($1,$2,$3,$4,$5,$6,$7,$8,$9)`, t.ID, t.UserID, t.AgentID, t.ClientReference, t.Status, t.InputCipher, t.CallbackCipher, t.CreatedAt, t.UpdatedAt)
	return e
}
func (s *Store) Task(ctx context.Context, id, owner string) (Task, error) {
	if owner == "" {
		return scanTask(s.db.QueryRowContext(ctx, "SELECT "+taskColumns+" FROM agent_tasks WHERE id=$1", id))
	}
	return scanTask(s.db.QueryRowContext(ctx, "SELECT "+taskColumns+" FROM agent_tasks WHERE id=$1 AND user_id=$2", id, owner))
}
func (s *Store) Tasks(ctx context.Context, owner string) ([]Task, error) {
	rows, e := s.db.QueryContext(ctx, "SELECT "+taskColumns+" FROM agent_tasks WHERE user_id=$1 ORDER BY created_at DESC,id LIMIT 100", owner)
	if e != nil {
		return nil, e
	}
	defer rows.Close()
	out := []Task{}
	for rows.Next() {
		t, e := scanTask(rows)
		if e != nil {
			return nil, e
		}
		out = append(out, t)
	}
	return out, rows.Err()
}
func terminal(status string) bool {
	return status == "succeeded" || status == "failed" || status == "cancelled"
}
func (s *Store) TaskEvent(ctx context.Context, id, eventID, hash, status string, result []byte, failure string, now int64) (bool, error) {
	tx, e := s.db.BeginTx(ctx, nil)
	if e != nil {
		return false, e
	}
	defer tx.Rollback()
	var current string
	e = tx.QueryRowContext(ctx, "SELECT status FROM agent_tasks WHERE id=$1"+s.lock(), id).Scan(&current)
	if e != nil {
		return false, e
	}
	var previous string
	e = tx.QueryRowContext(ctx, "SELECT body_hash FROM agent_task_events WHERE task_id=$1 AND event_id=$2", id, eventID).Scan(&previous)
	if e == nil {
		if previous != hash {
			return false, ErrConflict
		}
		return true, tx.Commit()
	}
	if e != sql.ErrNoRows {
		return false, e
	}
	if terminal(current) || (status != "running" && status != "succeeded" && status != "failed") {
		return false, ErrConflict
	}
	_, e = tx.ExecContext(ctx, `INSERT INTO agent_task_events(task_id,event_id,body_hash,created_at) VALUES($1,$2,$3,$4)`, id, eventID, hash, now)
	if e != nil {
		return false, e
	}
	_, e = tx.ExecContext(ctx, `UPDATE agent_tasks SET status=$1,result_cipher=$2,failure=$3,updated_at=$4 WHERE id=$5`, status, result, failure, now, id)
	if e != nil {
		return false, e
	}
	return false, tx.Commit()
}
func (s *Store) CancelTask(ctx context.Context, id, owner string, now int64) error {
	r, e := s.db.ExecContext(ctx, `UPDATE agent_tasks SET status='cancelled',updated_at=$1 WHERE id=$2 AND user_id=$3 AND status IN ('pending','running')`, now, id, owner)
	if e != nil {
		return e
	}
	n, _ := r.RowsAffected()
	if n == 0 {
		return ErrConflict
	}
	return nil
}

func (s *Store) CreateFlow(ctx context.Context, f OAuthFlow) error {
	_, e := s.db.ExecContext(ctx, `INSERT INTO oauth_flows(id,state_hash,user_id,provider,agent_id,verifier_cipher,status,expires_at,created_at) VALUES($1,$2,$3,$4,$5,$6,'pending',$7,$8)`, f.ID, f.StateHash, f.UserID, f.Provider, f.AgentID, f.VerifierCipher, f.ExpiresAt, f.CreatedAt)
	return e
}
func (s *Store) ClaimFlow(ctx context.Context, hash, provider string, now int64) (OAuthFlow, error) {
	var f OAuthFlow
	e := s.db.QueryRowContext(ctx, `UPDATE oauth_flows SET status='processing' WHERE state_hash=$1 AND provider=$2 AND status='pending' AND expires_at>$3 RETURNING id,state_hash,user_id,provider,agent_id,verifier_cipher,status,expires_at,created_at`, hash, provider, now).Scan(&f.ID, &f.StateHash, &f.UserID, &f.Provider, &f.AgentID, &f.VerifierCipher, &f.Status, &f.ExpiresAt, &f.CreatedAt)
	return f, e
}
func (s *Store) FlowStatus(ctx context.Context, id, owner string, now int64) (string, error) {
	var status string
	var expires int64
	e := s.db.QueryRowContext(ctx, "SELECT status,expires_at FROM oauth_flows WHERE id=$1 AND user_id=$2", id, owner).Scan(&status, &expires)
	if (status == "pending" || status == "processing") && expires <= now {
		status = "expired"
	}
	return status, e
}
func (s *Store) FinishFlow(ctx context.Context, id, status string, c *Connection) error {
	tx, e := s.db.BeginTx(ctx, nil)
	if e != nil {
		return e
	}
	defer tx.Rollback()
	if c != nil {
		_, e = tx.ExecContext(ctx, `INSERT INTO agent_connections(id,user_id,provider,agent_id,token_cipher,expires_at,updated_at) VALUES($1,$2,$3,$4,$5,$6,$7) ON CONFLICT(user_id,provider,agent_id) DO UPDATE SET token_cipher=excluded.token_cipher,expires_at=excluded.expires_at,updated_at=excluded.updated_at`, c.ID, c.UserID, c.Provider, c.AgentID, c.TokenCipher, c.ExpiresAt, c.UpdatedAt)
		if e != nil {
			return e
		}
	}
	r, e := tx.ExecContext(ctx, "UPDATE oauth_flows SET status=$1,verifier_cipher=$2 WHERE id=$3 AND status='processing'", status, []byte{}, id)
	if e != nil {
		return e
	}
	n, _ := r.RowsAffected()
	if n != 1 {
		return ErrConflict
	}
	return tx.Commit()
}
func (s *Store) Connections(ctx context.Context, owner string) ([]Connection, error) {
	rows, e := s.db.QueryContext(ctx, `SELECT id,provider,agent_id,expires_at,updated_at FROM agent_connections WHERE user_id=$1 ORDER BY updated_at DESC,id`, owner)
	if e != nil {
		return nil, e
	}
	defer rows.Close()
	out := []Connection{}
	for rows.Next() {
		var c Connection
		if e = rows.Scan(&c.ID, &c.Provider, &c.AgentID, &c.ExpiresAt, &c.UpdatedAt); e != nil {
			return nil, e
		}
		out = append(out, c)
	}
	return out, rows.Err()
}
func (s *Store) Disconnect(ctx context.Context, id, owner string) error {
	r, e := s.db.ExecContext(ctx, "DELETE FROM agent_connections WHERE id=$1 AND user_id=$2", id, owner)
	if e != nil {
		return e
	}
	n, _ := r.RowsAffected()
	if n == 0 {
		return ErrNotFound
	}
	return nil
}
func (s *Store) Cleanup(ctx context.Context, now int64) error {
	for _, q := range []string{"DELETE FROM sessions WHERE refresh_expires_at<$1", "DELETE FROM oauth_flows WHERE expires_at<$1"} {
		if _, e := s.db.ExecContext(ctx, q, now-24*3600); e != nil {
			return e
		}
	}
	return nil
}
