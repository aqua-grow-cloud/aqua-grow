# Governance

Expands the gate catalogue with the validation procedure, failure
handling, and escalation rights that make the gates enforceable rather
than a checklist taken on faith.

## 1. Validation procedure per gate

For each phase, "evidence exists" is not enough — the Orchestrator (or
the approving agent/human) must perform this check before marking the
gate passed:

| Phase | Validation procedure |
|---|---|
| 01 Discovery | Read the charter against the original stakeholder request; confirm every constraint cites its source or is flagged as assumption. |
| 02 Business requirements | Cross-check every BRD item has an ID and a category (confirmed/assumption/etc.); confirm no conflicting pair is left unresolved. |
| 03 Functional requirements | For each FRS item, confirm its BRD ID exists and that ID is "Confirmed"; confirm acceptance criteria are specific enough to test from directly. |
| 04 NFRs | For each NFR, confirm it states a number or a testable condition — reject adjectives without a metric. |
| 05 Solution architecture | For each ADR, confirm the FRS/NFR trace exists and the ADR scope checklist (`architecture-and-design-process.md` §4) is filled in. |
| 06 Technical design | Confirm each component design maps to an architecture component and introduces no technology absent from an approved ADR. |
| 07 Data modelling | Confirm every entity maps to a requirement/design component; confirm the migration approach matches the project's existing tooling. |
| 08 API/integration design | Confirm every endpoint maps to an FRS item and states its auth requirement; confirm the contract is marked frozen before Phase 09 consumes it. |
| 09 Delivery planning | Run the detection rules in `delivery-planning-process.md` §6 mechanically across the whole backlog, not sampled. |
| 10 Implementation | Re-run the task's full validation command and compare output to what the task report claims; spot-check scope by diffing the change against the task brief; confirm `git branch --show-current` is the initiative's dedicated branch, not the trunk. |
| 11 Testing & QA | Confirm every acceptance criterion in scope has a test result recorded this cycle (not a historical pass); confirm defect severities are justified. |
| 12 Security & performance | Confirm measured numbers exist for every NFR with a target in scope; confirm scan/test tooling was actually invoked (check command output, not a summary claim). |
| 13 Release & deployment | Confirm rollback steps are written and, where feasible, dry-run before the release proceeds. |
| 14 Operations | Confirm every incident in the period has a linked retro entry with a disposition (fixed/follow-up/accepted-risk). |

## 2. Pass / failure / remediation

- **Pass**: validation procedure completed, no required evidence missing,
  no critical/high item open.
- **Failure**: any required evidence missing, or the validation procedure
  surfaces a discrepancy (e.g., claimed test output doesn't match actual
  re-run output).
- **Remediation**: the owning agent (per `agents/responsibility-matrix.md`)
  fixes the gap and resubmits; the gate is re-run in full, not just on the
  changed part, unless the change is trivially isolated and the approver
  agrees.
- Record every failed gate attempt in `quality-gate-report.md`, even if
  the next attempt passes — a pattern of repeated failures on the same
  phase is itself a signal worth the human owner seeing.

## 3. Approval authority

Default authority is listed per phase in `gate-catalogue.md`. Two
standing rules:

- Authority can be delegated downward (human owner → Technical Lead
  Agent for routine items) only where `project-config.md` says so
  explicitly; it is never assumed.
- Authority can never be delegated upward implicitly — an agent cannot
  grant itself approval authority it wasn't given because the human owner
  is unavailable; it waits or escalates, it doesn't proceed.

## 4. Agents may challenge and must report inconsistencies

Every agent, not only the Orchestrator, has standing to:

- **Challenge a decision** it believes is wrong — by stating the specific
  concern and its basis (a requirement, an NFR, a test result), not a
  vague objection. A challenge pauses progress on the contested item
  until the human owner responds; it does not block unrelated work.
- **Report an inconsistency** it discovers, even outside its own phase
  (e.g., a Development Agent noticing the data model doesn't match the
  approved ERD) — reported to the Orchestrator, which routes it to the
  owning agent rather than letting the discoverer silently patch around
  it.
- Agents are expected to do this; silence in the face of a known
  inconsistency is itself a governance failure, not neutral behaviour.

## 5. Exceptions

A failed gate blocks every phase depending on it, with exactly one way
around it: the human owner records an explicit, time-boxed exception in
`traceability/decision-log.md` — what failed, why proceeding is
acceptable now, and the date it's revisited. An exception that is never
revisited by its date is itself escalated at the next phase-status
review (`config/project-context.md`).

## 6. Approver unavailability

If the approver named for a gate is unavailable past the SLA recorded in
`project-config.md`'s "Approval SLA / escalation path," the Orchestrator
escalates to the named backup approver rather than waiting indefinitely
or letting any agent self-approve. While waiting:

- Work that does **not** require that specific approval continues
  normally (e.g., a different epic's Phase 10 implementation, or Phase 11
  testing on already-approved scope).
- Work that depends on the blocked approval pauses and is recorded as
  blocked in `config/project-context.md`, not quietly skipped or assumed
  approved.
- No project-config entry for an SLA is itself treated as "SLA not yet
  defined" — a gap to raise at Phase 01, not an invitation to wait
  forever or proceed without approval.

## 7. Things that are never acceptable, with no exception process

Restated from `phases/00-orchestrator.md` because no exception can waive
them — they are process integrity, not a risk trade-off:

- Fabricating or paraphrasing a test/build result instead of running it.
- Silently modifying an already-approved deliverable.
- Implementing beyond a task's approved scope without reporting it.
- Introducing an architectural change during implementation without
  routing it back through Phase 05/06 approval.
