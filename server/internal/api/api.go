// Package api provides the HTTP handlers for the dworek sync server.
// All endpoints derive from ADR-2026-12-20-001.
package api

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net/http"
	"strings"

	"github.com/google/uuid"

	"gitlab.com/r3xxar/dworek/server/internal/store"
)

// Server holds the API dependencies.
type Server struct {
	store *store.Store
}

// New creates an API server backed by the given store.
func New(s *store.Store) *Server {
	return &Server{store: s}
}

// Handler returns the root HTTP handler with all routes registered.
func (s *Server) Handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /healthz", handleHealthz)
	mux.HandleFunc("POST /api/v1/auth/token", s.handleAuthToken)
	mux.HandleFunc("GET /api/v1/sync/{entity}", s.withAuth(s.handleSyncPull))
	mux.HandleFunc("POST /api/v1/sync/{entity}", s.withAuth(s.handleSyncPush))
	mux.HandleFunc("GET /api/v1/home", s.withAuth(s.handleHomeGet))
	mux.HandleFunc("POST /api/v1/home/apply", s.withAuth(s.handleHomeApply))
	return mux
}

// AdminHandler returns the admin HTTP handler. Bind this to
// 127.0.0.1 only; the localhost bind is the security boundary.
func (s *Server) AdminHandler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("POST /api/v1/admin/invite", s.handleAdminInvite)
	return mux
}

func handleHealthz(w http.ResponseWriter, r *http.Request) {
	w.WriteHeader(http.StatusNoContent)
}

// --- Auth middleware ---

// contextKey is the type for request-scoped values.
type contextKey string

const userContextKey contextKey = "user"

// setUser returns a context carrying the authenticated user.
func setUser(r *http.Request, user *store.User) context.Context {
	return context.WithValue(r.Context(), userContextKey, user)
}

// getUser extracts the authenticated user from the request context.
// Only called inside withAuth-wrapped handlers.
func getUser(r *http.Request) *store.User {
	user, _ := r.Context().Value(userContextKey).(*store.User)
	return user
}

// withAuth wraps a handler with bearer token authentication.
func (s *Server) withAuth(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		token, ok := bearerToken(r)
		if !ok {
			writeError(w, http.StatusUnauthorized, "missing or malformed Authorization header")
			return
		}
		user, err := s.store.AuthenticateToken(token)
		if errors.Is(err, store.ErrInvalidToken) {
			writeError(w, http.StatusUnauthorized, "invalid token")
			return
		}
		if err != nil {
			log.Printf("auth error: %v", err)
			writeError(w, http.StatusInternalServerError, "internal error")
			return
		}
		next(w, r.WithContext(setUser(r, user)))
	}
}

// bearerToken extracts the token from the Authorization header.
func bearerToken(r *http.Request) (string, bool) {
	h := r.Header.Get("Authorization")
	if h == "" {
		return "", false
	}
	parts := strings.SplitN(h, " ", 2)
	if len(parts) != 2 || !strings.EqualFold(parts[0], "Bearer") {
		return "", false
	}
	return parts[1], true
}

// --- Auth endpoints ---

type authTokenRequest struct {
	InviteCode string `json:"invite_code"`
}

type authTokenResponse struct {
	Token       string `json:"token"`
	UserID      string `json:"user_id"`
	HouseholdID string `json:"household_id"`
}

func (s *Server) handleAuthToken(w http.ResponseWriter, r *http.Request) {
	var req authTokenRequest
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeError(w, http.StatusBadRequest, "invalid JSON body")
		return
	}
	if req.InviteCode == "" {
		writeError(w, http.StatusBadRequest, "invite_code is required")
		return
	}

	token := generateToken()
	user, err := s.store.ClaimInvite(req.InviteCode, token)
	if errors.Is(err, store.ErrInvalidInvite) {
		writeError(w, http.StatusUnauthorized, "invalid invite code")
		return
	}
	if errors.Is(err, store.ErrInviteClaimed) {
		writeError(w, http.StatusConflict, "invite code already claimed")
		return
	}
	if err != nil {
		log.Printf("claim invite: %v", err)
		writeError(w, http.StatusInternalServerError, "internal error")
		return
	}

	writeJSON(w, http.StatusOK, authTokenResponse{
		Token:       token,
		UserID:      user.ID,
		HouseholdID: user.HouseholdID,
	})
}

