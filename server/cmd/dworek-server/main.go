// Command dworek-server is the tiny "Duo" sync server for the Dworek app:
// exactly 2 accounts, one household, poll sync. stdlib only at scaffold;
// the SQLite store lands with modernc.org/sqlite.
package main

import (
	"log"
	"net/http"
	"os"
)

func main() {
	port := os.Getenv("PORT")
	if port == "" {
		port = "8080"
	}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /healthz", func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusNoContent)
	})
	// TODO(api): POST /api/v1/auth/token
	// TODO(api): GET|POST /api/v1/sync/{entity}?since=
	// TODO(api): GET /api/v1/duo
	// TODO(api): POST /api/v1/ai/setup, POST /api/v1/ai/shuffle
	log.Printf("dworek-server listening on :%s", port)
	log.Fatal(http.ListenAndServe(":"+port, mux))
}
