package api_test

import (
	"bytes"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/google/uuid"

	"gitlab.com/r3xxar/dworek/server/internal/api"
	"gitlab.com/r3xxar/dworek/server/internal/store"
)

// testEnv wraps an in-memory store and HTTP test server.
type testEnv struct {
	store  *store.Store
	server *httptest.Server
	admin  *httptest.Server
}

// newTestEnv creates an isolated test environment.
func newTestEnv(t *testing.T) *testEnv {
	t.Helper()
	st, err := store.New(":memory:")
	if err != nil {
		t.Fatalf("store: %v", err)
	}
	t.Cleanup(func() { st.Close() })

	srv := api.New(st)
	ts := httptest.NewServer(srv.Handler())
	t.Cleanup(ts.Close)

	as := httptest.NewServer(srv.AdminHandler())
	t.Cleanup(as.Close)

	return &testEnv{store: st, server: ts, admin: as}
}

// mintInvite stores an invite code directly in the test store.
func (e *testEnv) mintInvite(t *testing.T, code string) {
	t.Helper()
	if err := e.store.MintInvite(code); err != nil {
		t.Fatalf("mint invite: %v", err)
	}
}

// claimInvite exchanges an invite code for a token via the API.
func (e *testEnv) claimInvite(t *testing.T, code string) (token, userID, householdID string) {
	t.Helper()
	body := fmt.Sprintf(`{"invite_code": %q}`, code)
	resp, err := http.Post(e.server.URL+"/api/v1/auth/token", "application/json", strings.NewReader(body))
	if err != nil {
		t.Fatalf("auth request: %v", err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("auth status = %d, want 200", resp.StatusCode)
	}
	var r struct {
		Token       string `json:"token"`
		UserID      string `json:"user_id"`
		HouseholdID string `json:"household_id"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&r); err != nil {
		t.Fatalf("decode auth response: %v", err)
	}
	return r.Token, r.UserID, r.HouseholdID
}

// doJSON sends an authenticated JSON request and returns the response.
func (e *testEnv) doJSON(t *testing.T, method, path, token string, body any) *http.Response {
	t.Helper()
	var buf bytes.Buffer
	if body != nil {
		if err := json.NewEncoder(&buf).Encode(body); err != nil {
			t.Fatalf("encode body: %v", err)
		}
	}
	req, err := http.NewRequest(method, e.server.URL+path, &buf)
	if err != nil {
		t.Fatalf("new request: %v", err)
	}
	req.Header.Set("Content-Type", "application/json")
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatalf("do request: %v", err)
	}
	return resp
}

// pushEntries pushes diary entities and returns the assigned seqs.
func (e *testEnv) pushEntries(t *testing.T, token, entityType string, entries []map[string]string) []int64 {
	t.Helper()
	body := map[string]any{"entities": entries}
	resp := e.doJSON(t, "POST", "/api/v1/sync/"+entityType, token, body)
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("push status = %d, want 200", resp.StatusCode)
	}
	var r struct {
		Assigned []struct {
			EntityID string `json:"entity_id"`
			Seq      int64  `json:"seq"`
		} `json:"assigned"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&r); err != nil {
		t.Fatalf("decode push response: %v", err)
	}
	seqs := make([]int64, len(r.Assigned))
	for i, a := range r.Assigned {
		seqs[i] = a.Seq
	}
	return seqs
}

// pullEntries pulls entities of the given type since the given seq.
func (e *testEnv) pullEntries(t *testing.T, token, entityType string, since int64) ([]map[string]any, int64) {
	t.Helper()
	path := fmt.Sprintf("/api/v1/sync/%s?since=%d", entityType, since)
	resp := e.doJSON(t, "GET", path, token, nil)
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("pull status = %d, want 200", resp.StatusCode)
	}
	var r struct {
		Entities     []map[string]any `json:"entities"`
		HighWaterSeq int64            `json:"high_water_seq"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&r); err != nil {
		t.Fatalf("decode pull response: %v", err)
	}
	return r.Entities, r.HighWaterSeq
}

// --- Verification items from ADR-2026-12-20-001 ---

// V1: GIVEN a valid unclaimed invite code, WHEN POST /api/v1/auth/token,
// THEN 200 with {token, user_id, household_id}; the code is marked claimed.
func TestAuthToken_ValidInvite(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-alpha")

	token, userID, householdID := env.claimInvite(t, "code-alpha")
	if token == "" || userID == "" || householdID == "" {
		t.Fatal("expected non-empty token, user_id, household_id")
	}
	if _, err := uuid.Parse(userID); err != nil {
		t.Fatalf("user_id is not a UUID: %v", err)
	}
}

// V2: GIVEN an invalid invite code, WHEN POST /api/v1/auth/token, THEN 401.
func TestAuthToken_InvalidInvite(t *testing.T) {
	env := newTestEnv(t)
	body := `{"invite_code": "nonexistent"}`
	resp, err := http.Post(env.server.URL+"/api/v1/auth/token", "application/json", strings.NewReader(body))
	if err != nil {
		t.Fatalf("request: %v", err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("status = %d, want 401", resp.StatusCode)
	}
}

// V3: GIVEN an already-claimed invite code, WHEN POST /api/v1/auth/token, THEN 409.
func TestAuthToken_AlreadyClaimed(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-beta")
	env.claimInvite(t, "code-beta")

	body := `{"invite_code": "code-beta"}`
	resp, err := http.Post(env.server.URL+"/api/v1/auth/token", "application/json", strings.NewReader(body))
	if err != nil {
		t.Fatalf("request: %v", err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusConflict {
		t.Fatalf("status = %d, want 409", resp.StatusCode)
	}
}

// V4: GIVEN no Authorization header, WHEN any /api/v1/sync/* or
// /api/v1/home endpoint, THEN 401.
func TestAuth_MissingToken(t *testing.T) {
	env := newTestEnv(t)
	endpoints := []struct {
		method string
		path   string
	}{
		{"GET", "/api/v1/sync/diary?since=0"},
		{"POST", "/api/v1/sync/diary"},
		{"GET", "/api/v1/home"},
		{"POST", "/api/v1/home/apply"},
	}
	for _, ep := range endpoints {
		req, _ := http.NewRequest(ep.method, env.server.URL+ep.path, nil)
		resp, err := http.DefaultClient.Do(req)
		if err != nil {
			t.Fatalf("%s %s: %v", ep.method, ep.path, err)
		}
		resp.Body.Close()
		if resp.StatusCode != http.StatusUnauthorized {
			t.Errorf("%s %s: status = %d, want 401", ep.method, ep.path, resp.StatusCode)
		}
	}
}

// V6: GIVEN a request to POST /api/v1/admin/invite from localhost,
// WHEN received, THEN 200 with {invite_code}; only the SHA-256 hash is persisted.
func TestAdminInvite_MintsCode(t *testing.T) {
	env := newTestEnv(t)
	resp, err := http.Post(env.admin.URL+"/api/v1/admin/invite", "application/json", nil)
	if err != nil {
		t.Fatalf("request: %v", err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("status = %d, want 200", resp.StatusCode)
	}
	var r struct {
		InviteCode string `json:"invite_code"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&r); err != nil {
		t.Fatalf("decode: %v", err)
	}
	if r.InviteCode == "" {
		t.Fatal("expected non-empty invite_code")
	}

	// The minted code must be usable for auth.
	env.claimInvite(t, r.InviteCode)
}

