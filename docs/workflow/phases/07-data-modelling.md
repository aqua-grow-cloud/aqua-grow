# Phase 07 — Data Modelling

## Objective
Define the data model and migration strategy needed to support the
functional and non-functional requirements.

## Required inputs
- Approved technical design (Phase 06), FRS/NFR.

## Responsible agent
Database Architect Agent.

## Activities
1. Produce an entity-relationship model.
2. Define data ownership, isolation model (e.g., multi-tenancy strategy),
   and retention rules per NFRs and regulatory constraints.
3. Define the migration strategy, consistent with the project's existing
   migration tooling if one exists (never introduce a second migration
   mechanism without an ADR).
4. Identify data migration risks for non-greenfield projects (existing
   data volume, downtime constraints).

## Expected deliverables
- ERD and data dictionary.
- Migration/versioning strategy document.

## Validation criteria
- Every entity traces to a functional requirement or a technical design
  component.
- Isolation/retention rules trace to an NFR or regulatory requirement.

## Entry criteria
- Phase 06 exit criteria met.

## Exit criteria
- Data model approved by the human owner.

## Human approval required
Yes — schema changes to shared or production data are always approved.

## Dependencies on previous phases
Phases 05, 06.
