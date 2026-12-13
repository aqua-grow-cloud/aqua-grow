# Architecture and Technical Design Process

Expands Phases 05-08 with the mechanics those phase files assume: what an
architecture vision/principles set looks like, the diagram levels
expected, how technology gets evaluated instead of assumed, the full
scope an ADR must cover across concerns (data, API, integration,
security, deployment, observability, scalability/resilience), and the
rule that keeps implementation from quietly rewriting the architecture.

## 1. Architecture vision and principles (Phase 05, once per project)

Before component-level ADRs start, the Solution Architect Agent records:

- **Architecture vision**: one paragraph — what kind of system this is
  and the few qualities it must have above all else (derived from the
  NFRs that matter most, not a generic list).
- **Architecture principles**: a short numbered list of standing rules
  this project's architecture decisions must honour (e.g., "no shared
  mutable state between tenants", "every external integration is
  replaceable without a core rewrite"). Principles come from
  `project-config.md` constraints and the NFRs — never invented
  independently of them.

These two live at the top of the project's ADR index so every later ADR
can be checked against them.

## 2. Diagram levels

Use only as many levels as the project's complexity needs — a small
project may stop at container level.

1. **Context diagram**: the system as one box, its actors and the
   external systems it talks to. Produced once, in Phase 05.
2. **Container/component diagrams**: the system's own major parts and how
   they communicate. Produced in Phase 05 (containers) and refined in
   Phase 06 (components within each container).
3. **Sequence/integration diagrams**: cross-system or cross-component
   flows for the scenarios that are non-obvious from the static diagrams.
   Produced in Phase 08 alongside API contracts.

A diagram that stops being accurate after an approved change is a defect,
not cosmetic debt — update it in the same change that invalidates it.

## 3. Technology evaluation (Phase 05)

For any technology choice with real alternatives (language, framework,
datastore, messaging, cloud service):

1. List the options actually available given `project-config.md`
   constraints (don't evaluate options the budget/timeline/team can't
   support).
2. Score each against the NFRs it affects, and against existing-system
   constraints for non-greenfield projects (a "better" database that
   can't be migrated within the project's timeline is not a real option).
3. Record the evaluation inside the ADR that makes the choice — not as a
   separate throwaway comparison that the decision doesn't reference.
4. Never default to a "preferred stack" bias from outside the project;
   if the team already has a stack in production (as this repo does:
   Vue/Spring Boot/PostgreSQL), that counts as a real existing-system
   constraint, not a default to rubber-stamp without comparison when a
   new capability is being added.

## 4. ADR scope checklist

Every ADR (`templates/adr.md`) must state which of these concerns it
touches, even if the answer is "none":

- Data architecture (ownership, isolation model, retention)
- API/integration architecture (contracts, protocols, versioning)
- Security architecture (authn/authz, secrets, data protection)
- Deployment architecture (target platform, environment topology)
- Observability architecture (logging, metrics, tracing, alerting)
- Scalability and resilience (how the component behaves under load or
  partial failure)

Most ADRs touch one or two of these; forcing the explicit checklist
catches the case where a decision has a security or observability
consequence nobody wrote down.

## 5. Security, deployment and observability architecture (Phase 05-06)

- **Security architecture** is not only Phase 12 validation — Security
  Architect Agent reviews the Phase 05 architecture and Phase 06 designs
  before implementation, specifically for: trust boundaries, data
  classification, authn/authz model, secrets handling, and tenant/customer
  isolation where applicable.
- **Deployment architecture** records the target platform and environment
  topology (e.g., this repo's multi-repo GitOps-over-Kubernetes model)
  as an ADR, including how a new component joins that topology — it is
  not left to whoever happens to write the Phase 13 deployment plan.
- **Observability architecture** records, per component, what gets
  logged, what gets measured, and what triggers an alert — tied to the
  NFRs that define acceptable failure detection time, not added
  afterward during an incident.

## 6. Scalability and resilience

For every component with a throughput, availability or latency NFR:
record (in its ADR or component design) what happens at the NFR's stated
limit and one level beyond it, and what the failure mode looks like
(degrade, queue, reject, fail over). "It should scale" is not an
acceptable architecture statement — the NFR's measurable target is what
the design is checked against.

## 7. Traceability (extends `traceability/traceability-guide.md`)

- Every ADR traces to at least one FRS or NFR ID (already required at
  the gate level in `quality-gates/gate-catalogue.md`); this process adds
  that an ADR with **no** traceable driver is treated as "architecture
  invented without a requirement" and sent back for either a requirement
  to be added upstream or the ADR to be dropped.
- Component designs (Phase 06) trace to the architecture component they
  refine; API contracts (Phase 08) trace to both the component design and
  the FRS use case they serve.

## 8. The rule against silent architectural drift

**Implementation agents (Development Agent, and any agent working in
Phase 10 or later) never introduce an architectural change on their own
judgement — including small ones that "obviously" need to happen to make
the code work.**

- If implementation reveals that an approved design is wrong,
  incomplete, or contradicted by the real codebase, the Development Agent
  stops, reports the discrepancy to the Orchestrator, and the relevant
  architecture/design agent revises the ADR or design — which then goes
  back through its own approval gate — before implementation continues
  on that part.
- A new library, a new service boundary, a new data store, or a changed
  API shape are architectural changes by definition, regardless of how
  small the code diff looks.
- This is enforced the same way as the general governance rule in
  `phases/00-orchestrator.md`: "no unapproved architectural decision moves
  into implementation" — this section exists so the reverse direction
  (implementation quietly becoming the architecture) is equally blocked.
