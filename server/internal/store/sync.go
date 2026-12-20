package store

import (
	"database/sql"
	"errors"
	"fmt"
)

// Entity is one row from the sync log.
type Entity struct {
	Seq       int64
	EntityID  string
	UserID    string
	Data      string
	UpdatedAt string
}

// validEntityTypes lists the four syncable entity types from the ADR.
var validEntityTypes = map[string]bool{
	"targets":  true,
	"diary":    true,
	"workouts": true,
	"settings": true,
}

// ValidEntityType reports whether t is a known sync entity type.
func ValidEntityType(t string) bool {
	return validEntityTypes[t]
}

// PullEntities returns entities of the given type visible to the
// caller, with seq > since, ordered by seq ascending, up to limit rows.
// Also returns the household's high-water mark for that entity type.
// The limit bounds memory and response size after long offline periods
// (fixes Devin REVIEW_0003). Client paginates via the returned seqs.
//
// Visibility rules (ADR-2026-12-20-001):
//   - Own entries: always visible.
//   - Partner's diary entries: visible only when the partner's
//     today-view toggle is ON (household_settings key
//     "partner_today_view.<owner_user_id>" = "true").
//   - Partner's targets/workouts/settings: never visible.
func (s *Store) PullEntities(entityType, householdID, userID string, since int64, limit int) ([]Entity, int64, error) {
	if !ValidEntityType(entityType) {
		return nil, 0, fmt.Errorf("unknown entity type: %s", entityType)
	}
	if limit <= 0 || limit > 1000 {
		limit = 500
	}

	rows, err := s.db.Query(
		`SELECT se.seq, se.entity_id, se.user_id, se.data, se.updated_at
		 FROM sync_entities se
		 WHERE se.entity_type = ?
		   AND se.household_id = ?
		   AND se.seq > ?
		   AND (
		     se.user_id = ?
		     OR (
		       se.entity_type = 'diary'
		       AND EXISTS (
		         SELECT 1 FROM household_settings hs
		         WHERE hs.household_id = se.household_id
		           AND hs.key = 'partner_today_view.' || se.user_id
		           AND hs.value = 'true'
		       )
		     )
		   )
		 ORDER BY se.seq ASC
		 LIMIT ?`,
		entityType, householdID, since, userID, limit,
	)
	if err != nil {
		return nil, 0, fmt.Errorf("pull query: %w", err)
	}
	defer rows.Close()

	var entities []Entity
	for rows.Next() {
		var e Entity
		if err := rows.Scan(&e.Seq, &e.EntityID, &e.UserID, &e.Data, &e.UpdatedAt); err != nil {
			return nil, 0, fmt.Errorf("scan row: %w", err)
		}
		entities = append(entities, e)
	}
	if err := rows.Err(); err != nil {
		return nil, 0, fmt.Errorf("rows: %w", err)
	}

	// high_water_seq is the seq of the last RETURNED row, so the client's
	// next pull continues from where this page ended (fixes Devin BUG_0001:
	// absolute max caused skipped rows when limit < total pending).
	// When no rows are returned, fall back to the absolute max for gap
	// detection (client ahead of server after restore).
	var highWater int64
	if len(entities) > 0 {
		highWater = entities[len(entities)-1].Seq
	} else {
		highWater, err = s.highWaterMark(entityType, householdID)
		if err != nil {
			return nil, 0, err
		}
	}
	return entities, highWater, nil
}

// highWaterMark returns the maximum seq for an entity type within a
// household, regardless of visibility. Used as the pull cursor.
func (s *Store) highWaterMark(entityType, householdID string) (int64, error) {
	var hw int64
	err := s.db.QueryRow(
		`SELECT COALESCE(MAX(seq), 0) FROM sync_entities
		 WHERE entity_type = ? AND household_id = ?`,
		entityType, householdID,
	).Scan(&hw)
	if err != nil {
		return 0, fmt.Errorf("high water mark: %w", err)
	}
	return hw, nil
}

// PushResult is the outcome of pushing one entity.
type PushResult struct {
	EntityID string
	Seq      int64
}

// PushEntities inserts a batch of entities. Each push creates a new
// row with the next seq (no in-place updates). Idempotency: if the
// latest row for the same (entity_type, entity_id) has the same
// data_hash, the existing seq is returned without a new row.
//
// Returns the assigned results and the new high-water mark.
func (s *Store) PushEntities(entityType, householdID, userID string, entities []Entity) ([]PushResult, int64, error) {
	if !ValidEntityType(entityType) {
		return nil, 0, fmt.Errorf("unknown entity type: %s", entityType)
	}
	if len(entities) == 0 {
		return nil, 0, fmt.Errorf("empty batch")
	}
	if len(entities) > 100 {
		return nil, 0, fmt.Errorf("batch exceeds 100 entities")
	}

	tx, err := s.db.Begin()
	if err != nil {
		return nil, 0, fmt.Errorf("begin: %w", err)
	}
	defer tx.Rollback()

	results := make([]PushResult, 0, len(entities))
	for _, e := range entities {
		dataHash := HashSHA256(e.Data)

		// Idempotency check: same entity_id + same data_hash as the
		// latest row means this is a retry, not a new change.
		var latestSeq int64
		var latestHash string
		err := tx.QueryRow(
			`SELECT seq, data_hash FROM sync_entities
			 WHERE entity_type = ? AND entity_id = ?
			 ORDER BY seq DESC LIMIT 1`,
			entityType, e.EntityID,
		).Scan(&latestSeq, &latestHash)
		if err == nil && latestHash == dataHash {
			results = append(results, PushResult{EntityID: e.EntityID, Seq: latestSeq})
			continue
		}
		if err != nil && !errors.Is(err, sql.ErrNoRows) {
			return nil, 0, fmt.Errorf("idempotency check: %w", err)
		}

		// Insert new row.
		res, err := tx.Exec(
			`INSERT INTO sync_entities
			 (entity_type, entity_id, user_id, household_id, data, data_hash, updated_at)
			 VALUES (?, ?, ?, ?, ?, ?, ?)`,
			entityType, e.EntityID, userID, householdID, e.Data, dataHash, now(),
		)
		if err != nil {
			return nil, 0, fmt.Errorf("insert entity: %w", err)
		}
		seq, err := res.LastInsertId()
		if err != nil {
			return nil, 0, fmt.Errorf("last insert id: %w", err)
		}
		results = append(results, PushResult{EntityID: e.EntityID, Seq: seq})
	}

	if err := tx.Commit(); err != nil {
		return nil, 0, fmt.Errorf("commit: %w", err)
	}

	highWater, err := s.highWaterMark(entityType, householdID)
	if err != nil {
		return nil, 0, err
	}
	return results, highWater, nil
}
