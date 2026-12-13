# Example: Greenfield Project Execution

This is the "TaskFlow" scenario from
`validation/2026-12-12-greenfield-saas-validation.md`, retold as a
step-by-step example of initiating the workflow, not a repeat of the
validation findings.

## Setup
- `project-config.md`: project type = SaaS, greenfield; technology
  fields left blank except what the founder had already committed to
  (hosting provider); constraints = small team, limited budget, no
  existing system to preserve.

## Phase 01-04
- Charter and BRD written from founder conversation; "AI task
  suggestions" correctly stayed a proposed solution until the underlying
  need ("reduce backlog triage time") was confirmed as a BRD item.
- NFRs covered all seven categories; "observability" was marked "not
  applicable — reason: no existing ops team yet, revisit before first
  paying customer" rather than omitted.

## Phase 05-08 (scoped per epic)
- Core epics (accounts, task CRUD, billing) got full architecture/design
  first. A later epic ("reporting dashboard") stayed unscoped —
  Phase 09 planning and Phase 10 implementation started on the approved
  epics without waiting for reporting's architecture, per the
  incremental-scoping rule in `phases/00-orchestrator.md`.
- ADR-001: multi-tenancy model (shared schema, tenant_id column,
  filtered at the ORM level) — traces to NFR-003 (data isolation) and
  FRS-002 (team workspace isolation).

## Phase 09-10
- Backlog decomposed per approved epic; stories independently testable.
  One oversized story ("billing integration") was split into three
  (plan selection, payment method capture, webhook-driven status sync)
  after the Phase 09 detection rules flagged its complexity estimate.
- Implementation followed the RED/GREEN/REFACTOR loop per task; one task
  discovered the approved API contract didn't account for trial-period
  billing states — stopped, reported to the API Design Agent, contract
  revised and re-approved before the task resumed (not patched directly).

## Phase 11-13
- Full suite run per release scope; one critical defect (tenant data
  visible across workspace boundary in a reporting query) blocked release
  until fixed — the gate did its job.
- Release used a staged rollout (10% of workspaces first) with a written
  rollback step (revert deploy + restore the last schema migration) ready
  before the first stage began.

## Phase 14
- Retro surfaced "reporting epic architecture" as the first Phase
  01/05 item for the next cycle — feeding forward rather than treated as
  a one-off follow-up list that goes nowhere.
