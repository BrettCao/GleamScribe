package service

import (
	"context"
	"database/sql"
	"errors"
	"strings"
	"time"

	_ "github.com/jackc/pgx/v5/stdlib"
	_ "modernc.org/sqlite"
)

var ErrConflict = errors.New("conflict")
var ErrNotFound = errors.New("not found")

type Store struct {
	db       *sql.DB
	postgres bool
}

func OpenStore(ctx context.Context, url string) (*Store, error) {
	driver := "pgx"
	dsn := url
	pg := true
	if strings.HasPrefix(url, "sqlite:") {
		driver = "sqlite"
		dsn = strings.TrimPrefix(url, "sqlite:")
		pg = false
	}
	db, e := sql.Open(driver, dsn)
	if e != nil {
		return nil, e
	}
	if pg {
		db.SetMaxOpenConns(15)
		db.SetMaxIdleConns(5)
		db.SetConnMaxLifetime(30 * time.Minute)
	} else {
		db.SetMaxOpenConns(1)
	}
	if e = db.PingContext(ctx); e != nil {
		db.Close()
		return nil, e
	}
	s := &Store{db, pg}
	if !pg {
		for _, q := range []string{"PRAGMA foreign_keys=ON", "PRAGMA journal_mode=WAL", "PRAGMA busy_timeout=5000"} {
			if _, e = db.ExecContext(ctx, q); e != nil {
				db.Close()
				return nil, e
			}
		}
	}
	if e = s.migrate(ctx); e != nil {
		db.Close()
		return nil, e
	}
	return s, nil
}
func (s *Store) Close() error                   { return s.db.Close() }
func (s *Store) Ping(ctx context.Context) error { return s.db.PingContext(ctx) }
func (s *Store) lock() string {
	if s.postgres {
		return " FOR UPDATE"
	}
	return ""
}
func (s *Store) migrate(ctx context.Context) error {
	tx, e := s.db.BeginTx(ctx, nil)
	if e != nil {
		return e
	}
	defer tx.Rollback()
	if s.postgres {
		if _, e = tx.ExecContext(ctx, "SELECT pg_advisory_xact_lock(761092613)"); e != nil {
			return e
		}
	}
	for _, q := range schema {
		if _, e = tx.ExecContext(ctx, q); e != nil {
			return e
		}
	}
	var profileVersion int
	if e = tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM schema_migrations WHERE version=2").Scan(&profileVersion); e != nil {
		return e
	}
	if profileVersion == 0 {
		for _, q := range []string{
			`ALTER TABLE users ADD COLUMN birthday TEXT NOT NULL DEFAULT ''`,
			`ALTER TABLE users ADD COLUMN region TEXT NOT NULL DEFAULT ''`,
			`INSERT INTO schema_migrations(version,applied_at) VALUES(2,0)`,
		} {
			if _, e = tx.ExecContext(ctx, q); e != nil {
				return e
			}
		}
	}
	var avatarVersion int
	if e = tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM schema_migrations WHERE version=3").Scan(&avatarVersion); e != nil {
		return e
	}
	if avatarVersion == 0 {
		if _, e = tx.ExecContext(ctx, `ALTER TABLE users ADD COLUMN avatar_seed TEXT NOT NULL DEFAULT ''`); e != nil {
			return e
		}
		rows, err := tx.QueryContext(ctx, `SELECT id FROM users`)
		if err != nil {
			return err
		}
		var ids []string
		for rows.Next() {
			var id string
			if err = rows.Scan(&id); err != nil {
				rows.Close()
				return err
			}
			ids = append(ids, id)
		}
		err = rows.Err()
		rows.Close()
		if err != nil {
			return err
		}
		for _, id := range ids {
			if _, e = tx.ExecContext(ctx, `UPDATE users SET avatar_seed=$1 WHERE id=$2`, newAvatarSeed(), id); e != nil {
				return e
			}
		}
		if _, e = tx.ExecContext(ctx, `INSERT INTO schema_migrations(version,applied_at) VALUES(3,0)`); e != nil {
			return e
		}
	}
	var speechKeyVersion int
	if e = tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM schema_migrations WHERE version=4").Scan(&speechKeyVersion); e != nil {
		return e
	}
	if speechKeyVersion == 0 {
		if _, e = tx.ExecContext(ctx, `ALTER TABLE speech_tasks ADD COLUMN volc_key_cipher BYTEA`); e != nil {
			return e
		}
		if _, e = tx.ExecContext(ctx, `INSERT INTO schema_migrations(version,applied_at) VALUES(4,0)`); e != nil {
			return e
		}
	}
	return tx.Commit()
}

