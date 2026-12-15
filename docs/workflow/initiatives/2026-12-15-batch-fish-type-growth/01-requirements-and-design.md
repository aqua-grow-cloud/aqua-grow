# Growth analysis per batch and fish type

Initiative `2026-12-15-batch-fish-type-growth` | Status: built, awaiting owner review

Condensed form of phases 01-09 for a small change, as the owner accepts (see `2026-12-13-harvest-checkout-defaults`).

## Why (Product Owner)

User story: as a customer, I want to see the growth analysis for a fish type within a batch, so that closed batches
have no influence on the current batch analysis.

## What mixed data before (Discovery)

- `GET /api/sample-logs/pivot/by-date` and the dashboard pivot group every sample of the farm by date and fish type,
  across all batches, closed ones included.
- `GET /api/sample-logs/batch/{id}/growth-rate`, `weight-trend`, `latest` are per batch but mix fish types.
- Batch detail page shows only a batch-wide ABW. No growth figures per fish type.

Those endpoints are left unchanged (other screens use them, see "Left as they are").

## Requirements (Business Analyst)

| ID | Requirement | Acceptance |
|---|---|---|
| R1 | Growth is shown for one batch and one fish type | Batch detail page has a card with a fish type selector. Only fish types stocked in that batch are offered |
| R2 | Samples of other batches never feed the figures | A closed batch with samples of the same fish type does not change the active batch's figures (tests) |
| R3 | Figures per fish type | Average weight over time, growth in g/day between weighings, latest average weight, number of samples |
| R4 | Same-day entries are one weighing | Per day: mean of the entries' averages and the count-weighted average. Growth uses the weighted average |
| R5 | Compare two batch and fish type pairs | Sample Logs page, tab "Batch & Fish Type Comparison": pick batch and fish type for each side; summary per side and one chart |
| R6 | Compare at the same stage of the cycle | Chart x axis defaults to relative sampling progress = days since batch start / total cycle days x 100, so day 10 of a 50-day cycle and day 40 of a 200-day cycle both sit at 20%. Toggle options: days since batch start (stocking date, comparable across batches) and days since first weighing |
| R7 | Growth Analysis tab can filter by batch and fish type | Two clearable selects above the Date x Species table. With a batch chosen only its samples are used and only its fish types are offered |

## Design (Software Architect)

- API: new `GET /api/sample-logs/batch/{batchId}/fish-type/{fishTypeId}/growth` returning `BatchFishTypeGrowth`
  (new DTO, additive). `SampleService.getGrowthForBatchFishType` loads `findByBatchIdAndFishTypeId` (tenant filter
  applies through the entity filter), fails with `BusinessException` for an unknown batch, and drops any row of another
  batch or fish type again before calculating.
- Calculation in the API so the frontend only renders. Entry average = `averageWeight`, else total weight / count.
  Weighted average = Σ(entry average x count) / Σ count. Growth between weighings = change in weighted average over
  the days between. Overall growth = first to latest weighing. Entries with no usable weight are ignored.
- Frontend: `BatchFishTypeGrowthCard.vue` on `BatchDetailPage.vue`, one query per batch and fish type via
  `sampleLogService.useGetGrowthByBatchFishType` (hand-written, not generated).
- Batch status needs no handling: scoping by batch id is what keeps closed batches out. Viewing a closed batch shows
  that batch's own figures.

- Comparison tab (`BatchFishTypeComparison.vue`, frontend only): each side calls the same endpoint with its own batch
  and fish type, so the two sides never share samples. Choosing a batch clears that side's fish type. No API change.

- Cycle length is the planned one: `estimatedHarvestDate` minus `stockingDate` of the batch. A batch without both dates, or with a
  non-positive length, has no curve in progress mode and a warning names the side. Weighings before stocking are dropped. Progress can
  exceed 100% for an overrunning batch. Frontend only, no API change.

- Growth Analysis filters: `GET /api/sample-logs/pivot/by-date` gains optional `batchId` and `fishTypeId` query parameters
  (additive; without them the response is as before). `SampleService.getPivotByDate(batchId, fishTypeId)` picks the scoped
  repository query, new `findByFishTypeId` for a fish type alone.

## Decisions

- Surface chosen from the code, not asked: the page already is per batch, the API endpoint keeps the exclusion
  testable on the server. Table, no chart, to keep the change small.

## Left as they are

- The farm-wide pivot and the dashboard ABW curves still mix fish types, or all batches, by design (comparison views).
