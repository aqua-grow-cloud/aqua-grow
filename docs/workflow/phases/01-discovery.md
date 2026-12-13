# Phase 01 — Project Discovery and Initiation

## Objective
Establish what the project is, who it is for, why it exists now, and the
constraints it must operate within — before any requirement or design work
starts.

## Required inputs
- The initiating request (a brief, a ticket, a conversation).
- Access to any existing codebase, documentation, or prior project
  artifacts.

## Responsible agent
Product Owner Agent, supported by the Orchestrator.

## Activities
1. Identify stakeholders and decision-makers.
2. Capture the project vision, objectives, and what success looks like.
3. Identify project type (greenfield / existing / microservices / SaaS /
   API / modernisation) and record it in `project-config.md`.
4. Identify known constraints (regulatory, budget, timeline, existing
   systems) and record them in `project-config.md`.
5. Identify what is explicitly out of scope.
6. Flag anything stated as fact that is actually an assumption.

## Expected deliverables
- `config/project-config.md` filled in.
- A one-page project charter: vision, objectives, stakeholders, success
  criteria, out-of-scope items.
- Initial entries in `config/project-context.md` (open questions,
  assumptions).

## Validation criteria
- Every constraint in the charter traces to something the stakeholder
  actually said, or is explicitly marked "assumption — needs
  confirmation".
- Project type and technology fields in `project-config.md` are either
  filled in or explicitly marked "to be decided in Phase 05".

## Entry criteria
- A stakeholder request exists (even if informal).

## Exit criteria
- Project charter and `project-config.md` approved by the human owner.

## Human approval required
Yes — charter and project-config approval is a hard gate; Phase 02 cannot
start without it.

## Dependencies on previous phases
None (first phase).
