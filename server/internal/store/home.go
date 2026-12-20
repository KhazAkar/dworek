package store

import (
	"fmt"
)

// Member is one household member in the home view.
type Member struct {
	UserID      string
	DisplayName string
}

// HomeSettings is a single household setting entry.
type HomeSetting struct {
	Key       string
	Value     string
	UpdatedBy string
	UpdatedAt string
}

// Home is the full household state returned by GET /api/v1/home.
type Home struct {
	HouseholdID string
	Name        string
	Members     []Member
	Settings    []HomeSetting
}

// GetHome returns the household state: name, members, and all
// household settings.
func (s *Store) GetHome(householdID string) (*Home, error) {
	var name string
	err := s.db.QueryRow(
		`SELECT name FROM households WHERE id = ?`, householdID,
	).Scan(&name)
	if err != nil {
		return nil, fmt.Errorf("lookup household: %w", err)
	}

	rows, err := s.db.Query(
		`SELECT u.id, u.display_name
		 FROM household_members hm
		 JOIN users u ON u.id = hm.user_id
		 WHERE hm.household_id = ?
		 ORDER BY hm.joined_at ASC`,
		householdID,
	)
	if err != nil {
		return nil, fmt.Errorf("query members: %w", err)
	}
	defer rows.Close()

	var members []Member
	for rows.Next() {
		var m Member
		if err := rows.Scan(&m.UserID, &m.DisplayName); err != nil {
			return nil, fmt.Errorf("scan member: %w", err)
		}
		members = append(members, m)
	}
	if err := rows.Err(); err != nil {
		return nil, fmt.Errorf("members rows: %w", err)
	}

	setRows, err := s.db.Query(
		`SELECT key, value, updated_by, updated_at
		 FROM household_settings
		 WHERE household_id = ?
		 ORDER BY key ASC`,
		householdID,
	)
	if err != nil {
		return nil, fmt.Errorf("query settings: %w", err)
	}
	defer setRows.Close()

	var settings []HomeSetting
	for setRows.Next() {
		var hs HomeSetting
		if err := setRows.Scan(&hs.Key, &hs.Value, &hs.UpdatedBy, &hs.UpdatedAt); err != nil {
			return nil, fmt.Errorf("scan setting: %w", err)
		}
		settings = append(settings, hs)
	}
	if err := setRows.Err(); err != nil {
		return nil, fmt.Errorf("settings rows: %w", err)
	}

	return &Home{
		HouseholdID: householdID,
		Name:        name,
		Members:     members,
		Settings:    settings,
	}, nil
}

// ApplyHomeSetting upserts one household setting. The change is
// attributed to updatedBy. This is the only write path for shared
// household state (ADR-2026-12-20-001).
func (s *Store) ApplyHomeSetting(householdID, key, value, updatedBy string) error {
	_, err := s.db.Exec(
		`INSERT INTO household_settings (household_id, key, value, updated_by, updated_at)
		 VALUES (?, ?, ?, ?, ?)
		 ON CONFLICT(household_id, key) DO UPDATE SET
		   value = excluded.value,
		   updated_by = excluded.updated_by,
		   updated_at = excluded.updated_at`,
		householdID, key, value, updatedBy, now(),
	)
	if err != nil {
		return fmt.Errorf("apply setting: %w", err)
	}
	return nil
}
