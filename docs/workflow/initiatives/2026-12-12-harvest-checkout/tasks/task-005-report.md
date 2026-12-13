# Task Report — STORY-005: Edit rules (immutable fields, isFinal toggle, shared reversal helper)

- **Task brief:** `tasks/task-005-brief.md`

## RED
All 6 new test methods failed to compile against the unmodified
`HarvestService` (no immutability check, no `isFinal`-transition logic,
no `checkPondConsistentWithBatch`/`reverseFinalHarvestClosure` helpers)
before implementation.

## GREEN
`./gradlew :api:test --tests "com.aquagrow.api.service.HarvestServiceTest"`
→ `BUILD SUCCESSFUL`. Test report: `tests="20" failures="0" errors="0"`
(14 original + 6 new), all passing on the first implementation pass.

## REFACTOR
None needed — `reverseFinalHarvestClosure` deliberately mirrors
`markSeedsAsHarvested`'s existing (pond-unscoped) matching behavior
exactly, rather than "improving" it with pond-scoping that the original
forward closure doesn't have — see note below.

## Full validation
`./gradlew :api:test` (whole `api` module) → `BUILD SUCCESSFUL`, no
regressions anywhere else.

## Design note made explicit (not a silent assumption)
`markSeedsAsHarvested` (existing, pre-dates this initiative) marks every
seed in the batch matching the harvested fish type as "Harvested" —
**not** scoped to the harvest log's specific pond, since a batch can span
multiple ponds. `reverseFinalHarvestClosure` mirrors this exactly (matches
by fish type only, not pond) so reversal is the true inverse of what
closure actually did, rather than a "more correct" version that would
silently diverge from the forward behavior. The pond-assignment
restoration step is still correctly scoped to the one pond this specific
harvest log belongs to.

## Scope check
No change outside STORY-005: `updateHarvestLog`'s new rules and the two
new shared helper methods (unused by anything but `updateHarvestLog` so
far — STORY-006 reuses `checkPondConsistentWithBatch` next).

## Outcome
**Done.** Established baseline test coverage for `updateHarvestLog` (none
existed before) plus all new edit-rule behavior; full `api` suite green.
