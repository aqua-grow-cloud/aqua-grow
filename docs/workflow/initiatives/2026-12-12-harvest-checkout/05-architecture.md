> **Correction, 2026-12-13.** The harvester restriction described here did not work, although its tests passed.
> The rest of actuator and several API paths were also open without sign-in. Fixed in
> [#26](https://github.com/aqua-grow-cloud/aqua-grow/pull/26): a harvester-only account now gets an allow-list
> (harvest logs; read ponds, batches, fish types). `SecurityConfig` is the source of truth.

# Solution Architecture — Harvest Checkout for Prod-Operator Role

Initiative: `2026-12-12-harvest-checkout` | Version: 1 | Date: 2026-12-12

## Architecture vision

Add a guided harvest-checkout capability and a scoped `harvester` role to
the existing monolith-per-service architecture (Spring Boot `api/` +
Vue `frontend/`) without introducing new infrastructure, new services,
or a new authorization mechanism — this is a feature within the existing
system, not a new system.

## Architecture principles (for this initiative)

1. Reuse the existing JWT role model (`SecurityConfig`); don't build a
   parallel authorization system for one new role.
2. Reuse the existing single-PostgreSQL-instance transactional model for
   concurrency correctness (NFR-004); don't introduce a distributed lock
   service for a single-DB problem.
3. No new frontend module pattern — the checkout flow is a new feature
   folder (`features/harvest-checkout/`) following the existing
   feature-first convention, not a new app or micro-frontend.

## Context (textual — no new external actors or systems)

```
[Browser, harvester-role user]
        |
        v
[frontend/ Vue app] --(existing OpenAPI contract, extended)--> [api/ Spring Boot]
                                                                      |
                                                                      v
                                                              [PostgreSQL]
```

No new external system, no new integration. `mcp/` and
`resource-monitor/` are untouched by this initiative.

---

## ADR-001: Authorization model for the `harvester` role

- **Status:** proposed
- **Traces to:** FRS-007, NFR-001, NFR-002, BRD-006, BRD-010

### Context
A new role needs to grant narrow access (harvest read/create/update/
delete + the pond/batch/fish-type reads checkout needs) and exclude
everything else (feed-stock, employee, salary, supplier, admin), while
an existing tenant user may also hold this role alongside their current
one(s).

### Options considered
| Option | Pros | Cons |
|---|---|---|
| A. Add `harvester` as a Keycloak realm role, extend `SecurityConfig`'s existing `hasRole`/matcher pattern with a new matcher group for harvest endpoints, default-deny elsewhere | Matches the existing model exactly (same JWT converter, same `ROLE_` prefixing already implemented); minimal new code | Requires enumerating allowed endpoints explicitly, which must be kept in sync as harvest endpoints change |
| B. Introduce a general-purpose permission/claims system (fine-grained scopes beyond roles) | More flexible long-term | New authorization concept not used anywhere else in the codebase; disproportionate for one role |
| C. Enforce restriction only in the frontend (hide UI for non-harvest areas) | Fastest to build | Not a real security boundary — API would still accept the calls; violates NFR-001/002 outright |

### Decision
**Option A.** Add `harvester` as a Keycloak role. In `SecurityConfig`,
add method-level `@PreAuthorize`/matcher rules so harvest-log endpoints
accept `harvester` (and existing owner/admin roles), while every other
endpoint's existing rule is unchanged — `harvester` alone has no grant
there, so it's excluded by the existing default (`anyRequest().authenticated()`
without a `harvester` grant means still needs an explicit allow, so the
matcher list is additive-only; nothing becomes more open by adding this
role). Tenant scoping is unaffected: `harvester` doesn't change which
tenant a user belongs to (A-002 assumption still holds — no tenant
behavior changes).

### Consequences
- Easy to audit: the harvest endpoint matcher list in `SecurityConfig`
  is the single place reviewers check for BRD-006/FRS-007 compliance.
- A future endpoint added to the harvest area must be added to this
  matcher list explicitly — a maintenance point to flag in code review,
  not automatic.

### Risks
- If a harvest-adjacent endpoint is added later and the developer
  forgets to add it to the allow-list, `harvester` simply can't use it
  (fails closed) — the safer failure direction, so the main watch-item
  is "feature doesn't work," not "security hole."

### ADR scope checklist
- Data architecture: none (no schema change for roles — Keycloak-side).
- API/integration architecture: yes — endpoint-level authorization rules.
- Security architecture: yes — this *is* the security decision.
- Deployment architecture: none (no new deployable).
- Observability architecture: tie-in with NFR-005 (log actions); not
  this ADR's concern directly.
- Scalability/resilience: none.

---

## ADR-002: Concurrency guard for over-harvest validation

- **Status:** accepted (revised during Phase 07 data modelling — see
  note below)
- **Traces to:** FRS-005, NFR-004, BRD-004

### Revision note (Phase 07 finding)
The original version of this ADR proposed locking `FishSeed` rows. Phase
07 found that `FishSeed` is a stocking record, not the live inventory
count — the true available count is the running balance of
`FishStockEvent` entries. Locking `FishSeed` would not have serialized
anything. This ADR is revised below to a denormalized running-balance
table, the same pattern already used for `FeedStock.currentStock`.

