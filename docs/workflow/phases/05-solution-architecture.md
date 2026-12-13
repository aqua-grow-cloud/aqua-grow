# Phase 05 — Solution Architecture

## Objective
Define the overall solution shape: context, major components, technology
choices and their trade-offs, recorded as Architecture Decision Records
(ADRs).

## Required inputs
- Approved BRD, FRS, NFR.
- Existing architecture, if the project is not greenfield.

## Responsible agent
Solution Architect Agent, with Software Architect, Database Architect,
Security Architect agents as contributors.

See `architecture-and-design-process.md` for architecture vision/
principles, diagram levels, technology evaluation method, and the ADR
scope checklist this phase must follow.

## Activities
1. Produce a context diagram (system boundary, external actors/systems).
2. Produce container/component-level diagrams of the proposed solution.
3. Evaluate technology options against NFRs and existing constraints —
   do not default to a "preferred stack" unless the project context
   supports it or an existing codebase already uses it.
4. Write an ADR for every significant decision: context, problem, options
   considered, decision, consequences, risks.
5. Identify where the architecture conflicts with an NFR or FRS item and
   escalate rather than quietly reinterpreting the requirement.

## Expected deliverables
- Context and container/component diagrams.
- A set of ADRs (`templates/adr.md` per decision), numbered and dated.

## Validation criteria
- Every ADR traces to at least one FRS or NFR item.
- No ADR silently overrides a constraint from `project-config.md`.

## Entry criteria
- Phases 02-04 exit criteria met (or an approved, time-boxed architecture
  spike exception recorded in `traceability/decision-log.md`).

## Exit criteria
- Architecture and ADRs approved by the human owner; no unresolved
  conflicting ADRs.

## Human approval required
Yes — every ADR with a significant cost, risk, or lock-in implication.

## Dependencies on previous phases
Phases 01-04.
