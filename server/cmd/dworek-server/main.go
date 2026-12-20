// Command dworek-server is the tiny sync server for the Dworek app:
// N accounts per household (v1: 2), poll sync. SQLite store via
// modernc.org/sqlite. API contract: ADR-2026-12-20-001.
package main

import (
	"log"
	"net"
	"net/http"
	"os"
	"strings"

	"gitlab.com/r3xxar/dworek/server/internal/api"
	"gitlab.com/r3xxar/dworek/server/internal/store"
)

func main() {
	port := os.Getenv("PORT")
	if port == "" {
		port = "8080"
	}
	adminPort := os.Getenv("ADMIN_PORT")
	if adminPort == "" {
		adminPort = "8081"
	}
	dbPath := os.Getenv("DB_PATH")
	if dbPath == "" {
		dbPath = "/data/dworek.db"
	}

	st, err := store.New(dbPath)
	if err != nil {
		log.Fatalf("store: %v", err)
	}
	defer st.Close()

	// Seed initial invite codes from env (comma-separated).
	if codes := os.Getenv("INVITE_CODES"); codes != "" {
		for _, code := range splitNonEmpty(codes, ",") {
			if err := st.MintInvite(code); err != nil {
				log.Printf("seed invite code: %v", err)
			}
		}
	}

	srv := api.New(st)

	// Admin listener: bound to localhost only. The bind IS the
	// security boundary (ADR-2026-12-20-001).
	adminListener, err := net.Listen("tcp", "127.0.0.1:"+adminPort)
	if err != nil {
		log.Fatalf("admin listener: %v", err)
	}
	go func() {
		log.Printf("dworek-server admin on 127.0.0.1:%s", adminPort)
		if err := http.Serve(adminListener, srv.AdminHandler()); err != nil {
			log.Fatalf("admin serve: %v", err)
		}
	}()

	log.Printf("dworek-server listening on :%s", port)
	log.Fatal(http.ListenAndServe(":"+port, srv.Handler()))
}

// splitNonEmpty splits s by sep and drops empty entries.
func splitNonEmpty(s, sep string) []string {
	var out []string
	for _, part := range strings.Split(s, sep) {
		part = strings.TrimSpace(part)
		if part != "" {
			out = append(out, part)
		}
	}
	return out
}
