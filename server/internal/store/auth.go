package store

import (
	"crypto/sha256"
	"database/sql"
	"encoding/hex"
	"errors"
	"fmt"

	"github.com/google/uuid"
)

// ErrInvalidInvite is returned when an invite code does not exist.
var ErrInvalidInvite = errors.New("invalid invite code")

// ErrInviteClaimed is returned when an invite code was already used.
var ErrInviteClaimed = errors.New("invite code already claimed")

// ErrInvalidToken is returned when a bearer token does not match any user.
var ErrInvalidToken = errors.New("invalid token")

// User is an authenticated server user.
type User struct {
	ID          string
	DisplayName string
	HouseholdID string
}

// HashSHA256 returns the hex-encoded SHA-256 of s. Used for invite
// codes, tokens, and data payloads so plaintext never touches the DB.
func HashSHA256(s string) string {
	sum := sha256.Sum256([]byte(s))
	return hex.EncodeToString(sum[:])
}

// MintInvite stores a new invite code hash. The plaintext code is
// shown to the operator once and never persisted.
func (s *Store) MintInvite(plaintextCode string) error {
	_, err := s.db.Exec(
		`INSERT INTO invite_codes (code_hash, created_at) VALUES (?, ?)`,
		HashSHA256(plaintextCode), now(),
	)
	if err != nil {
		return fmt.Errorf("mint invite: %w", err)
	}
	return nil
}

// ClaimInvite exchanges an invite code for a new user and bearer
// token. The code must exist and be unclaimed. Returns the user and
// the plaintext token (shown once, stored as hash).
//
// On first claim, a default household is created and the user is
// added to it. Subsequent claims join the same household (v1: one
// household per server; N-household routing is a future extension).
func (s *Store) ClaimInvite(plaintextCode, plaintextToken string) (*User, error) {
	codeHash := HashSHA256(plaintextCode)
	tokenHash := HashSHA256(plaintextToken)

	tx, err := s.db.Begin()
	if err != nil {
		return nil, fmt.Errorf("begin: %w", err)
	}
	defer tx.Rollback()

	// Check the invite code exists and is unclaimed.
	var claimedBy sql.NullString
	err = tx.QueryRow(
		`SELECT claimed_by FROM invite_codes WHERE code_hash = ?`, codeHash,
	).Scan(&claimedBy)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, ErrInvalidInvite
	}
	if err != nil {
		return nil, fmt.Errorf("lookup invite: %w", err)
	}
	if claimedBy.Valid {
		return nil, ErrInviteClaimed
	}

	// Find or create the default household.
	householdID, err := defaultHousehold(tx)
	if err != nil {
		return nil, fmt.Errorf("default household: %w", err)
	}

	// Create the user.
	userID := uuid.NewString()
	if _, err := tx.Exec(
		`INSERT INTO users (id, created_at) VALUES (?, ?)`, userID, now(),
	); err != nil {
		return nil, fmt.Errorf("create user: %w", err)
	}

	// Mark the invite as claimed.
	if _, err := tx.Exec(
		`UPDATE invite_codes SET claimed_by = ? WHERE code_hash = ?`,
		userID, codeHash,
	); err != nil {
		return nil, fmt.Errorf("claim invite: %w", err)
	}

	// Add the user to the household.
	if _, err := tx.Exec(
		`INSERT INTO household_members (household_id, user_id, joined_at) VALUES (?, ?, ?)`,
		householdID, userID, now(),
	); err != nil {
		return nil, fmt.Errorf("add member: %w", err)
	}

	// Store the token hash.
	if _, err := tx.Exec(
		`INSERT INTO tokens (token_hash, user_id, created_at) VALUES (?, ?, ?)`,
		tokenHash, userID, now(),
	); err != nil {
		return nil, fmt.Errorf("store token: %w", err)
	}

	if err := tx.Commit(); err != nil {
		return nil, fmt.Errorf("commit: %w", err)
	}
	return &User{ID: userID, HouseholdID: householdID}, nil
}

// defaultHousehold returns the ID of the single default household,
// creating it on first call. v1 operates one household per server.
func defaultHousehold(tx *sql.Tx) (string, error) {
	var id string
	err := tx.QueryRow(`SELECT id FROM households LIMIT 1`).Scan(&id)
	if err == nil {
		return id, nil
	}
	if !errors.Is(err, sql.ErrNoRows) {
		return "", fmt.Errorf("lookup household: %w", err)
	}
	id = uuid.NewString()
	if _, err := tx.Exec(
		`INSERT INTO households (id, name, created_at) VALUES (?, ?, ?)`,
		id, "Home", now(),
	); err != nil {
		return "", fmt.Errorf("create household: %w", err)
	}
	return id, nil
}

// AuthenticateToken resolves a bearer token to a user. Updates
// last_used_at. Returns ErrInvalidToken if the token is unknown.
func (s *Store) AuthenticateToken(plaintextToken string) (*User, error) {
	tokenHash := HashSHA256(plaintextToken)
	var userID, householdID string
	err := s.db.QueryRow(
		`SELECT t.user_id, hm.household_id
		 FROM tokens t
		 JOIN household_members hm ON hm.user_id = t.user_id
		 WHERE t.token_hash = ?`,
		tokenHash,
	).Scan(&userID, &householdID)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, ErrInvalidToken
	}
	if err != nil {
		return nil, fmt.Errorf("authenticate: %w", err)
	}
	// Update last_used_at; best-effort, not critical.
	_, _ = s.db.Exec(
		`UPDATE tokens SET last_used_at = ? WHERE token_hash = ?`, now(), tokenHash,
	)
	return &User{ID: userID, HouseholdID: householdID}, nil
}