### Context
Two concurrent harvest submissions for the same pond/fish type must not
both succeed if their combined count exceeds available stock (NFR-004).
The available count is the running balance of signed `FishStockEvent`
deltas (`SEED`/`TRANSFER_IN` positive, `HARVEST`/`MORTALITY`/
`TRANSFER_OUT` negative) for that pond/fish type, not a column on
`FishSeed`.

### Options considered
| Option | Pros | Cons |
|---|---|---|
| A. Lock `FishSeed` rows (original proposal) | — | **Rejected**: doesn't serialize anything, since `FishSeed` isn't the balance source of truth |
| B. Aggregate `FishStockEvent` under a `SELECT ... FOR UPDATE`-style lock on the event rows for that pond/fish type at submit time | Correct if implemented carefully | Locking a growing, unbounded set of historical rows is awkward and doesn't match how `FeedStock` already solves this same class of problem |
| C. Denormalized running-balance table (`fish_stock_balances`: pondId, fishTypeId, tenantId, balance), updated atomically alongside every `FishStockEvent` write via a conditional `UPDATE ... SET balance = balance - :n WHERE balance >= :n`, mirroring the existing `FeedStock.currentStock` pattern | Atomic by construction (no explicit lock or timeout to manage), O(1) read for the availability endpoint (helps NFR-006), consistent with an existing, proven pattern in this codebase | New table to keep in sync with `FishStockEvent`; every code path that writes a stock event must also update the balance |

### Decision
**Option C.** Add `fish_stock_balances` (pondId, fishTypeId, tenantId,
balance). Every operation that today creates a `FishStockEvent`
(seeding, harvest, mortality, sampling-removal, transfers) also updates
this balance in the same transaction. The over-harvest guard becomes:
`UPDATE fish_stock_balances SET balance = balance - :count WHERE
pond_id = :pondId AND fish_type_id = :fishTypeId AND tenant_id = :tenantId
AND balance >= :count` — zero rows affected means insufficient stock,
handled as a `BusinessException` naming the actual balance (read in the
same transaction for the error message).

### Consequences
- All existing code paths that write a `FishStockEvent` (seeding,
  mortality logging, sampling, transfers — not only harvest) must also
  maintain this balance, or it drifts from reality. This widens this
  initiative's backend touch-points slightly beyond harvest-only code,
  but is necessary for the balance to be trustworthy at all; Phase 09
  must plan a task for each existing stock-event write path, not only
  the new harvest one.
- A one-time backfill is needed so `fish_stock_balances` starts correct
  for ponds/fish-types that already have `FishStockEvent` history.

### Risks
- If a future code path creates a `FishStockEvent` without going through
  the shared balance-update logic, the balance silently drifts — mitigate
  by putting the balance update inside the same service method that
  creates the event (not duplicated at each caller), per NFR-010's
  maintainability intent.

### ADR scope checklist
- Data architecture: yes — new table, backfill, one new invariant (events
  and balance updated together).
- API/integration: none beyond the existing availability endpoint shape.
- Security: none.
- Deployment: backfill migration runs once at deploy time (Liquibase).
- Observability: a rejected over-harvest (zero rows updated) should log
  the same way other blocked actions do (NFR-005).
- Scalability/resilience: improves on the original proposal — O(1)
  balance read/update instead of aggregating a growing event table.

---

## ADR-003: State-consistency check for edit (isFinal reversal) and delete

- **Status:** proposed
- **Traces to:** FRS-010, NFR-003, BRD-009

### Context
Reversing a final harvest's seed/pond-closure effects (on delete, or on
an `isFinal: true -> false` edit) is only safe if the pond hasn't since
been assigned to a different batch. The system must detect that
condition and block the operation rather than silently corrupting a
newer batch's pond assignment.

### Options considered
| Option | Pros | Cons |
|---|---|---|
| A. At delete/edit time, compare the pond's current `currentBatchId` to the harvest log's `batchId`; proceed with reversal only if they match (or the pond has no assignment, consistent with "no active seeds remain" closure), otherwise block with an error | Uses data already on `Pond`/`HarvestLog`; no new table | Depends on `currentBatchId` always being accurately maintained — already true today since it's the same field `handleFinalHarvest` sets |
| B. Add an explicit audit/history table recording every pond-assignment change, and check history instead of current state | More robust to future edge cases | New table and write path for a check Option A already answers correctly today — disproportionate |

### Decision
**Option A.** Compare `pond.currentBatchId` against the harvest log's
`batchId` before reversing; mismatch (or the pond already reassigned to
a different, non-null batch) blocks the operation with an error naming
the conflict, per FRS-010.

### Consequences
- The block-message must be specific enough for an operator to act on
  ("manual correction" per your answer) — Phase 06 should specify its
  exact wording as part of the API error contract, not leave it generic.

### Risks
- If `currentBatchId` is ever cleared or changed by a path other than
  harvest logic (none currently exists, but future features might), this
  check's accuracy depends on that invariant holding — worth a comment
  at the check site pointing back to this ADR.

### ADR scope checklist
- Data architecture: yes — read of `Pond.currentBatchId` as the
  consistency check.
- API/integration: yes — new error response shape for the blocked case.
- Security: none.
- Deployment: none.
- Observability: blocked attempts should be logged (ties to NFR-005).
- Scalability/resilience: none beyond ADR-002's locking (same
  transaction boundary recommended).