var schema = []string{

	`CREATE TABLE IF NOT EXISTS speech_uploads (id TEXT PRIMARY KEY, object_key TEXT NOT NULL UNIQUE, delete_hash TEXT NOT NULL, ip_hash TEXT NOT NULL, size BIGINT NOT NULL, audio_format TEXT NOT NULL, created_at BIGINT NOT NULL, expires_at BIGINT NOT NULL, deleted_at BIGINT NOT NULL DEFAULT 0)`,
	`CREATE INDEX IF NOT EXISTS speech_uploads_expiry ON speech_uploads(expires_at)`,
	`CREATE TABLE IF NOT EXISTS speech_tasks (id TEXT PRIMARY KEY REFERENCES speech_uploads(id) ON DELETE CASCADE, request_id TEXT NOT NULL, status TEXT NOT NULL, channels BIGINT NOT NULL, duration_ms BIGINT NOT NULL, next_poll BIGINT NOT NULL, lease_until BIGINT NOT NULL DEFAULT 0, attempts BIGINT NOT NULL DEFAULT 0, status_code TEXT NOT NULL DEFAULT '', result_cipher BYTEA, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL)`,
	`CREATE TABLE IF NOT EXISTS schema_migrations (version BIGINT PRIMARY KEY, applied_at BIGINT NOT NULL)`,
	`CREATE TABLE IF NOT EXISTS users (id TEXT PRIMARY KEY, username TEXT NOT NULL, username_normalized TEXT NOT NULL UNIQUE, password_hash TEXT NOT NULL, gender TEXT NOT NULL DEFAULT '', created_at BIGINT NOT NULL)`,
	`CREATE TABLE IF NOT EXISTS sessions (id TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, access_hash TEXT NOT NULL UNIQUE, refresh_hash TEXT NOT NULL UNIQUE, access_expires_at BIGINT NOT NULL, refresh_expires_at BIGINT NOT NULL, created_at BIGINT NOT NULL)`,
	`CREATE INDEX IF NOT EXISTS sessions_user_idx ON sessions(user_id)`,
	`CREATE TABLE IF NOT EXISTS user_configs (user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE, revision BIGINT NOT NULL, cipher BYTEA NOT NULL, updated_at BIGINT NOT NULL)`,
	`CREATE TABLE IF NOT EXISTS agent_tasks (id TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, agent_id TEXT NOT NULL, client_reference TEXT NOT NULL, status TEXT NOT NULL, input_cipher BYTEA NOT NULL, result_cipher BYTEA, callback_cipher BYTEA NOT NULL, failure TEXT NOT NULL DEFAULT '', created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL)`,
	`CREATE INDEX IF NOT EXISTS agent_tasks_user_idx ON agent_tasks(user_id,created_at)`,
	`CREATE TABLE IF NOT EXISTS agent_task_events (task_id TEXT NOT NULL REFERENCES agent_tasks(id) ON DELETE CASCADE, event_id TEXT NOT NULL, body_hash TEXT NOT NULL, created_at BIGINT NOT NULL, PRIMARY KEY(task_id,event_id))`,
	`CREATE TABLE IF NOT EXISTS oauth_flows (id TEXT PRIMARY KEY, state_hash TEXT NOT NULL UNIQUE, user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, provider TEXT NOT NULL, agent_id TEXT NOT NULL, verifier_cipher BYTEA NOT NULL, status TEXT NOT NULL, expires_at BIGINT NOT NULL, created_at BIGINT NOT NULL)`,
	`CREATE TABLE IF NOT EXISTS agent_connections (id TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, provider TEXT NOT NULL, agent_id TEXT NOT NULL, token_cipher BYTEA NOT NULL, expires_at BIGINT NOT NULL, updated_at BIGINT NOT NULL, UNIQUE(user_id,provider,agent_id))`,
	`INSERT INTO schema_migrations(version,applied_at) VALUES(1,0) ON CONFLICT(version) DO NOTHING`,
}

