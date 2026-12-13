# Data Modelling — Harvest Checkout for Prod-Operator Role

Initiative: `2026-12-12-harvest-checkout` | Version: 1 | Date: 2026-12-12

## New entity: `fish_stock_balances`

Denormalized running balance per pond/fish-type/tenant, the
authoritative source for "available count" (FRS-001, FRS-002) and the
atomic guard for over-harvest (ADR-002 revised). Mirrors the existing
`FeedStock.currentStock` pattern.

| Column | Type | Notes |
|---|---|---|
| `id` | UUID (PK) | Generated, consistent with other entities |
| `pond_id` | varchar, not null | |
| `fish_type_id` | varchar, not null | |
| `tenant_id` | varchar, not null | `@Filter(tenantFilter)`, consistent with every other entity |
| `balance` | integer, not null, default 0 | Live count; decremented on harvest/mortality/transfer-out, incremented on seed/transfer-in |

**Constraints:**
- `UNIQUE (pond_id, fish_type_id, tenant_id)` — one balance row per
  pond/fish-type/tenant.
- `CHECK (balance >= 0)` — defense in depth; the application-level
  conditional update should already prevent this, but a DB constraint
  catches any code path that bypasses the shared update method.

## Entity relationships (no change to existing entities)

```
Pond ──1:N── FishSeed (stocking records, unchanged)
Pond ──1:N── FishStockEvent (ledger, unchanged)
Pond ──1:1 per fish type── fish_stock_balances (NEW — derived/cached from FishStockEvent)
HarvestLog ──1:1── FishStockEvent (via referenceId, unchanged)
Batch ──1:N── HarvestLog, FishSeed, FishStockEvent (unchanged)
```

`fish_stock_balances` is a derived cache, not a new source of truth — the
event ledger remains authoritative for history; the balance table exists
purely so "what's available right now" is an O(1) read/atomic update
instead of an aggregation.

## Migration strategy

New Liquibase changeset `26-add-fish-stock-balances.xml`, registered in
`db.changelog-master.xml`, containing:

1. `createTable` for `fish_stock_balances` with the columns/constraints
   above.
2. A backfill step: for every distinct `(pond_id, fish_type_id,
   tenant_id)` combination present in `fish_stock_events`, insert a row
   with `balance = SUM(quantity_delta)` (floored at 0 defensively, though
   existing data should never go negative if stock events have been
   recorded correctly).
3. No existing changeset is modified, per the project's hard rule.

**Isolation model:** unchanged — tenant isolation via `tenant_id` +
Hibernate `@Filter`, same as every other entity in this system.

**Retention:** no new retention requirement — `fish_stock_balances` rows
live as long as their pond/fish-type/tenant combination is relevant;
they are not independently archived or purged (same lifecycle as the
`FishStockEvent` rows they're derived from).

## Risk carried from Phase 05 (unchanged, now data-modelling's concern too)

The "every `FishStockEvent`-writing code path must also update the
balance in the same transaction, via one shared method" consequence from
ADR-002 means Phase 09 planning must include a task per existing
stock-event write path (seeding, mortality, sampling-removal, transfers),
not just the new harvest code — flagging again here so it isn't lost
between Phase 05/06 and Phase 09 backlog planning.
