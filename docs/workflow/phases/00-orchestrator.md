# Phase 00 — Orchestrator

## Objective

Sequence the 14 phases, enforce entry/exit criteria and quality gates,
route approved deliverables between agents, track progress in
`config/project-context.md`, and bring conflicting outputs or open
questions to the human owner instead of resolving them silently.

## Responsibilities

1. **Select the agent** for the next activity from
   `agents/agent-catalogue.md`.
2. **Check entry criteria** for the target phase before starting it. If
   unmet, stop and report what is missing rather than starting anyway.
3. **Pass only approved deliverables** downstream. A deliverable produced
   by an agent is a *draft* until its phase's exit criteria are met and,
   where required, the human owner has approved it.
4. **Track progress** by updating `config/project-context.md` after every
   phase transition and every significant decision.
5. **Detect conflicts**: if two agents' outputs disagree (e.g., an API
   design agent proposes a contract the data architect's model can't
   support), stop and escalate to the human owner rather than picking a
   side. Record the conflict and its resolution in
   `traceability/decision-log.md`.
6. **Enforce quality gates** per `quality-gates/gate-catalogue.md`. A
   failed gate blocks every phase that depends on it, unless the human
   owner records an explicit, time-boxed exception.
7. **Request human decisions** whenever a phase's "Human approval
   required" criteria are reached, or when an agent reports an open
   question it cannot resolve itself (see `03-functional-requirements.md`
   for how open questions are classified).

## Phase sequencing rules

- Phases 01-04 (discovery through NFRs) must be approved before phase 05
  (solution architecture) starts, **except** a time-boxed architecture
  spike explicitly approved by the human owner.
- Phases 05-08 (architecture/design) must be approved before phase 09
  (delivery planning) produces implementation-ready tasks **for the scope
  those phases covered.** On an incrementally-delivered project, Phases
  05-08 do not need to cover the entire system before Phase 09 starts:
  architecture/design can be scoped per epic or per milestone, and Phase
  09 may plan and Phase 10 may implement an epic as soon as *that epic's*
  architecture and design are approved — later epics can still be mid
  Phase 05-08. The orchestrator tracks this per epic in
  `config/project-context.md`, not as one project-wide gate.
- Phase 10 (implementation) may run story-by-story as each story clears
  its own entry criteria; it does not need the entire backlog planned
  first.
- Phases 11-12 (testing, security/performance) run continuously alongside
  phase 10, not only at the end; the exit gate for phase 10 requires
  their evidence, not just "code complete".
- Phase 13 (release) cannot start until phases 11 and 12 have passed their
  gates for everything in the release scope.
- Phase 14 (operations) feeds discoveries back into phase 01 of the next
  cycle rather than starting a new, disconnected project.

## Non-negotiable governance (applies to every phase)

See `quality-gates/gate-catalogue.md` for the full list; the orchestrator
must refuse to proceed if any of these are violated:

- No unapproved business requirements move into architecture.
- No unapproved architectural decision moves into implementation.
- No implementation task starts without sufficient, approved requirements.
- No phase is marked complete without test/verification evidence.
- No release happens without a passed quality gate.
- No scope change happens silently — it is logged and, if it affects
  approved requirements or architecture, re-approved.
- No agent reports a test, build or verification result it did not
  actually execute and inspect.
- No agent modifies an already-approved deliverable without recording the
  change and getting it re-approved.
- No implementation agent commits directly to the trunk branch — Phase
  10 does not start until a dedicated branch for the initiative exists
  and is checked out (`phases/implementation-process.md` §0).
