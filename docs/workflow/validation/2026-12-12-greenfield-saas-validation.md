# Workflow Validation — Hypothetical Greenfield SaaS ("TaskFlow")

**Scope note:** this validates the *workflow*, not a real product. TaskFlow
(a hypothetical team task-management SaaS) is a throwaway scenario used
to exercise every phase, handoff and gate. Nothing about TaskFlow is
built; findings below corrected `docs/workflow/*`, never produced
TaskFlow code or docs.

## Simulation walkthrough (condensed)

1. **01 Discovery** — Charter: "TaskFlow, a SaaS for small teams to track
   work, multi-tenant, subscription billing." Stakeholders identified:
   founder (Product Owner authority), a design partner customer, a
   payments-compliance advisor. `project-config.md` filled: greenfield,
   Vue+Node hypothetically, Stripe billing, SOC2-aspirational.
2. **02-03 Requirements** — BRD/FRS drafted; "subscription billing" BRD
   item surfaced three FRS items (plans, metering, dunning). One
   stakeholder wanted "AI task suggestions" — captured as a proposed
   solution, not a confirmed requirement, until the founder confirmed the
   underlying need ("reduce time spent triaging backlog").
3. **04 NFRs** — Performance, availability, and compliance NFRs written.
   Observability and maintainability NFRs were *not* written — nobody
   on the hypothetical team raised them, so the agent simply didn't add
   them. → **Defect D1** (below).
4. **05-08 Architecture/design** — ADRs for multi-tenancy model, billing
   provider choice, API contract. Data architect and API designer
   disagreed on whether tenant ID lives in the JWT or a lookup table;
   Orchestrator caught the conflict and escalated rather than letting API
   design silently assume one. Good — matches intended behaviour.
5. **09 Delivery planning** — Backlog decomposition attempted
   epic-by-epic as architecture for later epics wasn't finalized yet
   (agile reality: architecture for "reporting" epic isn't designed until
   month 3). The phase's entry criteria read as "all of 05-08 approved,"
   which would block starting *any* implementation until the whole
   system's architecture is done — unrealistic for an incremental SaaS
   build. → **Defect D2**.
6. **10 Implementation** — Two independent agents, working the same week,
   each created a BRD-derived FRS item and both picked `FRS-014`. →
   **Defect D3** (ID collision — no allocation rule existed).
7. **11-12 Testing/security** — Ran as designed; defects logged, gate
   enforced correctly.
8. **13 Release** — Needed human approval; the (hypothetical) founder was
   unreachable for four days, no other phase could proceed because
   several gates in flight needed the same approver and there was no
   guidance on what to do while waiting. → **Defect D4**.
9. **14 Operations** — Retro produced three follow-up items, correctly
   fed back to Phase 01/02 of the next cycle. Decision log had one
   exception recorded during Phase 12 (a known lower-severity finding
   accepted for launch) with a revisit date — worked as designed.

## Verification against the checklist

| Check | Result |
|---|---|
| All phases have defined inputs/outputs | Pass |
| Agents have clear responsibilities | Pass |
| Handoffs preserve context | Pass (project-context.md carried status/assumptions across handoffs) |
| Deliverables consistent | Pass |
| Traceability works | Pass, except the ID-collision gap (D3) |
| Quality gates operate correctly | Pass, per `governance.md` validation procedures |
| Human approvals respected | Partial — respected, but no guidance for approver unavailability (D4) |
| No project-specific assumptions leak into global standards | Pass — illustrative repo examples are clearly marked "e.g." / named to this repo, not stated as universal rules |
| Incomplete requirements detected | Partial — BRD/FRS completeness was checked, but NFR *completeness across categories* was not (D1) |
| Conflicting agent recommendations escalated | Pass (step 4 above) |

## Defects found and fixes applied

- **D1 — NFR categories can be silently skipped.** Fixed: Phase 04 and
  `templates/nfr.md` now require every NFR category to be explicitly
  addressed or marked not-applicable with a reason, not just left out.
- **D2 — Phase 09 entry criteria assumed whole-system architecture
  upfront, blocking incremental delivery.** Fixed:
  `phases/00-orchestrator.md` and `phases/09-delivery-planning.md` now
  allow scoped/incremental architecture approval per epic, instead of
  requiring Phases 05-08 complete for the entire system before any
  planning starts.
- **D3 — No ID allocation rule, so IDs could collide across parallel
  agents.** Fixed: `traceability/traceability-guide.md` now specifies how
  IDs are allocated (single sequential counter per artifact type, checked
  out before use) to prevent collisions.
- **D4 — No guidance for an unavailable approver blocking multiple
  gates.** Fixed: `project-config.template.md` now has an "approval SLA /
  escalation path" field, and `quality-gates/governance.md` adds guidance
  for what proceeds (nothing requiring that approval) and what waits
  while an approver is unavailable.

## Outcome

Four findings, all workflow-level (not TaskFlow-level), all corrected in
the files listed above. Re-reading the corrected phase/gate/template
files against the same scenario resolves all four; no further critical
findings identified in this pass. This is a documentation-level
simulation, not an executed program — see `IMPLEMENTATION_REPORT.md` for
the honestly-stated limitation that this has not been run against a real
multi-agent execution.
