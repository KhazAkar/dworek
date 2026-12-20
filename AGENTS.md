# AGENTS.md — agent contract for Dworek

Binds every AI coding agent (Vibe, Devin, Claude Code, Copilot, ...) working in this repository.

Read first:
- lode/summary.md — what this project is
- lode/practices.md — coding rules and invariants
- lode/lode-map.md — index of all lode files
- lode/decisions/001-dworek-spec.md — the spec (ADR-2026-12-14-001)
- lode/plans/2026-12-dworek-v1.md — active plan with acceptance lines

## Hard rules

- Follow the surgical edit contract (canonical: gitlab.com/r3xxar/skills, code-edit): INTENT, LOCATE, IMPACT, EDIT, PROPAGATE, artifacts in the commit body.
- Tests follow lodestack-test-standards; when working on tests, load the ISTQB/A4Q technique skills mapped in its Reference.md alongside (details in lode/practices.md).
- ADR before the code it justifies; update lode at acceptance, not per step.
- Server in Go, stdlib first; a new dependency needs a recorded reason. App in Kotlin/Room.
- Never log tokens or credentials; the server holds no third-party tokens.
- No proactive-coaching features, no gamification. That is a product rule, not a style preference.
- Commits end with an "Assisted-By: [agent name] <email>" trailer.
