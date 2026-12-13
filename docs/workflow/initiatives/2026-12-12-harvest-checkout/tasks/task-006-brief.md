# Task Brief — STORY-006: Delete rules (reuses shared reversal helper)

- **Story/requirement:** STORY-006, traces to FRS-009, FRS-010, UC-003.
- **Scope:** `deleteHarvestLog` deletes the `HarvestLog`, deletes its
  matching `FishStockEvent`, restores the balance it deducted, and
  reverses batch closure if applicable — blocked entirely (nothing
  deleted) if the pond has moved to a different batch, reusing
  STORY-005's `checkPondConsistentWithBatch` / `reverseFinalHarvestClosure`.
- **Existing code read:** `deleteHarvestLog` had **no existing test
  coverage** either — confirmed by search, same as STORY-005.
- **Scope addition flagged (not silent):** restoring `fish_stock_balances`
  on delete wasn't explicitly named in FRS-009 (which named the stock
  event specifically), but is required by the architecture itself —
  `07-data-model.md` defines the balance table as a derived cache of the
  event ledger; deleting an event without restoring the balance it
  represented would leave the cache permanently wrong. Treating this as
  implied by already-approved design, not a new requirement needing a
  fresh gate.
- **New repository method:** `FishStockEventRepository.findByTypeAndReferenceId`
  (the existing `existsByTypeAndReferenceId` only checks existence).
- **Tests to write first:** delete non-final; delete final+consistent
  (event deleted, balance restored, seed/pond reversed); delete
  final+conflicted (blocked — nothing deleted, no event/balance/seed/pond
  touched).
- **Definition of done:** new tests pass; full `api` suite green.
