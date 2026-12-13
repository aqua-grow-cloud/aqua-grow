# API and Integration Design — Harvest Checkout for Prod-Operator Role

Initiative: `2026-12-12-harvest-checkout` | Version: 1 | Date: 2026-12-12

## API contract

| Method | Path | Change | Auth | Traces to |
|---|---|---|---|---|
| GET | `/api/ponds/{pondId}/available-fish-stock` | **New.** Returns `[{ fishTypeId, fishTypeName, availableCount }]` read from `fish_stock_balances`. | Any authenticated tenant user (incl. `harvester`), tenant-scoped as usual | FRS-001, FRS-002 |
| POST | `/api/harvest-logs` | **Behavior change**, same shape. Adds the atomic balance-decrement guard; rejects with 400 + `BusinessException`-shaped body naming the available count on over-harvest. | Any authenticated tenant user (incl. `harvester`) | FRS-005 |
| PUT | `/api/harvest-logs/{id}` | **Behavior change**, same shape. Rejects (400) if `pondId`/`fishTypeId` differ from the existing record. `isFinal` toggle now runs/reverses batch-closure logic; `true -> false` on a pond reassigned to a different batch is rejected (400) with an actionable message. | Any authenticated tenant user (incl. `harvester`) | FRS-008, FRS-010, UC-002 |
| DELETE | `/api/harvest-logs/{id}` | **Behavior change**, same shape (no body). Now also deletes the matching `FishStockEvent` and reverses balance/seed/pond state if applicable; blocked (400) if the pond has moved to a different batch since a final harvest. | Any authenticated tenant user (incl. `harvester`) | FRS-009, FRS-010, UC-003 |
| * | `/api/feed-stock/**`, `/api/employees/**`, `/api/salary-payments/**`, `/api/suppliers/**` | **No shape change.** New authorization rule: denied (403) when the request's authorities are exactly `{ROLE_harvester}` and nothing else. | Unchanged for any other role combination | FRS-007, ADR-001 |

No endpoint's request/response *shape* changes — only new behavior and
new error cases on existing shapes, plus one new read endpoint. The
OpenAPI spec still needs regenerating (`scripts/export-openapi.sh` →
`frontend/openapi.json` → `npm run api:generate`) once the new endpoint
and updated error cases are implemented, per this repo's existing API
contract workflow (`aqua-grow/AGENTS.md`).

## Error response shape (reused, unchanged)

All new failure cases use the existing `ErrorResponse.businessError(message)`
→ 400 shape already returned by `BusinessException`. No new error DTO,
per Phase 06's maintainability decision.

Error messages must be specific enough to act on (FRS-005, FRS-010):
- Over-harvest: `"Requested count (<n>) exceeds available stock (<available>) for this fish type in this pond."`
- Immutable fields: `"Pond and fish type cannot be changed on an existing harvest log."`
- State conflict (edit or delete): `"Cannot modify: pond has been reassigned to a different batch since this harvest closed it. Correct this manually."`

## Sequence: harvest checkout (happy path)

```
Operator -> Frontend: select pond
Frontend -> API: GET /api/ponds/{pondId}/available-fish-stock
API -> Frontend: [{fishTypeId, fishTypeName, availableCount}, ...]
Operator -> Frontend: select fish type, enter count/weight/rate/buyer
Frontend -> Frontend: compute preview (client-side mirror of existing calc, for display only)
Operator -> Frontend: confirm
Frontend -> API: POST /api/harvest-logs {...}
API -> API: validateAndRecalculateHarvest (unchanged)
API -> API: UPDATE fish_stock_balances ... WHERE balance >= :count
API -> API: save HarvestLog, create FishStockEvent
API -> Frontend: 200 + saved HarvestLog (authoritative computed values)
Frontend -> Operator: show confirmation
```

## Sequence: harvest checkout (over-harvest rejected)

```
... same up to confirm ...
Frontend -> API: POST /api/harvest-logs {count: 500, ...}
API -> API: UPDATE fish_stock_balances ... WHERE balance >= 500  -> 0 rows affected
API -> API: read current balance, throw BusinessException("Requested count (500) exceeds available stock (120)...")
API -> Frontend: 400 + ErrorResponse
Frontend -> Operator: show error inline, nothing submitted
```

## Sequence: delete harvest log (state-conflict blocked)

```
Operator -> Frontend: request delete on a final-harvest log
Frontend -> API: DELETE /api/harvest-logs/{id}
API -> API: load log; isFinal == true -> compare pond.currentBatchId to log.batchId
API -> API: mismatch (pond already reassigned) -> throw BusinessException("Cannot modify: pond has been reassigned...")
API -> Frontend: 400 + ErrorResponse; nothing deleted
Frontend -> Operator: show error, log still present
```

## Integration notes

- No external system integration — everything stays within `api/` and
  `frontend/`, consistent with Phase 05's context diagram (no new
  external actors).
- `mcp/`'s existing harvest-related tools (if any call these endpoints)
  are unaffected in shape; only new behavior/error cases apply equally
  to MCP-originated calls, since authorization and the balance guard are
  enforced at the API layer regardless of caller.
