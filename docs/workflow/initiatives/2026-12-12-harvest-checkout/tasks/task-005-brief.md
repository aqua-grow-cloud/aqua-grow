# Task Brief — STORY-005: Edit rules (immutable fields, isFinal toggle, shared reversal helper)

- **Story/requirement:** STORY-005, traces to FRS-008, FRS-010, UC-002.
- **Scope:** `HarvestService.updateHarvestLog` rejects pond/fish-type
  changes; `isFinal` false→true runs the same closure as create;
  true→false reverses it, blocked entirely (nothing changed) if the pond
  has since moved to a different batch. Introduces
  `checkPondConsistentWithBatch` (pure check, throws) and
  `reverseFinalHarvestClosure` (pure mutation) as the shared helpers
  STORY-006 (delete) will reuse.
- **Existing code read:** `updateHarvestLog` had **no existing test
  coverage at all** — confirmed by search before writing anything, so
  this task establishes baseline coverage, not just the new behavior.
- **Tests to write first:** happy-path update; pond/fish-type-change
  rejection; false→true runs closure; true→false reverses when
  consistent; true→false blocked when pond reassigned (nothing changed —
  assert the log's fields are untouched and no save/repository mutation
  happened beyond the check).
- **Definition of done:** all new tests pass; full `api` suite green.
