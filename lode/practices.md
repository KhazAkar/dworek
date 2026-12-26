# Dworek - practices

## Tooling

- lodectl (gitlab.com/r3xxar/lodectl): lode scaffolding, check suite, backlog. Install: `go install gitlab.com/r3xxar/lodectl@latest`.
- Go 1.24+ for the server. stdlib first; a new dependency needs a recorded reason in the commit body.
- Kotlin + Room for the app (scaffold pending).
- Docker + docker compose for ops (server + Tandoor + Postgres).
- Optional: modernc.org/sqlite when the server store lands (recorded reason required).

## First setup

1. Copy `ops/.env.example` to `ops/.env` and set `TANDOOR_API_TOKEN` and `POSTGRES_PASSWORD`.
2. Run `docker compose -f ops/docker-compose.yml up --build`.
3. Server on :8080, Tandoor on :8090. Create the Tandoor admin account and API token on first boot.
4. Android scaffold: not yet buildable (PLAN-2026-12-14-001 phase 3).

## Running

- Dev: `docker compose -f ops/docker-compose.yml up --build`.
- Server: `go run ./cmd/dworek-server` from `server/` (PORT env, default 8080).
- gofmt and go vet must be clean before any commit.

## Commit messages

- Title: `type(scope): summary` - types: `feat`, `fix`, `docs`, `chore`, `refactor`, `test`.
- Body explains WHY the change was needed, not just what changed. Name the bug, the ADR requirement, or the user decision that motivates the change. A body that only lists files or features is insufficient.
- Every AI-assisted commit ends with two trailers:
  - `Assisted-By: <agent name> <email>`
  - `Model: <model id>` (lowercase-hyphenated, from the harness config, never guessed)
- Each fix from a review round gets its own commit. Push once per round after all fixes are verified locally.

## Testing

- Tests follow lodestack-test-standards: executable specs derived from the ADR Verification block, one test file per specification, one test per rule, adversarial categories, measured coverage recorded with no percentage target.
- When designing or reviewing tests, load the mapped ISTQB/A4Q technique skills alongside (crosswalk in lodestack-test-standards Reference.md): boundary-value-analysis for numeric ranges and portion conversions, state-transition-testing for sync ordering and cursors, decision-table-testing for validation rules, performance-testing for timeouts and poll-sync load, test-analysis + bdd-scenarios to sharpen the spec into Given/When/Then. Record loaded and considered-rejected skills in the ADR.
- LLM-generated testware passes ai-testware-review before it lands in an ADR or a test file.
- Go server: table-driven tests, gofmt + go vet clean, coverage via `go test -cover` recorded in the commit body.
- No test suite exists yet. First tests land with PLAN-2026-12-14-001 phase 2 (sync protocol).

## Nutrition math

- All foods normalized to per-100g at ingest (OFF, FDC, staples, custom).
- Portions in g/ml; PL units via density table: dag = 10 g, szklanka = 250 ml, lyzka = 15 ml, lyzeczka = 5 ml, sztuka = piece-weight table.
- Diary entries store an immutable nutrition snapshot at log time.
- Missing micronutrient = "no data", never 0.

## Sync

- Per-entity updated_at; client pushes changes and pulls ?since=cursor; poll every 15 min in foreground.
- Diary/workouts append-only per user (merge by id). Household prefs change only via an explicit "apply to household" action.

## Server (Go)

- stdlib net/http first; SQLite via modernc.org/sqlite when the store lands; a new dependency needs a recorded reason in the commit body.
- gofmt and go vet clean; table-driven tests for anything with branches.

## App (Kotlin)

- Room local-first; Health Connect reads only (steps, calories, sessions); per-set workout data stays local.
- Barcode scan for OFF lookup; text search fallback.

## Review checklist

- Does the feature serve "today's log" or "this week's plan"? If not, it is out (mini contract).
- No new permission without a recorded reason; no new network call without a descriptive User-Agent.
