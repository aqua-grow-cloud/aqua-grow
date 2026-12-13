# Task Report — STORY-002: Wire balance updates into existing stock-event write paths

- **Task brief:** `tasks/task-002-brief.md`

## RED
`FishStockBalanceServiceTest` (new): 3 tests written first, run before
`FishStockBalanceService` existed in its final form — failed to compile
until the service was added (compile-fail counts as RED here, consistent
with TDD on a brand-new class with no prior stub).

`BatchServiceTest` new methods (`createBatch_shouldAdjustFishStockBalanceForSeeding`,
`logMortality_shouldAdjustFishStockBalanceDown`, and the two new
`verify(fishStockBalanceService)...` lines added to
`moveFishSeed_shouldMoveFullQuantityToNewPond`): failed to compile
against the old `BatchService` (no `FishStockBalanceService` field),
then failed at runtime (`verify` never called) before wiring was added.

## GREEN
Command: `./gradlew :api:test --tests "com.aquagrow.api.service.FishStockBalanceServiceTest"`
→ `BUILD SUCCESSFUL`.
Command: `./gradlew :api:test --tests "com.aquagrow.api.service.BatchServiceTest"`
→ `BUILD SUCCESSFUL` (21 tests: 20 original/updated + 1 new mortality
test, all pass).

## A regression found and fixed (not scope creep — caused by this task's own change)
First full `BatchServiceTest` run after wiring failed one **existing,
unmodified** test:
`createBatch_shouldSetTenantIdOnAllFishSeeds` — `NullPointerException`.
Root cause: that test builds a `FishSeed` without a `quantity`, and my
new call unboxed `Integer quantityDelta` to `int` before passing it to
`adjustBalance`. Fixed by guarding `createStockEvent` with
`if (quantityDelta != null)` before calling `adjustBalance` — matches
the existing method's own tolerance of a null quantity (it still records
a `FishStockEvent` with a null delta; now it also simply skips the
balance adjustment rather than crashing).

## Full validation
Command: `./gradlew :api:test` (whole `api` module).
Result: `BUILD SUCCESSFUL`. No other regressions.

## Scope decisions made and recorded (not silent)
1. **`SampleService`'s two stock-event call sites are untouched** —
   confirmed by reading the code that `quantityDelta` is always `0`
   there ("Sampling doesn't change quantity"), so there's nothing for a
   balance adjustment to do.
2. **`HarvestService.createHarvestStockEvent` is untouched in this
   story** — deliberately deferred to STORY-004, which replaces this
   method's logic with the atomic over-harvest guard; wiring a plain
   balance update here now would be redone/conflicting work.
3. **`DataMigrationController.populateLedger` is untouched** — a
   one-time, `Admin`-only historical ledger backfill tool, not a live
   operational path; `fish_stock_balances` was already backfilled once
   by STORY-001's Liquibase changeset.

## Documentation updated
`tasks/task-002-brief.md` already records the above scope decisions in
detail; no other docs needed updating (no API/contract change in this
story).

## Outcome
**Done.** `FishStockBalanceService` created and tested in isolation;
wired into all three *quantity-changing* `BatchService` write paths
(mortality, seeding, both transfer legs); one pre-existing-test
regression found and fixed; full `api` suite green.
