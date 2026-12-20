# Dworek — practices

## Nutrition math
- All foods normalized to per-100g at ingest (OFF, FDC, staples, custom).
- Portions in g/ml; PL units via density table: dag = 10 g, szklanka = 250 ml, łyżka = 15 ml, łyżeczka = 5 ml, sztuka = piece-weight table.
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

## Testing
- Tests follow lodestack-test-standards: executable specs derived from the ADR Verification block, one test file per specification, one test per rule, adversarial categories, measured coverage recorded with no percentage target.
- When designing or reviewing tests, load the mapped ISTQB/A4Q technique skills alongside (crosswalk in lodestack-test-standards Reference.md): boundary-value-analysis for numeric ranges and portion conversions, state-transition-testing for sync ordering and cursors, decision-table-testing for validation rules, performance-testing for timeouts and poll-sync load, test-analysis + bdd-scenarios to sharpen the spec into Given/When/Then. Record loaded and considered-rejected skills in the ADR.
- LLM-generated testware passes ai-testware-review before it lands in an ADR or a test file.
- Go server: table-driven tests, gofmt + go vet clean, coverage via `go test -cover` recorded in the commit body.

## Review checklist
- Does the feature serve "today's log" or "this week's plan"? If not, it is out (mini contract).
- No new permission without a recorded reason; no new network call without a descriptive User-Agent.
