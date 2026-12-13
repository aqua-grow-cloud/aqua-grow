# Agent Responsibility Matrix

`O` = owns the deliverable, `C` = contributes/reviews, blank = not
involved. See `agent-catalogue.md` for full responsibilities and
`phases/*.md` for phase detail.

| Phase | Product Owner | Business Analyst | Requirements Eng. | Solution Architect | Software Architect | Database Architect | API Design | Security Architect | Technical Lead | Development | Code Review | Test Engineer | DevOps & Release |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 01 Discovery | O | | | | | | | | | | | | |
| 02 Business requirements | C | O | | | | | | | | | | | |
| 03 Functional requirements | | C | O | | | | | | | | | | |
| 04 NFRs | | | O | | | | | C | | | | | |
| 05 Solution architecture | | | C | O | | C | | C | | | | | |
| 06 Technical design | | | | C | O | C | C | | C | | | | |
| 07 Data modelling | | | | | C | O | C | | | | | | |
| 08 API/integration design | | | | | C | C | O | C | | | | | |
| 09 Delivery planning | C | | | | C | C | C | | O | | | | |
| 10 Implementation | | | | | | | | | C | O | C | | |
| 11 Testing & QA | | | | | | | | | | C | | O | |
| 12 Security & performance | | | | | | | | O | | C | | C | |
| 13 Release & deployment | | | | | | | | | | | | C | O |
| 14 Operations | | | | | | | | | | | | | O |

## Reading this matrix

- The Orchestrator is not a row: it operates across every phase
  (sequencing, gates, escalation) and is documented separately in
  `phases/00-orchestrator.md`.
- A blank cell does not mean an agent can never touch that phase — it
  means the phase does not normally require them. Project-specific
  exceptions belong in `config/project-config.md`, not in edits to this
  matrix.
- Where an agent `O`wns a phase, it is still bound by that phase's human
  approval requirements in `quality-gates/gate-catalogue.md` — ownership
  of the deliverable is not the same as authority to approve it.
