# Business Requirements Document — Harvest Checkout for Prod-Operator Role

Initiative: `2026-12-12-harvest-checkout` | Version: 1 | Date: 2026-12-12

## 1. Confirmed requirements

| ID | Requirement | Source | Priority |
|---|---|---|---|
| BRD-001 | A prod-operator can digitize a harvest via a guided checkout flow: pick a pond, choose a fish type from that pond's currently active stock, enter count and total weight, see the computed average weight and price/revenue, and confirm. | Human owner, this conversation | Must |
| BRD-002 | The buyer deal itself happens by phone, outside the system; the system flow starts at digitization, not negotiation. | Human owner | Must |
| BRD-003 | There is no second-approver step — the operator's confirmed submission is the final record (no draft/approve stage). | Human owner (confirmed: "no separate approver") | Must |
| BRD-004 | The system must reject a harvest submission whose count/weight exceeds what is actually still active in the chosen pond for that fish type. | Human owner ("guardrail... including over-harvest validation") | Must |
| BRD-005 | Marking a harvest as the batch's final harvest (closing the batch) must be an explicit, visible confirmation on the checkout screen, not an easy-to-miss checkbox — because it is irreversible today (frees the pond, marks seeds harvested). | Human owner | Must |
| BRD-006 | The prod-operator role has restricted access: it can read pond/batch/fish-type data needed for checkout and submit harvests, but cannot access pricing configuration outside this flow, feed stock, employee/payroll data, or any other tenant's data. | Human owner | Must |
| BRD-007 | The operator manually enters the buyer-negotiated price (`basicRate`) and, if applicable, commission rate as part of digitizing — there is no standing rate card to prefill from. | Confirmed by reading `HarvestLog`/`HarvestService` — no rate-card source exists in the current model | Must |
| BRD-008 | A prod-operator can edit or delete a harvest log they (or another prod-operator in their tenant) submitted — not owner/admin-only. | Human owner (OQ-001 answer) | Must |
| BRD-009 | Deleting a harvest log must also correct every other record that log produced a side effect on: its `FishStockEvent`, and — if it was the final harvest for that fish type/batch — the seed status and pond/batch assignment changes `handleFinalHarvest` made. A delete that leaves those inconsistent is a defect, not an acceptable gap. | Human owner (OQ-001 answer) | Must |
| BRD-010 | The Keycloak role is named `harvester` (realm or client role, surfaced as `ROLE_harvester` the same way existing roles are today). An existing tenant user may hold this role in addition to their existing role(s) — it is not necessarily a separate, dedicated account. | Human owner (OQ-002 answer) | Must |

## 2. Assumptions

| ID | Assumption | Why it matters | Confirmation status |
|---|---|---|---|
| A-001 | `harvester` is a new Keycloak realm/client role, issued the same way existing roles are (JWT, `realm_access`/`resource_access` claims already read by `SecurityConfig`) — no new auth mechanism. | Determines whether Phase 05 needs a new auth design or just a new role + authorization rule. | **Confirmed** (role name and multi-role holding answered; mechanism assumption still carried into Phase 05 design, not re-opened). |
| A-002 | One `harvester`-role user belongs to exactly one tenant, same as other non-root users today — holding `harvester` doesn't change tenant scoping. | Affects whether any new tenant-switching logic is needed. | Unconfirmed — carried to Phase 05 unless corrected now. |
| A-003 | `buyer` stays a free-text field (matches today's model); no new Buyer entity is being requested. | Avoids building a buyer directory nobody asked for. | My call, flagged — correct me if a buyer list/history is actually wanted. |

## 3. Proposed solutions
(none beyond what's already captured as confirmed requirements — the
"how" was largely settled in conversation already.)

## 4. Open questions

None outstanding — OQ-001 and OQ-002 were answered and moved into
section 1 as BRD-008/009/010.

## 5. Out of scope

| Item | Reason |
|---|---|
| A second approval/review step before a harvest is final | Explicitly ruled out — operator-driven, no separate approver (BRD-003) |
| Digital buyer negotiation inside the system | Phone call stays off-system (BRD-002) |
| Changing the harvest financial calculation itself (`validateAndRecalculateHarvest`) | Reused as-is; only access/guardrails/UX change |

## 6. Conflicting requirements

None identified.

## 7. Risks

| Risk | Likelihood | Impact | Mitigation |
|---|---|---|---|
| Operator mis-taps the final-closure confirmation and closes a batch unintentionally | Medium | High (irreversible today) | BRD-005's explicit confirmation step; consider a secondary "type to confirm" or similar in Phase 06 design |
| Over-harvest validation (BRD-004) has a race condition if two operators submit for the same pond/fish type concurrently | Low-Medium | Medium (stock count goes negative/inconsistent) | Flag for Phase 06 technical design — likely needs a DB-level check, not just a UI-time one |
| Deleting a harvest log that was the final harvest for a batch (BRD-009) must reverse pond/seed state that may have been further changed since — e.g. the pond may already have a new batch assigned | Low | High (could corrupt an unrelated, later batch's pond assignment if reversed naively) | Flag for Phase 06 technical design — delete must check current state before reversing, not blindly undo |