// V7: GIVEN a valid token and empty store, WHEN GET /api/v1/sync/diary?since=0,
// THEN 200 with {entities: [], high_water_seq: 0}.
func TestSyncPull_EmptyStore(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-gamma")
	token, _, _ := env.claimInvite(t, "code-gamma")

	entities, hw := env.pullEntries(t, token, "diary", 0)
	if len(entities) != 0 {
		t.Fatalf("entities = %d, want 0", len(entities))
	}
	if hw != 0 {
		t.Fatalf("high_water_seq = %d, want 0", hw)
	}
}

// V8: GIVEN a valid token, WHEN POST /api/v1/sync/diary with 2 new entities,
// THEN 200 with assigned seqs 1,2 and high_water_seq: 2.
func TestSyncPush_TwoNewEntities(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-delta")
	token, _, _ := env.claimInvite(t, "code-delta")

	entries := []map[string]string{
		{"entity_id": uuid.NewString(), "data": `{"kcal": 500}`},
		{"entity_id": uuid.NewString(), "data": `{"kcal": 300}`},
	}
	seqs := env.pushEntries(t, token, "diary", entries)
	if len(seqs) != 2 {
		t.Fatalf("assigned = %d, want 2", len(seqs))
	}
	if seqs[0] != 1 || seqs[1] != 2 {
		t.Fatalf("seqs = %v, want [1 2]", seqs)
	}

	_, hw := env.pullEntries(t, token, "diary", 0)
	if hw != 2 {
		t.Fatalf("high_water_seq = %d, want 2", hw)
	}
}

