# Phase 12 — Security and Performance Validation

## Objective
Verify the implementation against the NFRs and security requirements
defined in Phase 04, with actual measurement, not assumption.

## Required inputs
- Implemented stories (Phase 10), NFRs (Phase 04), architecture/security
  design (Phase 05).

## Responsible agent
Security Architect Agent (security), Technical Lead/Development Agent
(performance), coordinated by the Orchestrator.

## Activities
1. Run security checks relevant to the project (dependency
   vulnerabilities, authn/authz checks, data-isolation checks such as
   multi-tenant boundary tests, secrets handling).
2. Run performance checks against the NFR targets (load, latency,
   resource usage) relevant to the scope delivered.
3. Record findings with severity and a link to the NFR or security
   requirement violated.

## Expected deliverables
- Security validation report.
- Performance validation report, with actual measured numbers against
  NFR targets.

## Validation criteria
- Every NFR with a measurable target has a corresponding measured result
  in this phase's report.
- No critical/high security finding is open at phase exit.

## Entry criteria
- Implementation exists for the scope being validated.

## Exit criteria
- Reports produced; no open critical/high findings, or an explicit,
  human-approved exception recorded in the decision log.

## Human approval required
Yes, for accepting any exception to a failed security or performance
check.

## Dependencies on previous phases
Phases 04, 05, 10.
