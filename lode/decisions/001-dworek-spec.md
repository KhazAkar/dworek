# ADR-2026-12-14-001 — Dworek mini spec

Status: accepted draft, 2026-12-14. Decider: Damian Zaręba. Repo: gitlab.com/r3xxar/dworek (public), name Dworek.

## Context

Two-person household, both Android, wants meal planning, gym logging and kcal/macro/micro tracking with OpenFoodFacts and Tandoor as data sources. Current tool (Respo) failed on two axes: the dietician persona (nagging) and meal-selection overwhelm. Product rules: no proactive coaching, ever; meal decisions must be one tap.

## Decisions

- D1. App: native Android, Kotlin, Room local-first; Health Connect reads (steps, calories, sessions). Per-set workout data stays in Room (HC has no stable per-set API yet); a session summary goes to HC.
- D2. Sync server: Go on the VPS (stdlib net/http first, SQLite via modernc.org/sqlite when the store lands). Exactly 2 accounts, one "Duo" household, poll via WorkManager. No push relay.
- D3. Tandoor Recipes, fresh self-hosted instance via ops/docker-compose.yml, is the source of truth for recipes, meal plan, shopping list (OpenAPI + token). The app one-tap logs "today's meals" from it.
- D4. OpenFoodFacts API v3 (keyless) for packaged foods: barcode + search, fields= slimming, descriptive User-Agent.
- D5. Local staples from dietAIran datasets; generic-food micros from USDA FoodData Central (free key).
- D6. Nutrition depth: kcal + P/C/F + fiber + ~10 micros (Na, K, Fe, Ca, Mg, Zn, D, B12, folate). Missing = "no data". Foods normalized per-100g; PL units (dag, szklanka, łyżka, łyżeczka, sztuka) via density table.
- D7. Diary entries store an immutable nutrition snapshot at log time.
- D8. AI assistant: opt-in, setup-scoped (targets via Mifflin-St Jeor + activity factor, weekly plan pushed to Tandoor, Shuffle). Never proactive, never judges intake. v1 via VPS multi-AI router (Bielik default).
- D9. Duo sharing: plan + shopping shared; partner "today" view ON by default, per-person hide; targets/diary/workouts individual.
- D10. Mini contract: a feature must serve "today's log" or "this week's plan", else out. Non-goals: no gamification/Korony/decay, no dietitian dashboard, no photo/OCR in v1, no iOS, no push, no multi-household, no ads/subscriptions, no Withings in v1.
- D11. Shuffle tolerance locked: ±10% kcal, ±5 g protein per day, per-person configurable.
- D12. Exercise library: v1 bundled curated list; wger/ExerciseDB import later.

## Shuffle (decision-fatigue guard)

"Shuffle day/week" picks Tandoor recipes (filtered by allergens/tags/preferences) so each day lands within tolerance; seeded RNG, greedy per-slot fill, progressive tolerance relaxation, hard kcal cap. Result written to the Tandoor plan via API, visible on both phones after sync. AI variant: "plan my week for goal X", validated server-side against targets before writing.

## Data model (Room, mirrored to server)

profiles, targets, food_cache (per-100g), diary_entries (snapshot), workout_sessions, workout_sets, exercise_library, household, sync_state. Server: users(2), household, targets, diary, workouts, settings. Tandoor stays source of truth for plan/recipes/shopping.

## Sync protocol

Poll every 15 min foreground + on open. Per-entity updated_at, push changes / pull ?since=. Append-only per-user entities merge by id. Server holds no third-party tokens, minimal personal data.

## v1 screens

Today (one-tap planned meals, barcode/text quick-add, remaining-macros ring), Plan (week + Shuffle), Workout, Duo, Setup.

## PoC definition of done

Compose up on the VPS; two Android installs, one Duo; log a planned meal, barcode-add, log a workout with sets, Shuffle day within tolerance, both phones show the same plan after sync.