// V9: GIVEN a diary entity pushed with seq 1, WHEN the same (entity_id, data)
// is pushed again (retry), THEN 200 with the existing seq 1 returned;
// no new row created (idempotent).
func TestSyncPush_IdempotentRetry(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-epsilon")
	token, _, _ := env.claimInvite(t, "code-epsilon")

	entityID := uuid.NewString()
	data := `{"kcal": 500}`
	entries := []map[string]string{{"entity_id": entityID, "data": data}}

	seqs1 := env.pushEntries(t, token, "diary", entries)
	seqs2 := env.pushEntries(t, token, "diary", entries)

	if seqs1[0] != 1 {
		t.Fatalf("first push seq = %d, want 1", seqs1[0])
	}
	if seqs2[0] != 1 {
		t.Fatalf("retry push seq = %d, want 1 (idempotent)", seqs2[0])
	}

	// Verify only one row exists.
	entities, hw := env.pullEntries(t, token, "diary", 0)
	if len(entities) != 1 {
		t.Fatalf("entities = %d, want 1 (no duplicate row)", len(entities))
	}
	if hw != 1 {
		t.Fatalf("high_water_seq = %d, want 1", hw)
	}
}

// V10: GIVEN a diary entity pushed with seq 1, WHEN an edit is pushed with
// the same entity_id and different data, THEN a new row with seq 2 is created;
// pull returns both rows; client renders seq 2.
func TestSyncPush_EditCreatesNewVersion(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-zeta")
	token, _, _ := env.claimInvite(t, "code-zeta")

	entityID := uuid.NewString()
	seqs1 := env.pushEntries(t, token, "diary", []map[string]string{
		{"entity_id": entityID, "data": `{"kcal": 500}`},
	})
	seqs2 := env.pushEntries(t, token, "diary", []map[string]string{
		{"entity_id": entityID, "data": `{"kcal": 600}`},
	})

	if seqs1[0] != 1 || seqs2[0] != 2 {
		t.Fatalf("seqs = [%d %d], want [1 2]", seqs1[0], seqs2[0])
	}

	entities, _ := env.pullEntries(t, token, "diary", 0)
	if len(entities) != 2 {
		t.Fatalf("entities = %d, want 2 (both versions in log)", len(entities))
	}
}

