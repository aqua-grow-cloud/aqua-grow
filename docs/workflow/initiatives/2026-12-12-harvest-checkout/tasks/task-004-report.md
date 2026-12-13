# Task Report — STORY-004: Over-harvest guard on create

- **Task brief:** `tasks/task-004-brief.md`

## RED
`recordHarvest_shouldRejectOverHarvest` (new): compile-failed, then
assertion-failed against the unmodified `HarvestService` (no guard, so
nothing rejected). `deductBalance_underConcurrentOverLimitRequests_onlyOneSucceeds`
(new, repository-level): failed with `expected 1, but was 0` on first
real run (see "regression/bug found" below — not a trivial compile RED,
a genuine infra-caused false negative, investigated before proceeding).

## GREEN
- `./gradlew :api:test --tests "com.aquagrow.api.service.HarvestServiceTest"` → `BUILD SUCCESSFUL`, 15 tests.
- `./gradlew :api:test --tests "com.aquagrow.api.repository.FishStockBalanceRepositoryTest"` → `BUILD SUCCESSFUL`, 6 tests.
- Concurrency test re-run 3x via `--rerun-tasks` to check for flakiness: 3/3 `BUILD SUCCESSFUL`.

## REFACTOR
None needed beyond the fixes below.

## Full validation
`./gradlew :api:test` (whole `api` module) → `BUILD SUCCESSFUL`, no
regressions.

## Two real problems found and fixed during this task (not scope creep)

1. **Existing-test regression caused by the new guard.** Two pre-existing
   `HarvestServiceTest` methods (`...isFinalIsFalse`, `...handleMultiplepondsInFinalHarvest`)
   build a `HarvestLog` with no `pondId`. The default lenient stub for
   `deductBalance` initially used `anyString()` for the pond-id argument,
   which (correctly, per Mockito semantics) does **not** match a `null`
   argument — so the stub silently didn't apply, the mock returned its
   default `0`, and the new guard rejected a harvest it had no business
   rejecting. Fixed by using `any()` (which matches `null`) instead of
   `anyString()` for the lenient default stub.
2. **Concurrency test initially failed for an infrastructure reason, not
   a product bug.** `@DataJpaTest` wraps the whole test (including
   `@BeforeEach`) in one transaction that's rolled back at the end;
   worker threads use separate connections and, under normal read-
   committed isolation, can't see that uncommitted seed row — so both
   threads saw "nothing to deduct from" and both returned 0. Diagnosed
   by reading the actual failure (`expected 1, but was 0`, i.e. **both**
   failed, not one erroneously succeeding) before concluding it was a
   test-infra gap, not a product concurrency bug. Fixed by running that
   one test with `@Transactional(propagation = NOT_SUPPORTED)` (its own
   seed data, committed for real) and explicit cleanup (`deleteAll()` in
   a `finally`) so it doesn't leak state into other tests sharing the
   same `@DataJpaTest` context.

## Documentation updated
None required — `08-api-design.md`'s documented error message format
(`"Requested count (<n>) exceeds available stock (<available>) for this
fish type in this pond."`) is implemented verbatim; no contract change.

## Scope check
No change outside STORY-004: the guard, audit logging, and their tests.
`FishStockBalanceRepository`/`FishStockBalanceService` (from STORY-001/002)
are reused unchanged.

## Outcome
**Done.** Guard implemented and verified functionally and under genuine
concurrency (not just mocked); one real test-matcher bug and one test-
infra gap found and fixed along the way; full `api` suite green.
