# Task Report — STORY-006: Delete rules (reuses shared reversal helper)

- **Task brief:** `tasks/task-006-brief.md`

## RED
All 3 new test methods failed to compile against the unmodified
`deleteHarvestLog` (no event deletion, no balance restoration, no
reversal/block logic) before implementation.

## GREEN
`./gradlew :api:test --tests "com.aquagrow.api.service.HarvestServiceTest"`
→ `BUILD SUCCESSFUL`. Test report: `tests="23" failures="0" errors="0"`
(20 prior + 3 new), passing on the first implementation pass.

## REFACTOR
None needed — `checkPondConsistentWithBatch` and
`reverseFinalHarvestClosure` from STORY-005 were reused unchanged, exactly
as planned; no duplication introduced.

## Full validation
`./gradlew :api:test` (whole `api` module) → `BUILD SUCCESSFUL`, no
regressions.

## Scope note (flagged during the brief, not decided silently)
Restoring `fish_stock_balances` on delete isn't literally named in
FRS-009, which named the stock event specifically. It's included here
because `07-data-model.md` defines the balance table as a derived cache
of the event ledger — deleting the event without restoring the balance
it represented would leave that cache permanently wrong, which is a
correctness requirement the already-approved architecture implies, not a
new requirement needing a fresh gate. Documented in the task brief before
writing any code, not discovered after the fact.

## Scope check
No change outside STORY-006: `deleteHarvestLog`'s new behavior, one new
repository method (`findByTypeAndReferenceId`), and tests. No changes to
`checkPondConsistentWithBatch` / `reverseFinalHarvestClosure` themselves.

## Outcome
**Done.** Established baseline test coverage for `deleteHarvestLog` (none
existed before) plus all new delete behavior; full `api` suite green.
This completes Milestone M2 (backend harvest behavior) — STORY-007
(authorization) and STORY-008/009 (frontend) remain.
