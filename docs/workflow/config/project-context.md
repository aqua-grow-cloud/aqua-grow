# Project Context (live document)

The orchestrator and every agent read this file before starting work, and
update it after completing a phase or a significant decision. It is the
running memory of *where the project currently stands* — distinct from
`project-config.md` (static facts) and the traceability ledger (formal
links between artifacts).

Keep entries short. Link to the actual deliverable rather than
duplicating its content.

## Stakeholders

| Name/role | Interest | Decision authority (BRD/NFR/release/other) | Contact path |
|---|---|---|---|

## ID counters

(See `traceability/traceability-guide.md` rule 2. An agent increments the
relevant counter and records the new ID here in the same action that
creates the item.)

| Artifact type | Next available number |
|---|---|
| BRD | 001 |
| FRS | 001 |
| NFR | 001 |
| ADR | 001 |
| STORY | 001 |
| TASK | 001 |

## Current phase

- **Phase:** (e.g., "05 — Solution architecture")
- **Status:** (not started / in progress / blocked / gate passed)
- **Blocking issues:**

## Phase history

| Phase | Status | Deliverable(s) | Approved by | Date |
|---|---|---|---|---|
| 01 Discovery | | | | |
| 02 Business requirements | | | | |
| 03 Functional requirements | | | | |
| 04 Non-functional requirements | | | | |
| 05 Solution architecture | | | | |
| 06 Technical design | | | | |
| 07 Data modelling | | | | |
| 08 API & integration design | | | | |
| 09 Delivery planning | | | | |
| 10 Implementation | | | | |
| 11 Testing & QA | | | | |
| 12 Security & performance | | | | |
| 13 Release & deployment | | | | |
| 14 Operations | | | | |

## Open questions awaiting human decision

- (question) — (raised in phase) — (blocking what)

## Known assumptions not yet confirmed

- (assumption) — (source) — (risk if wrong)