const userColumns = "id,username,password_hash,gender,birthday,region,avatar_seed,created_at"

type rowScanner interface{ Scan(...any) error }

func scanUser(row rowScanner) (User, error) {
	var u User
	e := row.Scan(&u.ID, &u.Username, &u.PasswordHash, &u.Gender, &u.Birthday, &u.Region, &u.AvatarSeed, &u.CreatedAt)
	return u, e
}
func (s *Store) UserByName(ctx context.Context, name string) (User, error) {
	return scanUser(s.db.QueryRowContext(ctx, "SELECT "+userColumns+" FROM users WHERE username_normalized=$1", strings.ToLower(name)))
}
func (s *Store) UserByID(ctx context.Context, id string) (User, error) {
	return scanUser(s.db.QueryRowContext(ctx, "SELECT "+userColumns+" FROM users WHERE id=$1", id))
}
func insertSession(ctx context.Context, tx *sql.Tx, v Session) error {
	_, e := tx.ExecContext(ctx, `INSERT INTO sessions(id,user_id,access_hash,refresh_hash,access_expires_at,refresh_expires_at,created_at) VALUES($1,$2,$3,$4,$5,$6,$7)`, v.ID, v.UserID, v.AccessHash, v.RefreshHash, v.AccessExpiresAt, v.RefreshExpiresAt, v.CreatedAt)
	return e
}
func (s *Store) CreateAccount(ctx context.Context, u User, v Session) error {
	tx, e := s.db.BeginTx(ctx, nil)
	if e != nil {
		return e
	}
	defer tx.Rollback()
	if u.AvatarSeed == "" {
		u.AvatarSeed = newAvatarSeed()
	}
	result, e := tx.ExecContext(ctx, `INSERT INTO users(id,username,username_normalized,password_hash,avatar_seed,created_at) VALUES($1,$2,$3,$4,$5,$6) ON CONFLICT(username_normalized) DO NOTHING`, u.ID, u.Username, strings.ToLower(u.Username), u.PasswordHash, u.AvatarSeed, u.CreatedAt)
	if e != nil {
		return e
	}
	n, _ := result.RowsAffected()
	if n == 0 {
		return ErrConflict
	}
	if e = insertSession(ctx, tx, v); e != nil {
		return e
	}
	return tx.Commit()
}
func (s *Store) NewSession(ctx context.Context, v Session, expectedPasswordHash string) error {
	r, e := s.db.ExecContext(ctx, `INSERT INTO sessions(id,user_id,access_hash,refresh_hash,access_expires_at,refresh_expires_at,created_at) SELECT $1,$2,$3,$4,$5,$6,$7 FROM users WHERE id=$2 AND password_hash=$8`, v.ID, v.UserID, v.AccessHash, v.RefreshHash, v.AccessExpiresAt, v.RefreshExpiresAt, v.CreatedAt, expectedPasswordHash)
	if e != nil {
		return e
	}
	n, _ := r.RowsAffected()
	if n == 0 {
		return ErrConflict
	}
	return nil
}
func (s *Store) Session(ctx context.Context, hash string, now int64) (Session, error) {
	var v Session
	e := s.db.QueryRowContext(ctx, `SELECT id,user_id,access_hash,refresh_hash,access_expires_at,refresh_expires_at,created_at FROM sessions WHERE access_hash=$1 AND access_expires_at>$2 AND refresh_expires_at>$2`, hash, now).Scan(&v.ID, &v.UserID, &v.AccessHash, &v.RefreshHash, &v.AccessExpiresAt, &v.RefreshExpiresAt, &v.CreatedAt)
	return v, e
}
func (s *Store) Rotate(ctx context.Context, oldHash string, replacement Session, now int64) (string, error) {
	tx, e := s.db.BeginTx(ctx, nil)
	if e != nil {
		return "", e
	}
	defer tx.Rollback()
	var id, owner string
	var expires int64
	e = tx.QueryRowContext(ctx, `SELECT id,user_id,refresh_expires_at FROM sessions WHERE refresh_hash=$1`+s.lock(), oldHash).Scan(&id, &owner, &expires)
	if e != nil {
		return "", e
	}
	if expires <= now {
		return "", sql.ErrNoRows
	}
	_, e = tx.ExecContext(ctx, `UPDATE sessions SET access_hash=$1,refresh_hash=$2,access_expires_at=$3 WHERE id=$4 AND refresh_hash=$5`, replacement.AccessHash, replacement.RefreshHash, replacement.AccessExpiresAt, id, oldHash)
	if e != nil {
		return "", e
	}
	return owner, tx.Commit()
}
func (s *Store) Logout(ctx context.Context, id string) error {
	_, e := s.db.ExecContext(ctx, "DELETE FROM sessions WHERE id=$1", id)
	return e
}
func (s *Store) UpdateUser(ctx context.Context, id string, gender, birthday, region *string) error {
	_, e := s.db.ExecContext(ctx, `UPDATE users SET gender=COALESCE($1,gender),birthday=COALESCE($2,birthday),region=COALESCE($3,region) WHERE id=$4`, gender, birthday, region, id)
	return e
}
func (s *Store) DeleteUser(ctx context.Context, id, passwordHash string) error {
	r, e := s.db.ExecContext(ctx, "DELETE FROM users WHERE id=$1 AND password_hash=$2", id, passwordHash)
	if e != nil {
		return e
	}
	n, _ := r.RowsAffected()
	if n == 0 {
		return ErrConflict
	}
	return nil
}
func (s *Store) ChangePassword(ctx context.Context, id, old, newHash string) error {
	tx, e := s.db.BeginTx(ctx, nil)
	if e != nil {
		return e
	}
	defer tx.Rollback()
	r, e := tx.ExecContext(ctx, "UPDATE users SET password_hash=$1 WHERE id=$2 AND password_hash=$3", newHash, id, old)
	if e != nil {
		return e
	}
	n, _ := r.RowsAffected()
	if n == 0 {
		return ErrConflict
	}
	if _, e = tx.ExecContext(ctx, "DELETE FROM sessions WHERE user_id=$1", id); e != nil {
		return e
	}
	return tx.Commit()
}
func (s *Store) GetConfig(ctx context.Context, owner string) (int64, int64, []byte, error) {
	var rev, updated int64
	var cipher []byte
	e := s.db.QueryRowContext(ctx, "SELECT revision,updated_at,cipher FROM user_configs WHERE user_id=$1", owner).Scan(&rev, &updated, &cipher)
	return rev, updated, cipher, e
}
func (s *Store) PutConfig(ctx context.Context, owner string, expected, now int64, cipher []byte) error {
	var r sql.Result
	var e error
	if expected == 0 {
		r, e = s.db.ExecContext(ctx, `INSERT INTO user_configs(user_id,revision,cipher,updated_at) VALUES($1,1,$2,$3) ON CONFLICT(user_id) DO NOTHING`, owner, cipher, now)
	} else {
		r, e = s.db.ExecContext(ctx, `UPDATE user_configs SET revision=revision+1,cipher=$1,updated_at=$2 WHERE user_id=$3 AND revision=$4`, cipher, now, owner, expected)
	}
	if e != nil {
		return e
	}
	n, _ := r.RowsAffected()
	if n == 0 {
		return ErrConflict
	}
	return nil
}
