# Phase 04 — Non-Functional Requirements

## Objective
Define the quality attributes the solution must satisfy: performance,
security, scalability, availability, compliance, maintainability,
observability.

## Required inputs
- Approved FRS from Phase 03.
- Constraints from `project-config.md` (regulatory, scale targets).

## Responsible agent
Requirements Engineer Agent, with input from Security Architect Agent.

## Activities
1. Derive measurable NFRs (e.g., response time, throughput, uptime,
   data-retention, encryption requirements) from the project's actual
   constraints — never from a generic template value.
2. Identify compliance or regulatory NFRs explicitly, with source.
3. Identify NFRs that conflict with each other (e.g., strict latency vs.
   strong consistency) and flag for architectural trade-off in Phase 05.
4. Walk every category in `templates/nfr.md` (performance, security,
   scalability, availability, compliance, observability,
   maintainability) explicitly — if the project genuinely has no
   requirement in a category, record it as "not applicable" with a one-
   line reason, rather than leaving it out silently. A category with no
   entry and no stated reason is treated as an incomplete NFR phase, not
   as "nothing to say."

## Expected deliverables
- `nfr.md` (from `templates/nfr.md`), each item measurable and traceable
  to a business or regulatory driver.

## Validation criteria
- Every NFR is measurable (a number or a testable condition), not a vague
  adjective like "fast" or "secure".
- Conflicting NFRs are listed with the trade-off explicit, not silently
  decided.

## Entry criteria
- Phase 03 exit criteria met.

## Exit criteria
- NFR document approved by the human owner.

## Human approval required
Yes.

## Dependencies on previous phases
Phase 01 (constraints), Phase 03 (FRS).
