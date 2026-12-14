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

## Review checklist
- Does the feature serve "today's log" or "this week's plan"? If not, it is out (mini contract).
- No new permission without a recorded reason; no new network call without a descriptive User-Agent.
