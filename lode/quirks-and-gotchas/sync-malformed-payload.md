# Sync: one malformed payload blocks all sync

Found 2026-12-26 during Devin review round 6 on MR !2 (finding
BUG_0002). Recorded as a known limitation by developer decision.

## Behavior

`SyncWorker.applyPulledEntities` counts pulled payloads that fail to
decode and throws `SyncParseException` when the count is above zero.
The throw happens before the cursor update in `syncEntityType`, so the
pull cursor does not advance past the bad record. `doWork` catches the
exception and returns `Result.retry()`. After 3 attempts the run
returns failure. The periodic work runs again 15 minutes later and
fails on the same record.

Diary syncs first in `doWork`, so one bad diary payload also blocks
targets, workouts, settings and home state for that run.

## Decision

Accepted as fail-loud behavior for pre-release (developer decision
2026-12-26). A bad record blocks sync visibly instead of being skipped
silently. The skip-and-advance alternative trades silent data loss for
availability; it needs an ADR before it replaces this behavior.

## Refuted claim

The review finding claimed the cursor advances past the bad record and
the record is lost. The code holds the cursor (see above). The record
is retried, not skipped. The finding's rejection mechanism was correct:
a payload with missing required fields fails to decode.
