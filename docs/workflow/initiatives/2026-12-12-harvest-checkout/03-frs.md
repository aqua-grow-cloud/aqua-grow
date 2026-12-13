# Functional Requirements Specification — Harvest Checkout for Prod-Operator Role

Initiative: `2026-12-12-harvest-checkout` | Version: 1 | Date: 2026-12-12

## Functional requirements

| ID | Requirement | Traces to BRD ID | Status |
|---|---|---|---|
| FRS-001 | Checkout screen lists the farm's ponds; selecting one shows that pond's fish types with currently active stock (derived from `FishSeed` status = Active, grouped by `fishTypeId`). | BRD-001 | Confirmed |
| FRS-002 | Selecting a fish type shows its current available count in that pond (active seed count minus already-harvested count for that type/batch). | BRD-001, BRD-004 | Confirmed |
| FRS-003 | Entry form captures: count, total weight, basic rate, commission rate (optional), buyer (free text), date, and an "is this the final harvest for this batch" toggle, separate from the primary submit control. | BRD-001, BRD-005, BRD-007 | Confirmed |
| FRS-004 | Before submission, a preview shows the computed average weight, final rate, discount weight, actual weight, commission and revenue (same calculation as `HarvestService.validateAndRecalculateHarvest`, unchanged). | BRD-001 | Confirmed |
| FRS-005 | Submission is rejected, with a clear error naming the available count, if the entered count exceeds the pond/fish-type's current active count. | BRD-004 | Confirmed |
| FRS-006 | Marking final harvest requires a distinct confirmation step naming the consequences (pond freed, seeds marked harvested) before it takes effect — not bundled into the same tap as the main submit. | BRD-005 | Confirmed |
| FRS-007 | The `harvester` role can call harvest-log read/create/update/delete endpoints and the pond/batch/fish-type read endpoints the checkout flow needs; it cannot call feed-stock, employee, salary, supplier, or admin-only endpoints. | BRD-006, BRD-010 | Confirmed |
| FRS-008 | A user holding `harvester` can edit or delete a harvest log belonging to their own tenant (existing tenant-match check extended to allow this role, not just implicit any authenticated user). Pond and fish type are not editable fields (see UC-002). | BRD-008 | Confirmed |
| FRS-009 | Deleting a harvest log also deletes/reverses the `FishStockEvent` it created (matched by `referenceId`), except where blocked per FRS-010. | BRD-009 | Confirmed |
| FRS-010 | If the harvest log being deleted or edited (isFinal: true->false) was a final harvest, and the affected pond is no longer assigned to the batch that harvest closed, the operation is blocked entirely with an actionable error — no partial delete/edit. If the pond is still on the same batch, the seed/pond closure is reversed. | BRD-009 | Confirmed |
| FRS-011 | No approval/draft stage exists — create, edit and delete all take effect immediately for a user with the right role/tenant, per BRD-003. | BRD-003 | Confirmed |

## Use cases

### UC-001: Record a harvest (checkout)
- **Actor(s):** User holding `harvester` role.
- **Preconditions:** Pond has at least one fish type with active stock > 0.
- **Main flow:**
  1. Operator opens checkout, selects a pond.
  2. Screen shows active fish types in that pond with available counts.
  3. Operator selects a fish type, enters count, total weight, basic rate, optional commission rate, buyer, date.
  4. System computes and shows average weight, final rate, discount weight, actual weight, commission, revenue.
  5. Operator reviews, optionally marks "final harvest for this batch" via its own confirmation step.
  6. Operator confirms; system creates the `HarvestLog`, the `FishStockEvent`, and — if marked final — runs `handleFinalHarvest`.
- **Alternate/error flows:**
  - Count exceeds available stock → reject with error naming the actual available count (FRS-005); no record created.
  - Required field missing/invalid (count/weight/rate ≤ 0) → reject, matching existing `validateAndRecalculateHarvest` checks.
- **Acceptance criteria:**
  1. Submitting within available stock creates exactly one `HarvestLog` and one `FishStockEvent`.
  2. Submitting over available stock creates nothing and shows the available count in the error.
  3. Marking final harvest requires a separate, explicit step from the main submit and only then triggers batch closure.

### UC-002: Edit a harvest log
- **Actor(s):** User holding `harvester` role, same tenant as the log.
- **Preconditions:** Harvest log exists in the operator's tenant.
- **Main flow:** Operator opens an existing log, changes editable fields
  (count, total weight, basic rate, commission rate, buyer, date,
  `isFinal`) — pond and fish type are **not** editable; changing either
  requires delete-and-recreate instead. System re-validates and
  recalculates (existing `updateHarvestLog` behaviour), saves.
- **isFinal toggle behaviour:**
  - `false` -> `true`: runs `handleFinalHarvest` the same as a create
    would (marks seeds harvested, clears pond assignment if no active
    seeds remain).
  - `true` -> `false`: reverses that closure (marks seeds active again,
    restores the pond's `currentBatchId`) **only if the pond has not
    since been assigned to a different batch**. If it has, block the
    edit with an error telling the operator the pond has moved on and
    this must be corrected manually — same pattern as OQ-004's delete
    behaviour, applied here for consistency.
- **Acceptance criteria:**
  1. Editing pond or fish type is rejected/not offered by the UI.
  2. Editing non-final-toggle fields re-runs the same recalculation as
     create, with no side effect on seed/pond state.
  3. Flipping `isFinal` true->false restores prior seed/pond state when
     the pond is still on the same batch; it is blocked with an
     actionable error when the pond has already moved to a different
     batch.

### UC-003: Delete a harvest log (with correction)
- **Actor(s):** User holding `harvester` role, same tenant as the log.
- **Preconditions:** Harvest log exists in the operator's tenant.
- **Main flow:**
  1. Operator requests delete.
  2. System checks: if the log was a final harvest, is the affected
     pond still assigned to the same batch this harvest closed?
     - If **yes** (or the log was never final): proceed — delete the
       `HarvestLog`, delete the matching `FishStockEvent` (by
       `referenceId`), and reverse the seed/pond state exactly as the
       true->false edit case does.
     - If **no** (pond has since been reassigned to a different batch):
       **block the delete** with an error telling the operator the pond
       has moved on and this needs manual correction — nothing is
       deleted.
- **Acceptance criteria:**
  1. Deleting a non-final (or still-consistent final) harvest removes
     both the `HarvestLog` and its `FishStockEvent`, and reverses any
     seed/pond closure it caused.
  2. Deleting a final harvest whose pond has since been reassigned is
     blocked entirely (no partial delete), with an error identifying the
     conflict.

## Open questions

None outstanding — OQ-003 and OQ-004 were answered and folded into
UC-002/UC-003 above.

## Out of scope

Same as BRD section 5 — no change.

## Conflicting requirements

None identified.