// V11: GIVEN a diary entity at seq 2, WHEN a tombstone {"_deleted": true}
// is pushed with the same entity_id, THEN a new row with seq 3 is created.
func TestSyncPush_TombstoneDelete(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-eta")
	token, _, _ := env.claimInvite(t, "code-eta")

	entityID := uuid.NewString()
	env.pushEntries(t, token, "diary", []map[string]string{
		{"entity_id": entityID, "data": `{"kcal": 500}`},
	})
	env.pushEntries(t, token, "diary", []map[string]string{
		{"entity_id": entityID, "data": `{"kcal": 600}`},
	})
	seqs := env.pushEntries(t, token, "diary", []map[string]string{
		{"entity_id": entityID, "data": `{"_deleted": true}`},
	})

	if seqs[0] != 3 {
		t.Fatalf("tombstone seq = %d, want 3", seqs[0])
	}

	entities, _ := env.pullEntries(t, token, "diary", 0)
	if len(entities) != 3 {
		t.Fatalf("entities = %d, want 3 (create + edit + tombstone)", len(entities))
	}
	// The latest row is the tombstone.
	latest := entities[2]
	if latest["data"] != `{"_deleted": true}` {
		t.Fatalf("latest data = %v, want tombstone", latest["data"])
	}
}

// V12: GIVEN user A pushed a diary entry (seq 1), WHEN user B (same
// household, partner today-view ON) pulls ?since=0, THEN the entry is returned.
func TestSyncPull_PartnerDiaryVisibleWhenToggleOn(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-theta")
	env.mintInvite(t, "code-iota")
	tokenA, userA, _ := env.claimInvite(t, "code-theta")
	tokenB, _, _ := env.claimInvite(t, "code-iota")

	// User A pushes a diary entry.
	env.pushEntries(t, tokenA, "diary", []map[string]string{
		{"entity_id": uuid.NewString(), "data": `{"kcal": 500}`},
	})

	// User A enables partner today-view for their own diary.
	resp := env.doJSON(t, "POST", "/api/v1/home/apply", tokenA, map[string]string{
		"key":   "partner_today_view." + userA,
		"value": "true",
	})
	resp.Body.Close()
	if resp.StatusCode != http.StatusNoContent {
		t.Fatalf("apply status = %d, want 204", resp.StatusCode)
	}

	// User B pulls and sees A's entry.
	entities, _ := env.pullEntries(t, tokenB, "diary", 0)
	if len(entities) != 1 {
		t.Fatalf("B sees %d entities, want 1 (A's entry visible)", len(entities))
	}
}

// V13: GIVEN user A pushed a diary entry, WHEN user B (partner today-view
// OFF for A) pulls, THEN A's entry is NOT returned; B's own entries are.
func TestSyncPull_PartnerDiaryHiddenWhenToggleOff(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-kappa")
	env.mintInvite(t, "code-lambda")
	tokenA, _, _ := env.claimInvite(t, "code-kappa")
	tokenB, _, _ := env.claimInvite(t, "code-lambda")

	// User A pushes a diary entry. No today-view toggle set (default OFF).
	env.pushEntries(t, tokenA, "diary", []map[string]string{
		{"entity_id": uuid.NewString(), "data": `{"kcal": 500}`},
	})

	// User B pushes their own diary entry.
	env.pushEntries(t, tokenB, "diary", []map[string]string{
		{"entity_id": uuid.NewString(), "data": `{"kcal": 300}`},
	})

	// User B pulls: sees only their own entry, not A's.
	entities, _ := env.pullEntries(t, tokenB, "diary", 0)
	if len(entities) != 1 {
		t.Fatalf("B sees %d entities, want 1 (only own)", len(entities))
	}
}

