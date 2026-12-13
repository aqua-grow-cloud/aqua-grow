# Task Brief — STORY-002: Wire balance updates into existing stock-event write paths

- **Story/requirement:** STORY-002, traces to ADR-002's consequence
  (`05-architecture.md`), NFR-010.
- **Scope:** every *existing* code path that creates a `FishStockEvent`
  and actually changes quantity must also update `fish_stock_balances`,
  via one shared method.
- **Existing code read/touched:**
  - `BatchService.logMortality` (MORTALITY, negative delta)
  - `BatchService.createStockEvent` (private helper; all 3 call sites
    pass `FishStockEventType.SEED`, positive delta)
  - `BatchService.createTransferEvents` (TRANSFER_OUT negative +
    TRANSFER_IN positive, same seed moved between ponds)
  - `SampleService.createStockEventForSample` /
    `createStockEventForCsvImport` — **read, not touched**: both always
    pass `quantityDelta = 0` ("Sampling doesn't change quantity"), so
    there is nothing for a balance update to do here. Confirmed by
    reading the code, not assumed — excluding this from scope.
  - `HarvestService.createHarvestStockEvent` — **read, not touched in
    this story**: STORY-004 replaces this method's logic with the atomic
    over-harvest guard directly, so wiring a plain balance update here
    now would be redundant/conflicting work across two stories. Deferred
    to STORY-004 by design.
  - `DataMigrationController.populateLedger` (`/api/admin/migration/**`,
    `Admin`-only) — **excluded by scope decision, not silently skipped**:
    this is a one-time historical-ledger backfill tool, not a live
    operational path; `fish_stock_balances` is already backfilled once by
    the Liquibase changeset in STORY-001. Flagging this decision
    explicitly rather than deciding silently.
- **Implementation plan:**
  1. Add `FishStockBalanceRepository.incrementBalance` (`@Modifying`,
     adds a signed delta, returns rows affected).
  2. Add `FishStockBalanceService.adjustBalance(tenantId, pondId,
     fishTypeId, delta)`: try the atomic increment; if 0 rows affected
     (no existing row), create one with `balance = delta`.
  3. Inject `FishStockBalanceService` into `BatchService`; call
     `adjustBalance` in `logMortality`, `createStockEvent`, and both legs
     of `createTransferEvents`, in the same transaction as the existing
     `FishStockEvent` save.
- **Tests to write first:**
  1. `FishStockBalanceServiceTest`: increments existing row; creates a
     new row when none exists.
  2. New `BatchServiceTest` methods verifying `adjustBalance` is called
     with the correct sign/magnitude for mortality, seeding, and both
     transfer legs.
- **Risks/dependencies:** depends on STORY-001 (table/repository exist).
- **Definition of done:** new tests pass; full existing `BatchServiceTest`
  suite still passes unmodified elsewhere (only new test methods added,
  no existing assertions changed).
