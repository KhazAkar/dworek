# AGENTS.md - agent contract for Dworek

Binds every AI coding agent (Vibe, Devin, Claude Code, Copilot, ...) working in this repository.

## Contracts

The LodeStack skills are mandatory for work on this project:

- **lodestack-memory** - project memory (`lode/`), ADRs, plans
- **lodestack-edit** - the code-editing cycle (REASON, LOCATE, ANALYZE, EDIT, VERIFY)
- **lodestack-code-standards**, **lodestack-test-standards** - quality rules for code and tests

If a required skill is not available, inform the developer and offer installation before proceeding.

Project memory entry point: `lode/lode-map.md`.

Read first:
- lode/summary.md - what this project is
- lode/practices.md - coding rules and invariants
- lode/lode-map.md - index of all lode files
- lode/adr/ADR-2026-12-20-001.md - sync protocol (accepted)
- lode/plan/PLAN-2026-12-14-001.md - active plan with phases

## Tools

- **lodectl** - LodeStack tool. Scaffolds `lode/`, runs the check suite, reports backlog. Install: `go install gitlab.com/r3xxar/lodectl@latest`. Run `lodectl check` before gated work ends; deal with every finding in the same cycle: fixed, refuted on record, or a named tool-limit follow-up. Never silenced.

## Rules

### Code and commits

- Follow the surgical edit contract (lodestack-edit): REASON, LOCATE, ANALYZE, EDIT, VERIFY, artifacts in the commit body.
- Tests follow lodestack-test-standards; when working on tests, load the ISTQB/A4Q technique skills mapped in its Reference.md alongside (details in lode/practices.md).
- ADR before the code it justifies; update lode at acceptance, not per step.
- Server in Go, stdlib first; a new dependency needs a recorded reason. App in Kotlin/Room.
- Never log tokens or credentials; the server holds no third-party tokens.
- No proactive-coaching features, no gamification. Product rule, not a style preference.
- Model files (ADRs, PLANs, `lode/architecture/*.md`) carry a valid mermaid diagram. VERIFY/LODE rejects a model file without one.
- Generated files are ASCII only: no em-dashes, en-dashes, or other non-ASCII punctuation; use plain hyphens.
- Commit titles: `type(scope): summary` with types `feat`, `fix`, `docs`, `chore`, `refactor`, `test`; body carries the why.
- Commits end with `Assisted-By: [agent name] <email>` followed by `Model: <model id>` (lowercase-hyphenated, from the harness config, never guessed).
- Git read-only commands are free. Side effects (commits, pushes, PRs, issues) need the developer's explicit approval per action.
- Changes land through a merge request by default; push to the default branch only on the developer's explicit override.
- Branch names: `<agent>/<id>-<slug>` (e.g. `vibe/42-sync-protocol`).

### Project specific

- A feature must serve "today's log" or "this week's plan", else it is out (mini contract, D10).
- Missing micronutrient = "no data", never 0.
- All foods normalized to per-100g at ingest.
- Diary entries: full CRUD (create, edit as new version, delete as tombstone). Each version carries an immutable nutrition snapshot.
- Household (formerly "Duo"): N users per household, v1 deployment is 2. Shared: meal plan, shopping list, partner today-view. Individual: targets, diary, workouts.
- No new permission without a recorded reason; no new network call without a descriptive User-Agent.

## Gates

- The developer IS the gate. Gate the presence of judgment artifacts (picks, drop reasons, verdicts), never their content.
- Judge every option, including the recommended one. Rubber-stamp alarm.
- Delegation: the developer may pre-approve a bounded scope. That is one gate decision, not a shortcut. Record it, work the scope, stop at the bound.
- The agent explains until the developer understands. "Make it work" alone is not done.
