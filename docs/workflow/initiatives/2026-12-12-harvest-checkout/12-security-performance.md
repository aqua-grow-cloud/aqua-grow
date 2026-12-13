> **Correction, 2026-12-13.** The harvester restriction described here did not work, although its tests passed.
> The rest of actuator and several API paths were also open without sign-in. Fixed in
> [#26](https://github.com/aqua-grow-cloud/aqua-grow/pull/26): a harvester-only account now gets an allow-list
> (harvest logs; read ponds, batches, fish types). `SecurityConfig` is the source of truth.

# Phase 12 — Security and Performance Validation

Initiative: `2026-12-12-harvest-checkout` | Date: 2026-12-12

## Security validation

### NFR-001 / NFR-002 (authorization, tenant isolation)

- **`harvester`-only path restriction**: `SecurityConfigTest`, 5/5 passing
  (fresh run as part of the 387-test full suite re-run below), including
  the non-role-scope edge case that would otherwise fail open.
- **Tenant isolation for the new entity**: `FishStockBalance` uses the
  same `@Filter(name = "tenantFilter", ...)` + `TenantGuardListener`
  convention as every other entity; `TenantAspect` auto-enables the
  Hibernate filter on every controller method call
  (`@Before("execution(* com.aquagrow.api.controller..*(..))")`),
  confirmed by reading the existing aspect rather than assumed. All new
  repository queries additionally scope explicitly by `tenantId` in their
  `WHERE` clause (defense in depth, matching the existing
  `FeedStockRepository.deductStock` precedent).
- **Gap found and closed during this validation, not before**: cross-
  tenant access-denial for `updateHarvestLog`/`deleteHarvestLog` is
  logic that **pre-dates this initiative**, but had **never been
  tested** — confirmed by searching before assuming it was covered. Added
  `updateHarvestLog_shouldRejectCrossTenantAccess` and
  `deleteHarvestLog_shouldRejectCrossTenantAccess`; both pass.
- **New endpoint tenant-scoping**: `PondController.getAvailableFishStock`
  reads the tenant id from `TenantContext` the same way every other
  endpoint in this controller does — no bypass introduced.

### Secrets / sensitive data in new logging (NFR-005 cross-check)

Reviewed every new `log.info`/`log.debug` call added across STORY-001–009:
all log tenant id, pond/batch/fish-type ids, counts, and the acting
username (not a credential) — no token, password, or raw JWT is logged
anywhere in the new code.

### Dependency / supply-chain

No new third-party dependency was introduced by this initiative — every
story reused libraries already present (Spring Security, Spring Data
JPA, Lombok, Vuetify, TanStack Query). No new attack surface from
dependencies to scan. This repo has no configured dependency-vulnerability
scanner (e.g. OWASP Dependency-Check) to run as part of this gate —
stating that plainly rather than claiming a scan that didn't happen.

### Prompt injection / untrusted input

Not applicable — this initiative has no AI/LLM-facing surface; `buyer`
remains free text as before (BRD assumption A-003), stored and displayed,
never interpreted as an instruction anywhere.

## Performance validation

### NFR-006 (no new N+1 / full-table scan)

Reviewed `FishStockBalanceService.getAvailableStock`: exactly two queries
regardless of row count (`findByTenantIdAndPondId` once,
`findByTenantId` for fish types once, joined in-memory via a map) — no
per-row query, no N+1. `fish_stock_balances`'s unique constraint
`(pond_id, fish_type_id, tenant_id)` serves as a usable index for the
pond-scoped read given this table's expected low row count per pond
(a handful of fish types), consistent with NFR-007's "not applicable"
scalability call — no additional index judged necessary at this volume.

### NFR-004 (concurrency correctness) — formal sign-off

Already implemented and verified in STORY-004
(`FishStockBalanceRepositoryTest.deductBalance_underConcurrentOverLimitRequests_onlyOneSucceeds`,
real threads against a real H2 instance, stable across 3 reruns per
`tasks/task-004-report.md`). Re-ran once more here as part of the full
suite re-run below — still passing. No load/throughput target exists for
this low-frequency event per NFR-007; correctness under concurrency is
the property that matters, and it's verified.

## Full suite re-run (fresh, evidence for this gate)

`./gradlew :api:test --rerun-tasks` → **387 tests, 0 failures, 0 errors**,
`BUILD SUCCESSFUL` (385 from Phase 11 + the 2 new cross-tenant tests
added during this phase).

## Findings

| ID | Finding | Severity | Disposition |
|---|---|---|---|
| F-04 | No dependency-vulnerability scanner is configured in this repo to run as part of this gate. | Low | Not introduced or worsened by this initiative (no new dependency); recommend as a project-wide follow-up, not specific to harvest-checkout. |

No critical or high-severity findings. The cross-tenant test gap (closed
during this phase) is not logged as an open finding since it's already
fixed and verified, not left outstanding.

## Phase 12 exit decision

**Pass.** Every NFR with a measurable target in scope (NFR-001, NFR-002,
NFR-004, NFR-006) has corresponding verification evidence from this
cycle; no open critical/high finding. F-04 is informational/low and
doesn't block — carried forward as a project-wide (not feature-specific)
recommendation.
