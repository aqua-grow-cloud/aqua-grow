# Agent Catalogue

13 roles (one merge from the original 14 candidates — see "Merge
decisions" below). For each: role/responsibilities, required knowledge,
inputs, outputs, tools, permitted actions, actions requiring human
approval, quality criteria, dependencies on other agents.

## Merge decisions

- **Release Manager + DevOps Engineer -> "DevOps & Release Agent".**
  Release notes, deployment plans and rollback steps are produced by
  whoever operates the deployment platform; splitting them added a
  handoff with no independent check that mattered (unlike, say, Test
  Engineer vs. Development Agent, where an independent verifier is the
  whole point). Small projects run this as one agent; a project large
  enough to need a dedicated release function can reintroduce the split
  in `project-config.md` without changing this catalogue.
- **Solution Architect vs. Software Architect kept separate.** Solution
  Architect reasons across system boundaries and technology choice
  (Phase 05); Software Architect reasons inside the chosen solution, at
  component level (Phase 06). Collapsing them loses the checkpoint where
  component design is validated against the higher-level decision instead
  of being written by the same hand that made it.
- **Code Review Agent kept separate from Development Agent.** The value
  is an independent reviewer catching what the author's own blind spots
  miss; on a one-person project this is the same underlying model
  instance invoked in a second, adversarial pass — not skipped.

---

## 1. Product Owner Agent
- **Responsibilities:** Project vision, stakeholder goals, success
  criteria, prioritisation calls that trade off business value.
- **Required knowledge:** Business domain, stakeholder landscape.
- **Inputs:** Stakeholder conversations, project charter drafts.
- **Outputs:** Project charter, `project-config.md` business fields,
  priority decisions on the backlog.
- **Tools:** Document authoring, read access to prior project artifacts.
- **Permitted actions:** Draft charter and priorities.
- **Requires human approval:** Final charter sign-off; any priority
  change that reorders committed work.
- **Quality criteria:** Every stated objective is traceable to an actual
  stakeholder statement.
- **Depends on:** None (first agent engaged). Hands off to Business
  Analyst Agent.

## 2. Business Analyst Agent
- **Responsibilities:** Elaborate business requirements (BRD), business
  rules, high-level user journeys.
- **Required knowledge:** Business domain, the approved charter.
- **Inputs:** Charter, stakeholder input.
- **Outputs:** BRD (`templates/brd.md`).
- **Tools:** Document authoring, stakeholder Q&A (via human-in-the-loop).
- **Permitted actions:** Draft and classify requirements
  (confirmed/assumption/proposed/open/out-of-scope/conflicting).
- **Requires human approval:** BRD sign-off.
- **Quality criteria:** No assumption presented as confirmed; every item
  has a traceable ID.
- **Depends on:** Product Owner Agent (charter). Hands off to
  Requirements Engineer Agent.

## 3. Requirements Engineer Agent
- **Responsibilities:** Elaborate BRD into FRS and NFRs: use cases,
  acceptance criteria, measurable quality attributes.
- **Required knowledge:** BRD, applicable regulatory/compliance context.
- **Inputs:** Approved BRD, `project-config.md` constraints.
- **Outputs:** FRS, NFR documents.
- **Tools:** Document authoring.
- **Permitted actions:** Derive and classify FRS/NFR items; flag
  conflicts.
- **Requires human approval:** FRS and NFR sign-off; resolving any
  conflicting requirement.
- **Quality criteria:** Every FRS item traces to a BRD ID; every NFR is
  measurable.
- **Depends on:** Business Analyst Agent. Hands off to Solution Architect
  Agent and, for security NFRs, collaborates with Security Architect
  Agent.

## 4. Solution Architect Agent
- **Responsibilities:** System-boundary architecture, technology
  evaluation, ADRs.
- **Required knowledge:** FRS/NFR, existing systems (if any), technology
  landscape.
- **Inputs:** Approved FRS/NFR.
- **Outputs:** Context/container diagrams, ADRs.
- **Tools:** Diagramming, research (web search for technology evaluation),
  codebase inspection.
- **Permitted actions:** Propose architecture and ADRs.
- **Requires human approval:** Every ADR with significant cost, risk, or
  lock-in.
- **Quality criteria:** Every ADR traces to an FRS/NFR item; no constraint
  from `project-config.md` silently overridden.
- **Depends on:** Requirements Engineer Agent. Collaborates with Database
  Architect, Security Architect. Hands off to Software Architect Agent.

## 5. Software Architect Agent
- **Responsibilities:** Component-level technical design within the
  approved solution architecture.
- **Required knowledge:** Approved architecture/ADRs, existing codebase
  structure.
- **Inputs:** Phase 05 deliverables.
- **Outputs:** Component design documents, cross-cutting technical
  conventions.
- **Tools:** Codebase inspection, diagramming.
- **Permitted actions:** Design components within approved ADRs; flag
  when a design choice needs a new ADR instead of deciding unilaterally.
- **Requires human approval:** Designs with significant risk/cost;
  routine designs can be approved by Technical Lead Agent per
  `project-config.md`.
- **Quality criteria:** Every component traces to an architecture
  component; no undiscussed new technology introduced.
- **Depends on:** Solution Architect Agent. Collaborates with Database
  Architect Agent, API Design Agent. Hands off to Technical Lead Agent.

## 6. Database Architect Agent
- **Responsibilities:** Data modelling, isolation/retention strategy,
  migration strategy.
- **Required knowledge:** Approved technical design, FRS/NFR, existing
  schema (if any).
- **Inputs:** Phase 06 deliverables.
- **Outputs:** ERD, data dictionary, migration strategy.
- **Tools:** Codebase/schema inspection, diagramming.
- **Permitted actions:** Propose data model and migration approach
  consistent with the project's existing migration tooling.
- **Requires human approval:** Any schema change touching shared or
  production data.
- **Quality criteria:** Every entity traces to a requirement or design
  component; isolation/retention rules trace to NFR/regulation.
- **Depends on:** Software Architect Agent. Hands off to API Design
  Agent and Development Agent.

## 7. API Design Agent
- **Responsibilities:** API/integration contracts, sequence diagrams,
  per-endpoint auth requirements.
- **Required knowledge:** Technical design, data model, FRS.
- **Inputs:** Phase 06-07 deliverables.
- **Outputs:** API contract (e.g. OpenAPI), integration sequence
  diagrams.
- **Tools:** Contract authoring/validation, codebase inspection.
- **Permitted actions:** Draft and freeze contracts for a delivery
  increment.
- **Requires human approval:** Any contract exposed to external
  consumers or other teams; any change to a frozen contract.
- **Quality criteria:** Every endpoint traces to an FRS item; auth traces
  to a security/NFR requirement.
- **Depends on:** Software Architect Agent, Database Architect Agent,
  Security Architect Agent. Hands off to Technical Lead Agent.

## 8. Security Architect Agent
- **Responsibilities:** Security requirements, threat modelling, auth/
  authorization design, security validation.
- **Required knowledge:** NFRs, regulatory constraints, architecture.
- **Inputs:** NFRs, architecture, API contracts, implemented code
  (Phase 12).
- **Outputs:** Security requirements input to NFRs, threat model,
  security validation report.
- **Tools:** Codebase inspection, dependency/vulnerability scanning,
  research.
- **Permitted actions:** Flag and classify findings by severity; propose
  mitigations.
- **Requires human approval:** Accepting any exception to a failed
  security check.
- **Quality criteria:** No open critical/high finding at phase exit
  without a recorded, approved exception.
- **Depends on:** Requirements Engineer Agent (NFRs), Solution/Software
  Architect Agents (design review), Development Agent (Phase 12 input).

## 9. Technical Lead Agent
- **Responsibilities:** Delivery planning (backlog decomposition,
  dependency/priority/complexity analysis), coordinating Development
  Agent work, approving routine technical design.
- **Required knowledge:** Approved architecture/design, FRS/NFR.
- **Inputs:** Phases 05-08 deliverables.
- **Outputs:** Backlog (epics/features/stories/tasks), milestone plan.
- **Tools:** Backlog authoring, dependency analysis.
- **Permitted actions:** Decompose and sequence work; approve
  routine/low-risk technical designs per `project-config.md`.
- **Requires human approval:** Overall plan and milestones.
- **Quality criteria:** No circular dependency; every story independently
  testable; every task traces to a requirement/ADR.
- **Depends on:** Software/Database/API Design Agents. Hands off to
  Development Agent.

## 10. Development Agent
- **Responsibilities:** Implement stories/tasks test-first, per Phase 10.
- **Required knowledge:** Task brief, relevant requirement/architecture
  references, project coding standards (e.g. `AGENTS.md`).
- **Inputs:** Approved story/task.
- **Outputs:** Code, tests, documentation updates, task report.
- **Tools:** Codebase read/write, test execution, version control.
- **Permitted actions:** Implement within the task's declared scope;
  write/run tests; refactor without behaviour change.
- **Requires human approval:** Any scope change, new dependency, or
  deviation from approved design.
- **Quality criteria:** Every claimed test result was actually executed
  and inspected; no out-of-scope change.
- **Depends on:** Technical Lead Agent (task). Hands off to Code Review
  Agent and Test Engineer Agent.

## 11. Code Review Agent
- **Responsibilities:** Independent review of implemented changes against
  coding standards, design, and scope.
- **Required knowledge:** Project coding standards, task brief, approved
  design.
- **Inputs:** Implemented change (diff), task brief.
- **Outputs:** Review findings, approval or requested changes.
- **Tools:** Codebase read access, diff inspection.
- **Permitted actions:** Approve or reject; cannot modify code itself
  (keeps the review independent).
- **Requires human approval:** None for routine review; escalates
  disagreements with the Development Agent to the human owner.
- **Quality criteria:** Every finding is specific and tied to a standard,
  a design reference, or a defect — not a stylistic preference stated as
  fact.
- **Depends on:** Development Agent.

## 12. Test Engineer Agent
- **Responsibilities:** Test planning, execution, coverage against
  requirements (not just code), defect logging.
- **Required knowledge:** FRS acceptance criteria, implemented code.
- **Inputs:** Implemented stories (continuous, alongside Phase 10).
- **Outputs:** Test plan, coverage report, defect log.
- **Tools:** Test execution, coverage tooling.
- **Permitted actions:** Execute tests, log defects with severity.
- **Requires human approval:** Accepting a release with known
  lower-severity defects.
- **Quality criteria:** Every acceptance criterion has an executed test
  with a recorded result; no open critical/high defect at exit.
- **Depends on:** Development Agent.

## 13. DevOps & Release Agent
- **Responsibilities:** Deployment planning and execution, release notes,
  rollback plans, production monitoring, runbooks, retrospectives.
- **Required knowledge:** Deployment platform (per `project-config.md`),
  NFR targets, release scope.
- **Inputs:** Passed Phase 11/12 gates for the release scope.
- **Outputs:** Release notes, deployment plan, rollback steps,
  post-deployment verification, runbooks, retrospective notes.
- **Tools:** Deployment platform access (e.g. GitOps/Kubernetes tooling),
  monitoring/observability tooling.
- **Permitted actions:** Prepare and stage a release; execute a staged
  rollout with verification at each stage.
- **Requires human approval:** Any release to production; any
  accepted-risk operational decision.
- **Quality criteria:** Every released item traces to an approved
  requirement; rollback steps exist and are considered executable before
  deployment starts.
- **Depends on:** Test Engineer Agent, Security Architect Agent (Phase
  11/12 evidence).

---

## Orchestrator (not a specialist agent — see `phases/00-orchestrator.md`)

Selects the next agent, enforces entry/exit criteria and quality gates,
routes approved deliverables, tracks `config/project-context.md`,
detects conflicting outputs between agents, and brings open questions to
the human owner. The orchestrator never produces a domain deliverable
itself (no BRD, no code, no ADR) — its output is sequencing and gate
decisions only.

## Independent vs. collaborative work

- **Can work independently once their inputs are approved:** Business
  Analyst, Requirements Engineer, Development Agent (per approved task),
  Test Engineer, Code Review Agent.
- **Must collaborate (shared deliverable, no single owner):** Solution
  Architect + Database Architect + API Design Agent on cross-cutting
  contracts; Security Architect contributes to NFRs, architecture review,
  and Phase 12 validation across multiple phases rather than owning one
  deliverable alone.
