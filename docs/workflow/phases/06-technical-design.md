# Phase 06 — Technical Design

## Objective
Turn the approved solution architecture into component-level technical
designs that a development agent can implement from.

## Required inputs
- Approved architecture and ADRs from Phase 05.

## Responsible agent
Software Architect Agent, with Technical Lead Agent.

See `architecture-and-design-process.md` section 5 for how security,
deployment and observability architecture are reviewed at this stage,
and section 8 for the rule against architectural change happening
unapproved, later, during implementation.

## Activities
1. Design each component: responsibilities, interfaces, internal
   structure, error-handling strategy, observability approach.
2. Identify cross-cutting concerns (logging, auth, multi-tenancy or
   equivalent isolation model, configuration).
3. Identify where an existing codebase's current structure constrains or
   must be preserved (critical for non-greenfield projects).
4. Flag any design choice that would require a new ADR rather than
   deciding it unilaterally.

## Expected deliverables
- Component design documents.
- A list of cross-cutting technical conventions implementation must
   follow (these feed the project's own coding-standards file, e.g.
   `AGENTS.md`, without duplicating it here).

## Validation criteria
- Every component design traces to an architecture component from Phase
  05.
- No design introduces a technology not evaluated in Phase 05's ADRs.

## Entry criteria
- Phase 05 exit criteria met.

## Exit criteria
- Technical design reviewed and approved against the ADRs it implements.

## Human approval required
For designs with significant risk or cost impact; routine component
designs can be approved by the Technical Lead Agent per
`project-config.md`'s approval rules.

## Dependencies on previous phases
Phase 05.
