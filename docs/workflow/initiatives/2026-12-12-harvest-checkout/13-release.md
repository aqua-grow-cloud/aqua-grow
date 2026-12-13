> **Correction, 2026-12-13.** The harvester restriction described here did not work, although its tests passed.
> The rest of actuator and several API paths were also open without sign-in. Fixed in
> [#26](https://github.com/aqua-grow-cloud/aqua-grow/pull/26): a harvester-only account now gets an allow-list
> (harvest logs; read ponds, batches, fish types). `SecurityConfig` is the source of truth.

# Phase 13 — Release and Deployment

Initiative: `2026-12-12-harvest-checkout` | Date: 2026-12-12

## Release notes

**Harvest Checkout for the `harvester` role.** Lets farm floor staff
digitize a harvest the moment a buyer deal is agreed by phone — guided
pond → fish-type (with live stock counts) → entry → preview → explicit
final-harvest confirmation — without owner/admin access, with guardrails
against over-harvesting and accidental batch closure.

| Delivered | Traces to |
|---|---|
| Live fish-stock balance (`fish_stock_balances`), kept in sync with every stock-changing event (seeding, mortality, transfers, harvest) | ADR-002 (revised), FRS-001/002, BRD-001/004 |
| Available-stock read endpoint (`GET /api/ponds/{pondId}/available-fish-stock`) | FRS-001/002 |
| Atomic over-harvest guard on harvest creation, verified under real concurrency | FRS-005, NFR-004, BRD-004 |
| Harvest-log edit: pond/fish-type immutable; `isFinal` toggle runs/reverses batch closure; blocked entirely if the pond has moved to a different batch | FRS-008/010, BRD-008/009 |
| Harvest-log delete: removes the log and its stock event, restores the balance, reverses closure where applicable, same state-conflict block | FRS-009/010, BRD-009 |
| `harvester` Keycloak role: denied on feed-stock/employee/salary/supplier paths only when it's a user's *only* recognized role | FRS-007, ADR-001, BRD-006/010 |
| Guided checkout wizard and edit/delete UI in `frontend/src/features/harvesting/` | FRS-001–006, UC-001; FRS-008–010, UC-002/003 |

**Database change**: new Liquibase changeset `26-add-fish-stock-balances.xml`
(additive only) — creates `fish_stock_balances` and backfills it from
existing `fish_stock_events` history. Runs automatically on `api`
startup, same as every other changeset.

**API contract**: one new read endpoint; existing harvest-log endpoints
gain new error cases on the same response shape (no breaking change).
Per `aqua-grow/AGENTS.md`, `scripts/export-openapi.sh` should be re-run
post-deploy to refresh `frontend/openapi.json` for future Orval
regeneration (not done in this session — no live backend was available;
see `tasks/task-008-report.md`).

**Services touched**: `api/`, `frontend/`. `mcp/` and `resource-monitor/`
are unaffected — the Publish workflow's path-filter will only rebuild
`api` and `frontend` images.

## Deployment plan (this repo's actual pipeline, not a generic one)

Grounded in `.github/workflows/publish.yml`, `bump-config.yml`, and
`deploy.yml` — read before writing this, not assumed.

1. **Merge to `main`** (human-approved PR review, per this repo's PR
   expectations in `AGENTS.md`).
2. **`Publish` workflow runs automatically**: CI → builds `api` and
   `frontend` images (only these two, per the path-filter) → **Trivy
   scans both for CRITICAL vulnerabilities, blocking on any** → opens a
   PR on `aqua-grow-cloud/aqua-grow-config` bumping those two services'
   image tags.
3. **Merging that config-repo PR is the actual deploy** (ArgoCD syncs
   `main` there) — **this requires explicit human approval**, per this
   initiative's standing rule that every gate needs it, and per this
   workflow's own release-gate rule that production release is always
   human-approved. I will not merge it myself.
4. **On `api` pod startup**, Liquibase runs changeset `26` automatically,
   creating `fish_stock_balances` and backfilling it from
   `fish_stock_events` history.
5. **Staging/environment promotion mechanics** (if `aqua-grow-cloud/aqua-grow-config`
   has separate overlays per environment) live entirely in that separate
   repo, which is explicitly out of scope for agents working in this one
   (`project-config.md`: "Deployment config repo is separate... not
   touched from here"). Flagging this as the one place I can't give a
   concrete step — whoever handles that repo's promotion should apply
   their normal staged rollout there.

## Rollback steps (written before deploying, per Phase 13's rule)

- **Image/code rollback**: re-run the existing manual `Deploy` workflow
  (`workflow_dispatch`) with the previous known-good tag (the one
  running immediately before this release) and
  `services: ["api","frontend"]`. This reopens a `bump-config` PR
  pointing back; merging it reverts the deploy the same way the forward
  deploy worked.
- **Database rollback**: **not needed and not attempted** — changeset
  `26` is additive only (new table, no altered/dropped columns), per
  this project's Liquibase rule ("never modify an existing changeset").
  Rolling back the `api` image to a version that doesn't use
  `fish_stock_balances` simply leaves that table present but unused;
  nothing breaks.
- **Verification before considering rollback complete**: confirm the
  rolled-back `api`/`frontend` images are serving traffic (ArgoCD sync
  status) and that existing harvest-log read/write still works for a
  known pond/batch.

## Pre-promotion checklist (carries Phase 11/12 findings forward, not dropped)

- [ ] **F-03 follow-up**: before promoting past staging, manually spot-check
  that `fish_stock_balances`'s backfilled values match
  `SUM(quantity_delta)` from `fish_stock_events` for a sample of
  real pond/fish-type combinations — the backfill SQL has no automated
  test (disclosed in `tasks/task-001-report.md`).
- [ ] Confirm `GET /api/ponds/{pondId}/available-fish-stock` responds
  correctly for a real pond in the target environment.
- [ ] Confirm a `harvester`-only JWT is denied on
  `/api/feed-stock`/`/api/employees`/`/api/salary-payments`/`/api/suppliers`
  and still succeeds on harvest-log endpoints, in the deployed
  environment (not just the test suite).
- [ ] Confirm one real harvest create → edit → delete round-trip
  succeeds for a test pond/batch in staging before promoting further.

## Human approval

**Pending.** Per this initiative's rule (every gate needs your explicit
approval) and this workflow's standing release rule, I will not merge
the PR to `main` or the `aqua-grow-cloud/aqua-grow-config` bump PR
myself. This document is ready for your review; once approved, the
numbered deployment plan above executes through the pipeline as
described, with the config-repo PR merge as the one step that still
needs a human hand regardless.
