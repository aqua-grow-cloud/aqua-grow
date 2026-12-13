# Requirements Engineering Process

This expands Phases 01-04 with the mechanics the phase files assume but
don't spell out: how to find stakeholders, how to run discovery, how to
write user journeys/use cases, and exactly how confirmed requirements,
assumptions, proposed solutions, open questions, out-of-scope items and
conflicts are told apart and kept apart.

## 1. Stakeholder identification

Done in Phase 01, owned by the Product Owner Agent.

1. Start from whoever made the initiating request — they are a
   stakeholder, not necessarily *the* stakeholder.
2. Ask explicitly: who uses this, who pays for it, who operates it, who
   is accountable if it fails, who must approve its release (compliance,
   security, legal if applicable). Each answer is a stakeholder entry,
   even if the same person holds two roles.
3. Record a stakeholder register: name/role, interest, decision authority
   (can approve BRD items? NFRs? release?), and preferred contact path.
   This lives in `config/project-context.md` under a "Stakeholders"
   section — add one if the project needs it; don't invent a new file
   for a one-table list.
4. If a decision-maker for a required approval (e.g., security sign-off)
   isn't identified, that is an open question blocking Phase 01 exit, not
   a gap to discover later at Phase 12.

## 2. Business discovery technique

Owned by the Business Analyst Agent, Phase 02.

- Ask about outcomes before solutions: "what should be true once this
  works" rather than "what should we build." A proposed solution
  volunteered by a stakeholder still goes in BRD section 3 (Proposed
  solutions), not section 1, until the underlying business need behind
  it is captured too.
- Ask about the negative case: what would make this a failure even if it
  technically works (anti-goals). These go in the BRD as constraints or
  out-of-scope items, whichever fits.
- Ask about today: what currently happens, what's been tried, why it
  doesn't work now. For a non-greenfield project this is required, not
  optional — the BRD must describe the as-is before the to-be.
- Distinguish a business rule ("sub-tenants never see root HR data")
  from a business goal ("protect sensitive payroll information") — both
  go in the BRD, tagged as rule vs. goal, because rules constrain design
  directly while goals leave room for different designs.

## 3. User journeys and use cases

- **BRD-level user journeys** (Phase 02): a business-level narrative of
  an actor achieving an outcome, without UI or system detail. One
  paragraph or a short numbered list is enough.
- **FRS-level use cases** (Phase 03, `templates/frs.md`): actor,
  preconditions, main flow, alternate/error flows, acceptance criteria.
  A use case must be concrete enough that the Test Engineer Agent can
  write a test from the acceptance criteria alone, without re-reading the
  BRD.
- A use case with no alternate/error flow listed is treated as
  incomplete, not "happy path is enough" — error handling is a
  requirement, not an implementation afterthought (see `AGENTS.md`'s
  global-error-handling rule for how this plays out at implementation
  time in this repo).

## 4. Keeping categories apart (the core discipline)

Every statement captured during discovery or elaboration is sorted into
exactly one of these, both in the BRD and the FRS:

| Category | Definition | Can it be built against? |
|---|---|---|
| Confirmed requirement | A stakeholder with decision authority said this, or confirmed it when proposed back to them | Yes |
| Assumption | Not yet confirmed by someone with decision authority | No — must be confirmed or moved to "open question" first |
| Proposed solution | A specific implementation idea, as opposed to the need behind it | Only after being traced back to a confirmed requirement |
| Open question | Something whose answer changes what gets built, and no one with authority has answered it yet | No |
| Out of scope | Explicitly excluded, with a reason | No (and no one should build it "just in case") |
| Conflicting requirement | Two confirmed statements that can't both hold | No — escalate, don't silently pick one |

**The rule that must never be broken:** an agent never moves an item from
assumption to confirmed on its own judgement, no matter how reasonable
the assumption seems. It goes to the human owner (or the stakeholder with
decision authority) as an open question first.

## 5. Constraints, assumptions, risks — where each lives

- **Constraints** (regulatory, budget, timeline, existing-system limits):
  `project-config.md`, sourced in Phase 01, refined in Phase 04 for
  anything that becomes a measurable NFR.
- **Assumptions**: BRD/FRS section "Assumptions", never silently resolved
  (see above).
- **Risks**: BRD section 7 at the business level; carried forward and
  refined with technical risk in Phase 05 ADRs and Phase 12 security/
  performance findings. A risk is not closed by time passing — it is
  closed by an explicit mitigation outcome or an accepted-risk decision
  recorded in `traceability/decision-log.md`.

## 6. Traceability enforcement specifics (extends `traceability-guide.md`)

- Every BRD item gets an ID the moment it is written down as a candidate
  item, even while still in the "Assumption" or "Open question" section —
  so that when it moves to "Confirmed," its ID and history survive
  unchanged.
- The Requirements Engineer Agent must refuse to create an FRS item with
  no BRD ID to trace to; if elaboration surfaces a functional need the
  BRD never covered, that is reported as a BRD gap and taken back to the
  Business Analyst Agent, not patched directly into the FRS.
- At Phase 03 exit, the orchestrator checks that every BRD item marked
  "Confirmed" has at least one FRS item tracing to it, or an explicit
  note that it's a non-functional/business-only requirement with no
  functional elaboration needed (e.g., a policy statement).

## 7. Review cadence

- The BRD and FRS are not one-time documents. Any change after approval
  goes through the same classification discipline (new item starts as
  assumption/open question unless a decision-maker states it directly)
  and is logged in the decision log as a scope change if it affects
  already-approved downstream work (architecture, backlog, or code).
