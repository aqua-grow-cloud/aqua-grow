> **Correction, 2026-12-13.** The harvester restriction described here did not work, although its tests passed.
> The rest of actuator and several API paths were also open without sign-in. Fixed in
> [#26](https://github.com/aqua-grow-cloud/aqua-grow/pull/26): a harvester-only account now gets an allow-list
> (harvest logs; read ponds, batches, fish types). `SecurityConfig` is the source of truth.

# Phase 11 — Testing & QA Report

Initiative: `2026-12-12-harvest-checkout` | Date: 2026-12-12

## Full suite re-run (fresh, not cached — per `governance.md` §1 validation procedure)

- **Backend** (`./gradlew :api:test --rerun-tasks`): 35 test files, **385
  tests, 0 failures, 0 errors**. `BUILD SUCCESSFUL`.
- **Frontend** (`npx vitest run`): 13 test files, **11 passed, 2 failed**;
  **46/46 tests that executed, passed**. The 2 failed suites
  (`FeedLogPivotTable.test.ts`, `useSalaryPayments.test.ts`) are
  **pre-existing and unrelated** — both fail because this environment's
  `frontend/src/api/generated/` (gitignored Orval output) was never
  regenerated against a live backend in this session; their errors name
  feed-log/salary-payment modules this initiative never touched. Already
  disclosed in `tasks/task-008-report.md` and `tasks/task-009-report.md`.

## Requirement coverage (FRS acceptance criteria → tests)

| FRS | Acceptance criterion | Test(s) | Status |
|---|---|---|---|
| FRS-001/002 | Pond's active fish types with live counts, zero shown not omitted | `FishStockBalanceServiceTest.getAvailableStock_resolvesFishTypeNamesAndIncludesZeroBalances`, `PondControllerTest.getAvailableFishStock_shouldReturnAvailableStock`, `useHarvestCheckout.test.ts` (exposes zero-balance entry) | Covered |
| FRS-003 | Entry form captures count/weight/rate/commission/buyer/date/final-toggle | `HarvestCheckoutDialog.test.ts` (fields drive the flow); `HarvestServiceTest` (fields reach the backend) | Covered |
| FRS-004 | Preview shown before submit | `useHarvestCheckout.test.ts` → `calculateHarvestPreview` (both cultivation types) | **Partially covered** — the pure calculation is fully tested; the dialog's *rendering* of those values isn't asserted by a component test. Logged as Finding F-01 below (low severity). |
| FRS-005 | Over-harvest rejected, nothing created | `HarvestServiceTest.recordHarvest_shouldRejectOverHarvest`, `FishStockBalanceRepositoryTest.deductBalance_*`, `HarvestCheckoutDialog.test.ts` (client-side mirror) | Covered |
| FRS-006 | Final-harvest confirmation is a distinct, explicit step | `HarvestCheckoutDialog.test.ts` ("requires the second confirmation...") | Covered |
| FRS-007 | `harvester`-only requests denied on sensitive paths, unaffected otherwise | `SecurityConfigTest` (5 tests, incl. the non-role-scope edge case) | Covered |
| FRS-008 | Edit allowed; pond/fish type immutable | `HarvestServiceTest.updateHarvestLog_shouldReject*`, `HarvestEditDialog.test.ts` (read-only display) | Covered |
| FRS-009 | Delete removes log + matching stock event, restores balance | `HarvestServiceTest.deleteHarvestLog_nonFinal_deletesAndRestoresBalance` | Covered |
| FRS-010 | State-conflict blocks edit (un-finalize) and delete entirely | `HarvestServiceTest.updateHarvestLog_trueToFalse_blockedWhenPondReassigned`, `deleteHarvestLog_final_blockedWhenPondReassigned`, `HarvestEditDialog.test.ts` (UI-level double confirmation) | Covered |
| FRS-011 | No approval/draft stage — all operations take effect immediately | Implicit in every test above: each calls create/update/delete and asserts immediate state change, with no pending/approval step anywhere in the code | Covered (by absence — no gate exists to test around) |
| NFR-004 | Concurrency: exactly one of two over-the-limit requests succeeds | `FishStockBalanceRepositoryTest.deductBalance_underConcurrentOverLimitRequests_onlyOneSucceeds` (real threads, stable across 3 reruns in `task-004-report.md`) | Covered (NFR validation proper is Phase 12's job; flagging this one here since its test already exists) |

## Findings (defect log)

| ID | Finding | Severity | Disposition |
|---|---|---|---|
| F-01 | `HarvestCheckoutDialog`'s rendering of preview values (avg weight, rate, revenue) isn't directly asserted by a component test — only the underlying `calculateHarvestPreview` function and the over-stock/final-confirmation interactions are. | Low | Accepted for this release — the calculation itself is fully unit-tested and the template binding is simple interpolation; recorded as a follow-up, not blocking. |
| F-02 | Two frontend test suites fail in this environment due to a missing, gitignored, regeneratable artifact (`api/generated/`), unrelated to this initiative. | Informational | Not a defect in delivered work; pre-existing and environment-specific. No action within this initiative. |
| F-03 | The Liquibase backfill SQL in STORY-001's changeset has no automated test (this project's test convention disables Liquibase in favor of Hibernate `ddl-auto`). | Low | Already disclosed in `tasks/task-001-report.md`; recommend a manual check against staging data before production release (carried into Phase 13's release checklist). |

No critical or high-severity defects found. Per `quality-gates/gate-catalogue.md` row 11, Phase 11's exit criterion ("every acceptance criterion in scope has an executed test; no open critical/high defect") is met.

## Phase 11 exit decision

**Pass.** All FRS items have at least one executed, passing test from this
cycle (not a historical/stale result — the full suites above were
re-run fresh, not from cache, per `governance.md`'s validation
procedure). Findings F-01 through F-03 are low-severity/informational and
don't block the gate; F-01 and F-03 are carried forward as follow-up
items rather than silently dropped.
