# Task Brief — STORY-003: Available-stock read endpoint

- **Story/requirement:** STORY-003, traces to FRS-001, FRS-002.
- **Scope:** `GET /api/ponds/{pondId}/available-fish-stock` returning
  `[{fishTypeId, fishTypeName, availableCount}]`, sourced from
  `fish_stock_balances` (O(1) per fish type), joined to fish type names.
  Zero-balance fish types are included, not omitted (Phase 09's
  documented UX call).
- **Existing code touched:** `PondController` (new endpoint, new
  `FishStockBalanceService` collaborator), `FishStockBalanceRepository`
  (+finder by pond), `FishStockBalanceService` (+`getAvailableStock`,
  +`FishTypeRepository` collaborator).
- **Tests to write first:** service-level (name resolution + zero-balance
  inclusion), controller-level (`@WebMvcTest`, response shape).
- **Definition of done:** new tests pass; existing `PondControllerTest`
  suite unaffected.
