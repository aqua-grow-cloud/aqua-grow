> **Correction, 2026-12-13.** The harvester restriction described here did not work, although its tests passed.
> The rest of actuator and several API paths were also open without sign-in. Fixed in
> [#26](https://github.com/aqua-grow-cloud/aqua-grow/pull/26): a harvester-only account now gets an allow-list
> (harvest logs; read ponds, batches, fish types). `SecurityConfig` is the source of truth.

# Non-Functional Requirements — Harvest Checkout for Prod-Operator Role

Initiative: `2026-12-12-harvest-checkout` | Version: 1 | Date: 2026-12-12

Every category below is addressed or marked not applicable with a reason
(`phases/04-non-functional-requirements.md` completeness rule).

| ID | Category | Requirement (measurable) | Source/driver | Traces to |
|---|---|---|---|---|
| NFR-001 | Security | A JWT carrying only `ROLE_harvester` (no other role) must receive 401/403 on every endpoint outside the allowed set (feed-stock, employee, salary, supplier, admin-only, and any other-tenant resource) — verified by an authorization test suite enumerating the restricted set. | FRS-007 | BRD-006 |
| NFR-002 | Security | A `harvester`-role request against a harvest log, pond, batch, or fish type belonging to a different tenant must return 403/404, consistent with today's existing tenant filter — verified by a cross-tenant test case per operation (create/read/edit/delete). | FRS-007, FRS-008 | BRD-006 |
| NFR-003 | Data integrity | Create, edit, and delete operations that touch `HarvestLog` + `FishStockEvent` + seed/pond state are atomic: a failure partway through leaves no partial state change — verified by a rollback test that forces a failure mid-operation and asserts no row was left partially updated. | FRS-005, FRS-009, FRS-010 | BRD-004, BRD-009 |
| NFR-004 | Data integrity / concurrency | Two concurrent harvest submissions for the same pond/fish type whose combined count would exceed the available stock must not both succeed — exactly one succeeds, the other is rejected with the over-harvest error — verified by a concurrency test. | FRS-005 | BRD-004 (risk noted in BRD section 7) |
| NFR-005 | Observability | Every harvest create, edit, delete, and blocked-delete/edit (FRS-010) by a `harvester`-role user logs, at minimum: acting user id, tenant id, harvest log id, pond id, batch id, and the action taken — verified by inspecting log output for each action in integration tests. | FRS-007, FRS-009, FRS-010 | BRD-009 (audit matters because these actions affect recorded revenue) |
| NFR-006 | Performance | Pond/fish-type availability lookups (FRS-001, FRS-002) use the existing lightweight query patterns already used elsewhere in the API (no new N+1 or full-table scan introduced) — verified by reviewing the query plan/repository method used. | FRS-001, FRS-002 | — |
| NFR-007 | Scalability | Not applicable — harvest events are low-frequency (a handful per pond per day); no new scaling concern beyond NFR-004's concurrency correctness requirement, which is a correctness property, not a throughput target. | — | — |
| NFR-008 | Availability | Not applicable — this feature changes no deployment topology, adds no new service, and has no availability target beyond the existing system's. | — | — |
| NFR-009 | Compliance | Not applicable — no new regulated data category is introduced; harvest financial fields are the same ones already recorded today. | — | — |
| NFR-010 | Maintainability | The existing `HarvestService.validateAndRecalculateHarvest` calculation logic is reused unchanged — no duplicate or parallel calculation path is introduced for the checkout UI. | — | BRD (out of scope: "changing the existing harvest financial calculation") |

## Category completeness check

| Category | Covered by (ID) or "Not applicable — reason" |
|---|---|
| Performance | NFR-006 |
| Security | NFR-001, NFR-002 |
| Scalability | NFR-007 — not applicable, reason given |
| Availability | NFR-008 — not applicable, reason given |
| Compliance | NFR-009 — not applicable, reason given |
| Observability | NFR-005 |
| Maintainability | NFR-010 |

## Conflicting NFRs

None identified — NFR-004 (concurrency correctness) and NFR-006
(lightweight queries) are compatible: the concurrency guard is expected
to be a DB-level constraint/locking check, not an expensive application
loop.
