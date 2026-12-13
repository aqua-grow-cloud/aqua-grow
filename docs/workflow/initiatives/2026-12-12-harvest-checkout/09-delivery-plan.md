> **Correction, 2026-12-13.** The harvester restriction described here did not work, although its tests passed.
> The rest of actuator and several API paths were also open without sign-in. Fixed in
> [#26](https://github.com/aqua-grow-cloud/aqua-grow/pull/26): a harvester-only account now gets an allow-list
> (harvest logs; read ponds, batches, fish types). `SecurityConfig` is the source of truth.

# Delivery Plan — Harvest Checkout for Prod-Operator Role

Initiative: `2026-12-12-harvest-checkout` | Version: 1 | Date: 2026-12-12

## Epic

**EPIC-001: Harvest checkout for the `harvester` role.** Traces to all of
BRD-001..010 / FRS-001..011. Delivered across three milestones below.

## Dependency graph (checked for cycles — none found)

```
STORY-001 (balance table + backfill)
   └── STORY-002 (wire balance updates into existing stock-event paths)
         ├── STORY-003 (available-stock read endpoint)
         └── STORY-004 (over-harvest guard on create)
STORY-005 (edit rules + shared reversal helper)
   └── STORY-006 (delete rules, reuses reversal helper)
STORY-007 (harvester authorization) — independent
STORY-008 (frontend checkout wizard) — depends on STORY-003, STORY-004
STORY-009 (frontend edit/delete UI) — depends on STORY-005, STORY-006, STORY-008
```

## Milestones

| Milestone | Stories | Delivers |
|---|---|---|
| M1 — Foundation | STORY-001, STORY-002, STORY-007 | Correct, trustworthy live balance; `harvester` role recognized and gated — nothing user-facing yet |
| M2 — Backend harvest behavior | STORY-003, STORY-004, STORY-005, STORY-006 | All new API behavior, independently testable via API tests before any UI exists |
| M3 — Frontend | STORY-008, STORY-009 | The actual checkout wizard and edit/delete UI operators use |

---

### STORY-001: Add `fish_stock_balances` table with backfill
- **Traces to:** ADR-002 (revised), FRS-001/002, NFR-006
- **Acceptance criteria:**
  1. Liquibase changeset `26-add-fish-stock-balances.xml` creates the
     table with the unique constraint and `CHECK (balance >= 0)`.
  2. After migration, every existing `(pond_id, fish_type_id, tenant_id)`
     combination with `FishStockEvent` history has a row whose balance
     equals the sum of those events' `quantityDelta`.
- **Dependencies:** none.
- **Priority:** Must (blocks everything else).
- **Complexity:** S.
- **Technical tasks:** write and register the changeset; write the
  backfill query.
- **Testing tasks:** a `@DataJpaTest`/migration test asserting backfilled
  balances match a hand-computed sum for seeded test data.

### STORY-002: Wire balance updates into every existing stock-event write path
- **Traces to:** ADR-002's consequence, NFR-010
- **Acceptance criteria:**
  1. A single shared service method creates a `FishStockEvent` and
     updates `fish_stock_balances` together, in one transaction.
  2. Every existing caller that creates a `FishStockEvent` today
     (seeding, mortality logging, sampling-removal, transfers) is
     switched to call this shared method instead of creating the event
     directly.
  3. No existing test for those paths regresses; new tests confirm the
     balance updates alongside the event for each event type.
- **Dependencies:** STORY-001.
- **Priority:** Must.
- **Complexity:** M (touches several existing services — flagged in
  Phase 05/07 as the main scope-widening consequence of ADR-002).
- **Technical tasks:** locate and refactor each existing
  `FishStockEventRepository.save(...)` call site to go through the
  shared method.
- **Testing tasks:** one test per event type (SEED, HARVEST, MORTALITY,
  SAMPLING, TRANSFER_OUT, TRANSFER_IN) confirming balance direction and
  magnitude.

### STORY-003: Available-stock read endpoint
- **Traces to:** FRS-001, FRS-002
- **Acceptance criteria:**
  1. `GET /api/ponds/{pondId}/available-fish-stock` returns
     `[{fishTypeId, fishTypeName, availableCount}]` sourced from
     `fish_stock_balances`, tenant-scoped.
  2. A fish type with zero balance is either omitted or shown as zero
     (pick one, document it) — **my call:** show as zero rather than
     omit, so the operator sees it existed and ran out, rather than it
     looking never-stocked.
- **Dependencies:** STORY-002 (balances must be correctly maintained to
  be meaningful).
- **Priority:** Must.
- **Complexity:** S.
- **Technical tasks:** controller + service method + repository query;
  join to fish-type name.
- **Testing tasks:** `@WebMvcTest` for the controller; service test for
  zero-balance display behaviour.

### STORY-004: Over-harvest guard on create
- **Traces to:** FRS-005, NFR-004
- **Acceptance criteria:** (per UC-001's acceptance criteria 1-2 in the
  FRS, plus:) a concurrency test (NFR-004) confirms exactly one of two
  simultaneous over-the-limit submissions succeeds.
- **Dependencies:** STORY-002.
- **Priority:** Must.
- **Complexity:** M (includes the concurrency test, which needs careful
  setup).
- **Technical tasks:** conditional-update guard in `recordHarvest`;
  error-message construction naming the actual balance; audit log line
  (NFR-005) for both success and the rejected case.
- **Testing tasks:** happy path; over-the-limit rejection with exact
  error text; the concurrency test above.

### STORY-005: Edit rules (immutable fields, isFinal toggle, shared reversal helper)
- **Traces to:** FRS-008, FRS-010, UC-002
- **Acceptance criteria:** UC-002's three acceptance criteria from the
  FRS.
- **Dependencies:** none beyond existing harvest code (does not depend
  on the balance work — un-finalizing does not restore balance, since
  the harvested fish are still gone regardless of batch-closure status;
  confirmed in Phase 07/08 design).
- **Priority:** Must.
- **Complexity:** M.
- **Technical tasks:** reject pond/fishType change; implement the
  shared "reverse batch closure" helper (seed status + pond assignment),
  used by both this story and STORY-006; state-conflict check against
  `pond.currentBatchId`; audit log line for edit and for blocked edit.
- **Testing tasks:** reject pond/type change; false→true re-runs
  closure; true→false reverses when consistent; true→false blocked when
  pond reassigned, with exact error text.

### STORY-006: Delete rules (reuses shared reversal helper)
- **Traces to:** FRS-009, FRS-010, UC-003
- **Acceptance criteria:** UC-003's two acceptance criteria from the FRS.
- **Dependencies:** STORY-005 (shared reversal helper).
- **Priority:** Must.
- **Complexity:** S (most logic reused from STORY-005).
- **Technical tasks:** delete `HarvestLog` + matching `FishStockEvent`
  (`findByReferenceId`); call the shared reversal helper when
  applicable; block entirely (nothing deleted) on state conflict; audit
  log line for delete and for blocked delete.
- **Testing tasks:** delete non-final; delete final+consistent (full
  reversal including stock event removal); delete final+conflicted
  (blocked, nothing changed — assert both the log and its stock event
  still exist).

### STORY-007: `harvester` role authorization (Option B)
- **Traces to:** FRS-007, ADR-001
- **Acceptance criteria:**
  1. A JWT with only `ROLE_harvester` gets 403 on `/api/feed-stock/**`,
     `/api/employees/**`, `/api/salary-payments/**`, `/api/suppliers/**`.
  2. A JWT with `ROLE_harvester` plus any other recognized access keeps
     working on those paths unchanged.
  3. A JWT with only `ROLE_harvester` still succeeds on harvest-log and
     pond/batch/fish-type read endpoints.
- **Dependencies:** none.
- **Priority:** Must.
- **Complexity:** S.
- **Technical tasks:** `SecurityConfig` authorization rule per ADR-001.
- **Testing tasks:** one test per restricted path with harvester-only;
  one test per restricted path with harvester+other; one test confirming
  harvest-log access still works harvester-only.

### STORY-008: Frontend checkout wizard
- **Traces to:** FRS-001..006, UC-001
- **Acceptance criteria:** the full UC-001 flow, including the over-stock
  error display and the separate final-harvest confirmation step
  (FRS-006).
- **Dependencies:** STORY-003, STORY-004.
- **Priority:** Must.
- **Complexity:** M.
- **Technical tasks:** `features/harvest-checkout/` structure per Phase
  06; Orval regeneration after backend endpoints land
  (`npm run api:generate`); router entry.
- **Testing tasks:** Vitest component tests per step; a composable test
  for `useHarvestCheckout`'s error handling via `useApiAction`.

### STORY-009: Frontend edit/delete UI
- **Traces to:** FRS-008, FRS-009, FRS-010, UC-002, UC-003
- **Acceptance criteria:** operator can edit non-immutable fields, flip
  `isFinal` with the correct behaviour, and delete, all with the
  blocked-conflict error surfaced clearly.
- **Dependencies:** STORY-005, STORY-006, STORY-008 (reuses its
  components/patterns).
- **Priority:** Must.
- **Complexity:** S-M.
- **Technical tasks:** edit/delete actions on the existing harvest-log
  list/detail UI (wherever that currently lives in `frontend/`).
- **Testing tasks:** Vitest tests for the blocked-conflict error path and
  the immutable-field UI (pond/fish type shown read-only on edit).

---

## Detection-rule check (per `delivery-planning-process.md` §6)

| Check | Result |
|---|---|
| Missing requirements coverage | Every FRS item traces to at least one story above |
| Circular dependencies | None — graph above is acyclic |
| Unclear acceptance criteria | None — every story's criteria are verifiable, not restated titles |
| Oversized stories | STORY-002 is the largest (M, touches several existing services) but is not split further since its unit of value ("balance is trustworthy everywhere, not just for harvest") isn't separable without leaving the balance inconsistent in between |
| Missing testing activities | Every story lists explicit testing tasks |
| Architectural inconsistencies | None found against approved Phase 05-08 deliverables |
