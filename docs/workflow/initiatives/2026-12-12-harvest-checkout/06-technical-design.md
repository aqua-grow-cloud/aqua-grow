> **Correction, 2026-12-13.** The harvester restriction described here did not work, although its tests passed.
> The rest of actuator and several API paths were also open without sign-in. Fixed in
> [#26](https://github.com/aqua-grow-cloud/aqua-grow/pull/26): a harvester-only account now gets an allow-list
> (harvest logs; read ponds, batches, fish types). `SecurityConfig` is the source of truth.

# Technical Design — Harvest Checkout for Prod-Operator Role

Initiative: `2026-12-12-harvest-checkout` | Version: 1 | Date: 2026-12-12

## Authorization decision: Option (B) — confirmed

Restriction fires only when a request's authorities are exactly
`{ROLE_harvester}` and nothing else recognized; a user holding
`harvester` alongside existing access is unaffected. Confirmed by the
human owner — the rest of this document is written to this option, no
revision needed.

---

## Components touched

```
api/
  controller/HarvestLogController.java     (no new endpoints; add a new
                                             read endpoint for availability)
  controller/PondController.java (or new)  (+ GET available-fish-stock)
  service/HarvestService.java               (locking, block/reverse logic)
  repository/FishSeedRepository.java        (+ locked availability query)
  repository/FishStockEventRepository.java  (+ findByReferenceId)
  config/SecurityConfig.java                (+ harvester-only path guard)
frontend/
  features/harvest-checkout/                (new feature folder)
```

## Backend design

### New read endpoint: available stock for checkout (FRS-001, FRS-002)
`GET /api/ponds/{pondId}/available-fish-stock` → list of
`{ fishTypeId, fishTypeName, availableCount }`, where `availableCount`
is read directly from the new `fish_stock_balances` table (O(1) per
fish type, no aggregation over `FishStockEvent` history — see ADR-002
revision).

### `HarvestService.recordHarvest` — over-harvest guard (FRS-005, NFR-004, ADR-002 revised)
- Within the existing `@Transactional` method: run the conditional
  balance decrement (`UPDATE fish_stock_balances SET balance = balance -
  :count WHERE pond_id = :pondId AND fish_type_id = :fishTypeId AND
  tenant_id = :tenantId AND balance >= :count`); zero rows affected ⇒
  read the current balance and throw `BusinessException` naming it, roll
  back, create nothing.
- This replaces the row-locking approach from the original design —
  the balance table's conditional update is atomic by construction, no
  lock/timeout tuning needed.
- **New shared responsibility:** every existing code path that writes a
  `FishStockEvent` (seeding, mortality, sampling-removal, transfers) must
  also update `fish_stock_balances` in the same transaction, via one
  shared service method — not duplicated per caller. Phase 09 must plan
  a task per existing stock-event write path, not only the new harvest
  one (ADR-002's consequence).

### `HarvestService.updateHarvestLog` — edit rules (FRS-008, UC-002)
- Reject (400) if the request attempts to change `pondId` or
  `fishTypeId` from the existing log's values.
- If `isFinal` is unchanged: recalculate as today, no seed/pond side
  effects.
- If `isFinal` flips `false -> true`: run the same `handleFinalHarvest`
  logic as create.
- If `isFinal` flips `true -> false`: load the `Pond`, compare
  `pond.getCurrentBatchId()` to `harvestLog.getBatchId()`:
  - Equal (or pond's `currentBatchId` is null and consistent with this
    batch's closure): reverse — mark the relevant seeds back to
    "Active", restore `pond.currentBatchId` to this batch's id.
  - Different, non-null: throw `BusinessException` ("Cannot un-finalize:
    pond has been reassigned to a different batch; correct this
    manually.") and change nothing.

### `HarvestService.deleteHarvestLog` — delete rules (FRS-009, FRS-010, UC-003)
- Load the log; if `isFinal` is true, run the same pond/batch
  consistency check as the edit case above. Mismatch → `BusinessException`,
  nothing deleted (log, stock event, or seed/pond state).
- Otherwise: delete the `HarvestLog`, find and delete the
  `FishStockEvent` via a new `findByReferenceId(id)` repository method,
  and (if it was final and the check passed) reverse seed/pond state
  exactly as the edit case's `true -> false` path does — this logic is
  shared between edit and delete, not duplicated (maintainability,
  NFR-010's spirit extended to new code too).

### Authorization (`SecurityConfig`) — per option (B) above
- Define the sensitive path list: `/api/feed-stock/**`,
  `/api/employees/**`, `/api/salary-payments/**`, `/api/suppliers/**`
  (confirm this is the complete list against BRD-006 before coding).
- Add a custom `AuthorizationManager` (or a matcher ordered before the
  catch-all) that denies access to these paths when the request's
  granted authorities are exactly `{ROLE_harvester}` (no other role
  present), and otherwise defers to today's existing behavior
  (authenticated = allowed).
- Harvest-log and pond/batch/fish-type read endpoints remain reachable
  by any authenticated user, same as today — `harvester` doesn't need a
  new *allow* rule there, only the new *deny* rule elsewhere.

### Observability (NFR-005)
- Add `log.info` calls in `recordHarvest`, `updateHarvestLog`,
  `deleteHarvestLog`, and the new blocked-by-conflict paths, each
  including: tenant id, acting user id (from the JWT subject, via
  existing `TenantContext`/security context access pattern already used
  elsewhere), harvest log id, pond id, batch id, and the action
  (created/edited/deleted/blocked).

## Frontend design (`features/harvest-checkout/`)

- `HarvestCheckoutPage.vue` — entry point, added to `router/index.ts`.
- `components/`: `PondSelectStep.vue`, `FishTypeAvailabilityStep.vue`
  (shows live counts from the new availability endpoint),
  `HarvestEntryForm.vue` (count/weight/rate/commission/buyer/date),
  `HarvestPreview.vue` (read-only computed values), `FinalizeConfirm.vue`
  (the separate, explicit final-harvest confirmation per FRS-006, with
  the consequence text spelled out).
- `composables/useHarvestCheckout.ts` — wraps the generated API hooks
  (`usePonds`, `useGetAvailableFishStock`, `useRecordHarvest`) behind the
  project's `useApiAction` error-handling convention; no raw try/catch.
- `api/` — thin service wrapper over Orval-generated hooks, per the
  project's "wrap generated hooks" convention; `src/api/generated/` is
  never hand-edited.

## Liquibase

New changeset required (next available: `26-...`):
- `fish_stock_balances` table: `pond_id`, `fish_type_id`, `tenant_id`,
  `balance` (integer, not null, default 0), with a unique constraint on
  `(pond_id, fish_type_id, tenant_id)` and a `CHECK (balance >= 0)` for a
  second line of defense beyond the application-level conditional
  update.
- A one-time backfill (within the same or an immediately following
  changeset) computing each pond/fish-type/tenant's starting balance as
  the sum of existing `FishStockEvent.quantityDelta` grouped
  accordingly, so history already in the system isn't lost.
- Never modify an existing changeset — this is purely additive, per the
  project's Liquibase rule.

## Error contract (reusing existing conventions)

All new failure cases (over-harvest, pond/fish-type immutable-on-edit,
state-conflict block) are modeled as `BusinessException` → existing
`GlobalExceptionHandler` → 400, consistent with the project's existing
pattern (no new exception type or status code introduced for this
initiative, per NFR-010's maintainability intent extended to the error
model).
