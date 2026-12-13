# Task Brief — STORY-009: Frontend edit/delete UI

- **Story/requirement:** STORY-009, traces to FRS-008, FRS-009, FRS-010,
  UC-002, UC-003.
- **Existing code read:** `HarvestPage.vue`'s history table had **no
  edit or delete UI at all** before this task — confirmed by reading the
  file, not assumed; this task establishes both, not just the new rules.
- **Scope:** `useHarvestLogs` gains `updateHarvestLog`/`deleteHarvestLog`
  (wrapping the existing `harvestLogService.update`/`.delete`
  `customInstance` calls via `useApiAction`, so blocked-conflict and
  other business errors surface through the same notification path
  already used everywhere else). New `HarvestEditDialog.vue`: pond/fish
  type shown read-only; un-finalizing (true→false) requires the same
  explicit second-confirmation pattern STORY-008 used for finalizing.
  Delete uses this codebase's existing `confirm(...)` convention
  (matches `PondsPage.vue`, `SuppliersPage.vue`, etc.), not a new dialog
  pattern.
- **Tests to write first:** composable update/delete call forwarding;
  dialog read-only pond/fish-type display; save allowed when `isFinal`
  unchanged; save blocked until second checkbox when un-finalizing.
- **Definition of done:** new tests pass; full frontend suite shows no
  new failures beyond the 2 pre-existing, environment-caused ones already
  disclosed in STORY-008.
