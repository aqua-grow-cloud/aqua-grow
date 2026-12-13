# Quality Gate Catalogue

Each phase in `docs/workflow/phases/` exits through a gate. This catalogue
is the single source of truth for what evidence is required, so phase
files can stay short and reference it.

| Phase | Required evidence | Pass criteria | Approval authority |
|---|---|---|---|
| 01 Discovery | Project charter, project-config.md | All constraints sourced or flagged as assumption | Human owner |
| 02 Business requirements | BRD | No unresolved conflicting requirements; every item has an ID | Human owner |
| 03 Functional requirements | FRS, use cases | Every FRS item traces to a BRD ID; open questions resolved or deferred with owner | Human owner |
| 04 NFRs | NFR document | Every NFR measurable; conflicts explicit | Human owner |
| 05 Solution architecture | Diagrams, ADRs | Every ADR traces to FRS/NFR; no silent override of project-config constraints | Human owner |
| 06 Technical design | Component design docs | Traces to architecture; no undiscussed new technology | Technical Lead Agent (human for high-risk) |
| 07 Data modelling | ERD, migration strategy | Traces to design; isolation/retention rules traced to NFR/regulation | Human owner |
| 08 API/integration design | API contract, sequence diagrams | Every endpoint traces to FRS; auth traced to NFR/security requirement | Human owner (external contracts) |
| 09 Delivery planning | Backlog | No circular dependencies; every story independently testable; every task traces to a requirement/ADR | Human owner (plan); Technical Lead (story detail) |
| 10 Implementation | Task report with RED/GREEN/REFACTOR + full validation output; confirmation the work is on a dedicated branch, not the trunk | Evidence shows actual execution, not a claim; no out-of-scope change; `git branch --show-current` is not the trunk branch at any point work was done | Technical Lead / Code Review Agent |
| 11 Testing & QA | Test plan, coverage report, defect log | Every acceptance criterion has an executed test; no open critical/high defect | Test Engineer Agent (human for exceptions) |
| 12 Security & performance | Security report, performance report with measured numbers | No open critical/high finding; NFR targets measured, not assumed | Human owner |
| 13 Release & deployment | Release notes, deployment plan with rollback | Every released item traces to a requirement; rollback steps exist pre-deploy | Human owner |
| 14 Operations | Runbook, retrospective, follow-up list | Every incident has a fix, follow-up item, or accepted-risk decision | Human owner (accepted risk) |

See `governance.md` for the validation procedure behind each row, failure/
remediation handling, approval-authority delegation rules, and agents'
standing right to challenge decisions and report inconsistencies.

## Cross-phase governance (applies everywhere, see `phases/00-orchestrator.md`)

1. No unapproved business requirements move into architecture.
2. No unapproved architectural decision moves into implementation.
3. No implementation without sufficient, approved requirements.
4. No phase completion claimed without executed test/verification evidence.
5. No release without a passed quality gate.
6. No undocumented scope changes.
7. No fabricated test results — an agent must have actually run and
   inspected what it reports.
8. No silent modification of an approved deliverable.
9. No implementation work committed directly to the trunk branch — a
   dedicated branch is created (or confirmed to already exist) before the
   first task of an initiative's Phase 10, per
   `phases/implementation-process.md` §0.

## Exceptions

A failed gate blocks dependent phases unless the human owner records an
explicit, time-boxed exception in `traceability/decision-log.md`,
including: what failed, why proceeding anyway is acceptable, and the date
the exception is revisited.
