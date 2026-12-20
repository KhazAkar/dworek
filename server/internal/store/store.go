// Package store provides the SQLite persistence layer for the dworek
// sync server. All queries derive from the data model in
// ADR-2026-12-20-001.
package store

import (
	"database/sql"
	"fmt"
	"time"

	_ "modernc.org/sqlite"
)

// Store wraps the SQLite database connection.
type Store struct {
	db *sql.DB
}

// New opens (or creates) the SQLite database at dbPath and runs
// migrations. Use ":memory:" for tests.
func New(dbPath string) (*Store, error) {
	db, err := sql.Open("sqlite", dbPath)
	if err != nil {
		return nil, fmt.Errorf("open database: %w", err)
	}
	// SQLite allows only one writer at a time; a single connection
	// avoids SQLITE_BUSY on concurrent access.
	db.SetMaxOpenConns(1)
	s := &Store{db: db}
	if err := s.migrate(); err != nil {
		db.Close()
		return nil, fmt.Errorf("migrate: %w", err)
	}
	return s, nil
}

// Close releases the database connection.
func (s *Store) Close() error {
	return s.db.Close()
}

// migrate creates the schema from ADR-2026-12-20-001. Idempotent.
func (s *Store) migrate() error {
	const schema = `
	CREATE TABLE IF NOT EXISTS users (
		id           TEXT PRIMARY KEY,
		display_name TEXT NOT NULL DEFAULT '',
		created_at   TEXT NOT NULL
	);
	CREATE TABLE IF NOT EXISTS invite_codes (
		code_hash  TEXT PRIMARY KEY,
		claimed_by TEXT REFERENCES users(id),
		created_at TEXT NOT NULL
	);
	CREATE TABLE IF NOT EXISTS tokens (
		token_hash   TEXT PRIMARY KEY,
		user_id      TEXT NOT NULL REFERENCES users(id),
		created_at   TEXT NOT NULL,
		last_used_at TEXT
	);
	CREATE TABLE IF NOT EXISTS households (
		id         TEXT PRIMARY KEY,
		name       TEXT NOT NULL,
		created_at TEXT NOT NULL
	);
	CREATE TABLE IF NOT EXISTS household_members (
		household_id TEXT NOT NULL REFERENCES households(id),
		user_id      TEXT NOT NULL REFERENCES users(id),
		joined_at    TEXT NOT NULL,
		PRIMARY KEY (household_id, user_id)
	);
	CREATE TABLE IF NOT EXISTS sync_entities (
		seq          INTEGER PRIMARY KEY AUTOINCREMENT,
		entity_type  TEXT NOT NULL,
		entity_id    TEXT NOT NULL,
		user_id      TEXT NOT NULL REFERENCES users(id),
		household_id TEXT NOT NULL REFERENCES households(id),
		data         TEXT NOT NULL,
		data_hash    TEXT NOT NULL,
		updated_at   TEXT NOT NULL
	);
	CREATE INDEX IF NOT EXISTS idx_sync_pull
		ON sync_entities(entity_type, household_id, seq);
	CREATE INDEX IF NOT EXISTS idx_sync_entity
		ON sync_entities(entity_type, entity_id, seq DESC);
	CREATE TABLE IF NOT EXISTS household_settings (
		household_id TEXT NOT NULL REFERENCES households(id),
		key          TEXT NOT NULL,
		value        TEXT NOT NULL,
		updated_by   TEXT NOT NULL REFERENCES users(id),
		updated_at   TEXT NOT NULL,
		PRIMARY KEY (household_id, key)
	);
	`
	if _, err := s.db.Exec(schema); err != nil {
		return fmt.Errorf("exec schema: %w", err)
	}
	return nil
}

// now returns the current time as RFC3339.
func now() string {
	return time.Now().UTC().Format(time.RFC3339)
}
