# Project Charter — Harvest Checkout for Prod-Operator Role

Phase 01 deliverable. Initiative: `2026-12-12-harvest-checkout`.

## Vision

Let farm floor staff ("prod-operator") digitize a harvest the moment a
buyer deal is agreed by phone — choosing the fish type, entering count
and weight, seeing the computed price and revenue, and confirming — using
only the data and permissions that role needs, with no access to
pricing configuration, HR/payroll, or other tenants' data.

## Objectives / success criteria

- A prod-operator can record a harvest end-to-end from a guided "harvest
  checkout" screen, without needing owner/admin access.
- The operator cannot submit a harvest for more fish than are actually
  still active in the chosen pond/fish type.
- The operator cannot access anything outside harvest recording (pricing
  config, feed stock, employees/payroll, other tenants).
- Final-batch-closure (`isFinal`) stays an explicit, visible choice on
  the confirm screen, not an easy-to-miss checkbox — consistent with it
  being irreversible today.

## Stakeholders

| Name/role | Interest | Decision authority | Contact path |
|---|---|---|---|
| Human owner (this conversation) | Product owner; approves every gate | BRD/FRS/NFR/ADR/release — all of them, per `project-config.md` | In-session |
| Prod-operator (persona) | End user of the new checkout flow | None (subject of requirements, not an approver) | Represented by human owner |

## Out of scope (for this initiative)

- A second approval step before a harvest becomes final (confirmed
  explicitly: operator-driven, no separate approver).
- Buyer-side digital negotiation (the phone call stays off-system).
- Changing the existing harvest financial calculation logic
  (`HarvestService.validateAndRecalculateHarvest`) — reused as-is.

## Known assumptions (unconfirmed — carried to Phase 02 as BRD items, not
## built against yet)

- The prod-operator role is Keycloak-issued, same JWT/tenant model as
  existing roles (assumption: no new auth mechanism needed, just a new
  realm/client role).
- One operator account can act for exactly one tenant, same as other
  non-root users today.

## Project type / technology

Existing-enterprise, extending the current stack (per
`config/project-config.md`) — Spring Boot API, Vue frontend, Keycloak
roles already in place.

## Human approval

**Pending** — this charter requires your approval before Phase 02
(Business Requirements) starts, per `project-config.md`'s "every phase
gate requires explicit human approval" rule.
