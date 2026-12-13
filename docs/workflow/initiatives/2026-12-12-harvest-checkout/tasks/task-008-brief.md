# Task Brief — STORY-008: Frontend checkout wizard

- **Story/requirement:** STORY-008, traces to FRS-001..006, UC-001.
- **Scope:** a guided harvest checkout (pond → fish type with live counts
  → entry form → preview → explicit final-harvest confirmation),
  reusing STORY-003's new availability endpoint and the existing
  `recordHarvest` mutation.
- **Existing code read:** `features/harvesting/` already exists with a
  working single-step harvest form (`HarvestPage.vue`) and its own
  `api`/`composables`. Decision made here (not in the original Phase 06
  design, which assumed a brand-new top-level `features/harvest-checkout/`
  folder): build the new guided flow **inside** the existing
  `harvesting` feature instead, reusing its existing
  `harvestLogService`/`useHarvestLogs` rather than duplicating
  plumbing. This is a placement/consistency call, not an architecture
  change — no new component boundary, API, or data model.
- **Also found:** `useAquaStore` already has a local `isOperator`
  role concept (alongside `isManager`/`isAdmin`), currently backed by a
  hardcoded mock user rather than real Keycloak role claims. Used
  `store.isOperator` to gate the new button's visibility — this is a
  UX-only gate; the real security boundary is STORY-007's backend rule,
  per this workflow's own principle that frontend role checks are never
  the security boundary.
- **New files:** `api/fishStockService.ts` (wraps the new endpoint via
  `customInstance`, the same pattern `harvestLogService` already uses for
  update/delete — no Orval hook exists for it until `npm run api:generate`
  is re-run against the updated backend), `composables/useHarvestCheckout.ts`
  (+ exported pure `calculateHarvestPreview`), `components/HarvestCheckoutDialog.vue`.
- **Tests to write first:** `calculateHarvestPreview` (pure function, both
  cultivation types); `useHarvestCheckout` (availability including zero
  balance, available-count lookup); component-level over-stock guard and
  the final-harvest double-confirmation requirement.
- **Known environment limitation:** this repo's `frontend/src/api/generated/`
  is gitignored and wasn't regenerated in this session (would require a
  running backend + `scripts/export-openapi.sh` + `npm run api:generate`).
  Two **pre-existing** test suites (`FeedLogPivotTable.test.ts`,
  `useSalaryPayments.test.ts`) already fail for this reason, unrelated to
  this story. Full `vue-tsc` type-checking (part of `npm run build`) is
  not achievable in this environment for the same reason.