// generateToken returns 32 random bytes as a hex string (64 chars).
func generateToken() string {
	b := make([]byte, 32)
	if _, err := rand.Read(b); err != nil {
		panic(fmt.Sprintf("crypto/rand: %v", err))
	}
	return hex.EncodeToString(b)
}

// --- Sync endpoints ---

type pullResponse struct {
	Entities     []entityJSON `json:"entities"`
	HighWaterSeq int64        `json:"high_water_seq"`
}

type entityJSON struct {
	Seq       int64  `json:"seq"`
	EntityID  string `json:"entity_id"`
	UserID    string `json:"user_id"`
	Data      string `json:"data"`
	UpdatedAt string `json:"updated_at"`
}

func (s *Server) handleSyncPull(w http.ResponseWriter, r *http.Request) {
	user := getUser(r)
	entityType := r.PathValue("entity")
	if !store.ValidEntityType(entityType) {
		writeError(w, http.StatusBadRequest, "unknown entity type")
		return
	}

	since := int64(0)
	if q := r.URL.Query().Get("since"); q != "" {
		if _, err := fmt.Sscanf(q, "%d", &since); err != nil {
			writeError(w, http.StatusBadRequest, "invalid since parameter")
			return
		}
	}

	entities, highWater, err := s.store.PullEntities(entityType, user.HouseholdID, user.ID, since, 500)
	if err != nil {
		log.Printf("pull: %v", err)
		writeError(w, http.StatusInternalServerError, "internal error")
		return
	}

	resp := pullResponse{
		Entities:     make([]entityJSON, 0, len(entities)),
		HighWaterSeq: highWater,
	}
	for _, e := range entities {
		resp.Entities = append(resp.Entities, entityJSON{
			Seq:       e.Seq,
			EntityID:  e.EntityID,
			UserID:    e.UserID,
			Data:      e.Data,
			UpdatedAt: e.UpdatedAt,
		})
	}
	writeJSON(w, http.StatusOK, resp)
}

type pushRequest struct {
	Entities []pushEntity `json:"entities"`
}

type pushEntity struct {
	EntityID string `json:"entity_id"`
	Data     string `json:"data"`
}

type pushResponse struct {
	Assigned     []pushResultJSON `json:"assigned"`
	HighWaterSeq int64            `json:"high_water_seq"`
}

type pushResultJSON struct {
	EntityID string `json:"entity_id"`
	Seq      int64  `json:"seq"`
}

func (s *Server) handleSyncPush(w http.ResponseWriter, r *http.Request) {
	user := getUser(r)
	entityType := r.PathValue("entity")
	if !store.ValidEntityType(entityType) {
		writeError(w, http.StatusBadRequest, "unknown entity type")
		return
	}

	var req pushRequest
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeError(w, http.StatusBadRequest, "invalid JSON body")
		return
	}
	if len(req.Entities) == 0 {
		writeError(w, http.StatusBadRequest, "entities is required")
		return
	}
	if len(req.Entities) > 100 {
		writeError(w, http.StatusBadRequest, "batch exceeds 100 entities")
		return
	}

	// Validate envelope: entity_id must be a UUID, data must be JSON.
	entities := make([]store.Entity, 0, len(req.Entities))
	for _, pe := range req.Entities {
		if _, err := uuid.Parse(pe.EntityID); err != nil {
			writeError(w, http.StatusBadRequest, "entity_id must be a valid UUID")
			return
		}
		if !json.Valid([]byte(pe.Data)) {
			writeError(w, http.StatusBadRequest, "data must be valid JSON")
			return
		}
		entities = append(entities, store.Entity{
			EntityID: pe.EntityID,
			Data:     pe.Data,
		})
	}

	results, highWater, err := s.store.PushEntities(entityType, user.HouseholdID, user.ID, entities)
	if err != nil {
		log.Printf("push: %v", err)
		writeError(w, http.StatusInternalServerError, "internal error")
		return
	}

	resp := pushResponse{
		Assigned:     make([]pushResultJSON, 0, len(results)),
		HighWaterSeq: highWater,
	}
	for _, pr := range results {
		resp.Assigned = append(resp.Assigned, pushResultJSON{
			EntityID: pr.EntityID,
			Seq:      pr.Seq,
		})
	}
	writeJSON(w, http.StatusOK, resp)
}

