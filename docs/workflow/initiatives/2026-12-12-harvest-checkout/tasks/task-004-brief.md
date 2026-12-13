# Task Brief — STORY-004: Over-harvest guard on create

- **Story/requirement:** STORY-004, traces to FRS-005, NFR-004.
- **Scope:** `HarvestService.recordHarvest` gains an atomic over-harvest
  guard (reusing `FishStockBalanceRepository.deductBalance` from
  STORY-001/002) before the `HarvestLog` is saved; audit log lines for
  both the success and rejected paths (NFR-005).
- **Existing code touched:** `HarvestService` (+`FishStockBalanceRepository`
  collaborator, guard logic, `actingUser()` helper).
- **Tests to write first:** rejection case (exact error message, nothing
  saved), plus a real concurrency test at the repository level (two
  threads, combined request exceeds balance, exactly one succeeds).
- **Definition of done:** new tests pass (including 3x stability check on
  the concurrency test); existing `HarvestServiceTest` suite passes
  unmodified in its assertions (only new mock/test additions).
