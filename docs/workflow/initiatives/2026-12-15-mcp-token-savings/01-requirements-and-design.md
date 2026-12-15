# MCP: fewer tokens per question

Initiative `2026-12-15-mcp-token-savings` | Status: built; the owner chose items 1-4 of the list below on 2026-12-15

Condensed form of phases 01-09 for a change inside `mcp/` only (the owner's decision, as in the harvest checkout
initiative).

## Why

One session spent about 4,000 tokens reading the 40 sample logs of a batch, and about 8,000 on 14 calls (a preview and
a confirm each) to log seven weighings. Most of it was UUIDs, `tenantId`, empty fields and repeated instructions.

## Requirements

| ID | Requirement | Acceptance |
|---|---|---|
| R1 | Several weighings are logged with one preview and one confirm | 7 weighings: `preview_samples` once, `confirm_samples` once; each weighing is a separate sample log |
| R2 | Sample, feed and water-quality logs come back without ids, tenant or empty fields, with fish type and batch as names | No `tenantId`, `*Id` or zero length in the output; fish type shows as `RC` |
| R3 | The same lists accept `fromDate`, `toDate`, `limit` (newest N) and, for samples, `fishType` | A limited answer says how many rows exist and how many are shown |
| R4 | `summarize_samples` returns count, mean, standard deviation, minimum and maximum per fish type and date | The seven RC weighings of 2026-12-15 give a mean of 199.5 g and an SD of 22.8 g |

## Design

- Read tools return `LogViews` rows instead of the API's records. Without `limit` they return every row, as before, so
  the analysis prompts that total feed or compare samples keep working.
- `summarize_samples` reports the spread of the per-entry averages. It is not the spread of individual fish.
- `preview_samples` shares one batch, fish type and date between its entries; each entry has a count, a total weight
  and optional length and survival. `confirm_samples` saves them one by one through the API. If one fails, the rest are
  not saved and the answer says which were.
- Tool names are part of the contract with prompts: no tool is renamed or removed. Three are added (42 in total).

## Left for later

Harvest, fish-stock and expenditure lists, a compact `get_batch`, folding the `*_by_batch` tools into their base tools,
and shorter preview text for `preview_feeding`.