// V14: GIVEN POST /api/v1/home/apply with a setting, WHEN user A pulls
// GET /api/v1/home, THEN the setting reflects the change with updated_by.
func TestHomeApply_SettingVisibleToAll(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-mu")
	env.mintInvite(t, "code-nu")
	tokenA, _, _ := env.claimInvite(t, "code-mu")
	tokenB, userB, _ := env.claimInvite(t, "code-nu")

	// User B applies a household setting.
	resp := env.doJSON(t, "POST", "/api/v1/home/apply", tokenB, map[string]string{
		"key":   "partner_today_view." + userB,
		"value": "false",
	})
	resp.Body.Close()
	if resp.StatusCode != http.StatusNoContent {
		t.Fatalf("apply status = %d, want 204", resp.StatusCode)
	}

	// User A pulls home and sees the setting attributed to B.
	resp = env.doJSON(t, "GET", "/api/v1/home", tokenA, nil)
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("home status = %d, want 200", resp.StatusCode)
	}
	var home struct {
		Settings []struct {
			Key       string `json:"key"`
			Value     string `json:"value"`
			UpdatedBy string `json:"updated_by"`
		} `json:"settings"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&home); err != nil {
		t.Fatalf("decode home: %v", err)
	}
	if len(home.Settings) != 1 {
		t.Fatalf("settings = %d, want 1", len(home.Settings))
	}
	s := home.Settings[0]
	if s.Key != "partner_today_view."+userB {
		t.Fatalf("key = %q, want partner_today_view.%s", s.Key, userB)
	}
	if s.Value != "false" {
		t.Fatalf("value = %q, want false", s.Value)
	}
	if s.UpdatedBy != userB {
		t.Fatalf("updated_by = %q, want %s", s.UpdatedBy, userB)
	}
}

// V15: GIVEN a pull with ?since=999 when high-water is 5, WHEN GET
// /api/v1/sync/diary, THEN empty entities + high_water_seq: 5.
func TestSyncPull_GapDetected(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-xi")
	token, _, _ := env.claimInvite(t, "code-xi")

	// Push 5 entities to bring high-water to 5.
	entries := make([]map[string]string, 5)
	for i := range entries {
		entries[i] = map[string]string{
			"entity_id": uuid.NewString(),
			"data":      fmt.Sprintf(`{"n": %d}`, i),
		}
	}
	env.pushEntries(t, token, "diary", entries)

	// Pull with since=999 (ahead of high-water).
	entities, hw := env.pullEntries(t, token, "diary", 999)
	if len(entities) != 0 {
		t.Fatalf("entities = %d, want 0", len(entities))
	}
	if hw != 5 {
		t.Fatalf("high_water_seq = %d, want 5", hw)
	}
}

// V16: GIVEN a push batch of 101 entities, WHEN POST /api/v1/sync/diary,
// THEN 400 (batch limit is 100).
func TestSyncPush_BatchLimitExceeded(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-omicron")
	token, _, _ := env.claimInvite(t, "code-omicron")

	entries := make([]map[string]string, 101)
	for i := range entries {
		entries[i] = map[string]string{
			"entity_id": uuid.NewString(),
			"data":      `{"n": 1}`,
		}
	}
	resp := env.doJSON(t, "POST", "/api/v1/sync/diary", token, map[string]any{"entities": entries})
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", resp.StatusCode)
	}
}

// V17: GIVEN a push with a malformed entity_id (not a UUID), WHEN
// POST /api/v1/sync/diary, THEN 400.
func TestSyncPush_MalformedEntityID(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-pi")
	token, _, _ := env.claimInvite(t, "code-pi")

	resp := env.doJSON(t, "POST", "/api/v1/sync/diary", token, map[string]any{
		"entities": []map[string]string{
			{"entity_id": "not-a-uuid", "data": `{"kcal": 500}`},
		},
	})
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", resp.StatusCode)
	}
}

// ADR-2026-12-20-005 V1: GIVEN 700 pending rows, WHEN pull with since=0,
// THEN 500 rows returned with high_water_seq = seq of row 500.
func TestSyncPull_PaginationFirstPage(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-page1")
	token, _, _ := env.claimInvite(t, "code-page1")

	// Push 700 entries in batches of 100 (batch limit).
	for batch := 0; batch < 7; batch++ {
		entries := make([]map[string]string, 100)
		for i := range entries {
			entries[i] = map[string]string{
				"entity_id": uuid.NewString(),
				"data":      fmt.Sprintf(`{"n":%d}`, batch*100+i),
			}
		}
		env.pushEntries(t, token, "diary", entries)
	}

	// First page: should return 500 rows, high_water = 500.
	entities, hw := env.pullEntries(t, token, "diary", 0)
	if len(entities) != 500 {
		t.Fatalf("first page: entities = %d, want 500", len(entities))
	}
	if hw != 500 {
		t.Fatalf("first page: high_water_seq = %d, want 500", hw)
	}

	// Second page: should return 200 rows, high_water = 700.
	entities2, hw2 := env.pullEntries(t, token, "diary", hw)
	if len(entities2) != 200 {
		t.Fatalf("second page: entities = %d, want 200", len(entities2))
	}
	if hw2 != 700 {
		t.Fatalf("second page: high_water_seq = %d, want 700", hw2)
	}

	// Third page: should return 0 rows, high_water = 700 (absolute max).
	entities3, hw3 := env.pullEntries(t, token, "diary", hw2)
	if len(entities3) != 0 {
		t.Fatalf("third page: entities = %d, want 0", len(entities3))
	}
	if hw3 != 700 {
		t.Fatalf("third page: high_water_seq = %d, want 700", hw3)
	}
}

// ADR-2026-12-20-005 V4: GIVEN limit clamping, WHEN pull, THEN limit is clamped.
// The API uses a fixed limit of 500; this tests the store-level clamping.
func TestSyncPull_ExactlyAtLimit(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-limit")
	token, _, _ := env.claimInvite(t, "code-limit")

	// Push exactly 500 entries.
	for batch := 0; batch < 5; batch++ {
		entries := make([]map[string]string, 100)
		for i := range entries {
			entries[i] = map[string]string{
				"entity_id": uuid.NewString(),
				"data":      `{"n":1}`,
			}
		}
		env.pushEntries(t, token, "diary", entries)
	}

	// Pull: should return all 500, high_water = 500.
	entities, hw := env.pullEntries(t, token, "diary", 0)
	if len(entities) != 500 {
		t.Fatalf("entities = %d, want 500", len(entities))
	}
	if hw != 500 {
		t.Fatalf("high_water_seq = %d, want 500", hw)
	}

	// Next pull: 0 rows, high_water = 500 (absolute max, no gap).
	entities2, hw2 := env.pullEntries(t, token, "diary", 500)
	if len(entities2) != 0 {
		t.Fatalf("second pull: entities = %d, want 0", len(entities2))
	}
	if hw2 != 500 {
		t.Fatalf("second pull: high_water_seq = %d, want 500", hw2)
	}
}

// ADR-2026-12-20-005 V3: GIVEN 0 pending rows and client cursor ahead,
// WHEN pull, THEN 0 rows with high_water = server absolute max (gap detection).
func TestSyncPull_GapDetectionAfterRestore(t *testing.T) {
	env := newTestEnv(t)
	env.mintInvite(t, "code-gap")
	token, _, _ := env.claimInvite(t, "code-gap")

	// Push 5 entries (seqs 1-5).
	entries := make([]map[string]string, 5)
	for i := range entries {
		entries[i] = map[string]string{
			"entity_id": uuid.NewString(),
			"data":      `{"n":1}`,
		}
	}
	env.pushEntries(t, token, "diary", entries)

	// Simulate server restore: client cursor is 100 (from before restore),
	// server only has 5 entries. Pull with since=100 should return 0 rows
	// and high_water=5 (absolute max), signaling a gap.
	entities, hw := env.pullEntries(t, token, "diary", 100)
	if len(entities) != 0 {
		t.Fatalf("entities = %d, want 0", len(entities))
	}
	if hw != 5 {
		t.Fatalf("high_water_seq = %d, want 5 (gap detected)", hw)
	}
	if hw >= 100 {
		t.Fatal("high_water_seq should be less than client cursor (gap signal)")
	}
}
