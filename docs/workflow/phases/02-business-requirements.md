# Phase 02 — Business Requirements Discovery

## Objective
Translate stakeholder goals into a documented, approved Business
Requirements Document (BRD) that implementation and architecture can be
traced back to.

## Required inputs
- Approved project charter and `project-config.md` from Phase 01.

## Responsible agent
Business Analyst Agent.

See `requirements-engineering-process.md` for stakeholder identification,
discovery technique, and the classification discipline this phase must
follow.

## Activities
1. Elaborate business objectives into business requirements.
2. Capture business rules and policies.
3. Identify user journeys at a business level (not yet functional detail).
4. Separate confirmed requirements, assumptions, proposed solutions, open
   questions, out-of-scope items, and conflicting requirements into
   clearly labelled sections (see `templates/brd.md`).
5. Identify risks tied to business requirements.

## Expected deliverables
- `brd.md` for the project (from `templates/brd.md`).
- Updated `config/project-context.md` open-questions list.

## Validation criteria
- No statement in the "Confirmed requirements" section originated as an
  assumption without stakeholder confirmation.
- Every requirement has an identifier for later traceability.

## Entry criteria
- Phase 01 exit criteria met.

## Exit criteria
- BRD approved by the human owner; no unresolved conflicting requirements.

## Human approval required
Yes.

## Dependencies on previous phases
Phase 01 (charter, constraints).