// --- Home endpoints ---

type homeResponse struct {
	HouseholdID string            `json:"household_id"`
	Name        string            `json:"name"`
	Members     []memberJSON      `json:"members"`
	Settings    []homeSettingJSON `json:"settings"`
}

type memberJSON struct {
	UserID      string `json:"user_id"`
	DisplayName string `json:"display_name"`
}

type homeSettingJSON struct {
	Key       string `json:"key"`
	Value     string `json:"value"`
	UpdatedBy string `json:"updated_by"`
	UpdatedAt string `json:"updated_at"`
}

func (s *Server) handleHomeGet(w http.ResponseWriter, r *http.Request) {
	user := getUser(r)
	home, err := s.store.GetHome(user.HouseholdID)
	if err != nil {
		log.Printf("get home: %v", err)
		writeError(w, http.StatusInternalServerError, "internal error")
		return
	}

	resp := homeResponse{
		HouseholdID: home.HouseholdID,
		Name:        home.Name,
		Members:     make([]memberJSON, 0, len(home.Members)),
		Settings:    make([]homeSettingJSON, 0, len(home.Settings)),
	}
	for _, m := range home.Members {
		resp.Members = append(resp.Members, memberJSON{
			UserID:      m.UserID,
			DisplayName: m.DisplayName,
		})
	}
	for _, hs := range home.Settings {
		resp.Settings = append(resp.Settings, homeSettingJSON{
			Key:       hs.Key,
			Value:     hs.Value,
			UpdatedBy: hs.UpdatedBy,
			UpdatedAt: hs.UpdatedAt,
		})
	}
	writeJSON(w, http.StatusOK, resp)
}

type homeApplyRequest struct {
	Key   string `json:"key"`
	Value string `json:"value"`
}

func (s *Server) handleHomeApply(w http.ResponseWriter, r *http.Request) {
	user := getUser(r)
	var req homeApplyRequest
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeError(w, http.StatusBadRequest, "invalid JSON body")
		return
	}
	if req.Key == "" {
		writeError(w, http.StatusBadRequest, "key is required")
		return
	}
	if !json.Valid([]byte(req.Value)) {
		writeError(w, http.StatusBadRequest, "value must be valid JSON")
		return
	}

	if err := s.store.ApplyHomeSetting(user.HouseholdID, req.Key, req.Value, user.ID); err != nil {
		log.Printf("apply home setting: %v", err)
		writeError(w, http.StatusInternalServerError, "internal error")
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

// --- Admin endpoints ---

type adminInviteResponse struct {
	InviteCode string `json:"invite_code"`
}

func (s *Server) handleAdminInvite(w http.ResponseWriter, r *http.Request) {
	code := generateToken()[:16] // 16 hex chars = 8 bytes, human-transcribable
	if err := s.store.MintInvite(code); err != nil {
		log.Printf("mint invite: %v", err)
		writeError(w, http.StatusInternalServerError, "internal error")
		return
	}
	writeJSON(w, http.StatusOK, adminInviteResponse{InviteCode: code})
}

// --- Helpers ---

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	if err := json.NewEncoder(w).Encode(v); err != nil {
		log.Printf("encode response: %v", err)
	}
}

func writeError(w http.ResponseWriter, status int, msg string) {
	writeJSON(w, status, map[string]string{"error": msg})
}
