# Phase 08 — API and Integration Design

## Objective
Define the contracts between components and external systems before
implementation and code generation begin.

## Required inputs
- Approved technical design (Phase 06) and data model (Phase 07).

## Responsible agent
API Design Agent, with Security Architect Agent for auth/authorization
concerns.

See `architecture-and-design-process.md` for integration/sequence
diagram expectations and the ADR scope checklist.

## Activities
1. Define API contracts (resources, operations, request/response shapes,
   error model).
2. Define integration sequence diagrams for cross-system flows.
3. Define authentication/authorization requirements per endpoint or
   integration.
4. Where the project generates client code from a contract (e.g., an
   OpenAPI-driven client generator), confirm the contract is complete and
   stable enough to generate from before Phase 10 starts.

## Expected deliverables
- API contract document (e.g., OpenAPI spec) or equivalent integration
  contract.
- Integration sequence diagrams.

## Validation criteria
- Every endpoint/operation traces to an FRS item.
- Every endpoint's auth requirement traces to an NFR or security
  requirement.

## Entry criteria
- Phase 06 and 07 exit criteria met.

## Exit criteria
- Contract approved and frozen for the current delivery increment; later
  changes go through a documented change process, not a silent edit.

## Human approval required
Yes, for any contract exposed to external consumers or other teams.

## Dependencies on previous phases
Phases 06, 07.
