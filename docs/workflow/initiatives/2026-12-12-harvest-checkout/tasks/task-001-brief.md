# Task Brief — STORY-001: Add `fish_stock_balances` table with backfill

- **Story/requirement:** STORY-001 (`09-delivery-plan.md`), traces to
  ADR-002 (revised, `05-architecture.md`), FRS-001/002, NFR-006.
- **Architecture/design references:** `07-data-model.md` (table shape,
  constraints, backfill strategy), `06-technical-design.md` (Liquibase
  section).
- **Scope:** create the `fish_stock_balances` table via a new Liquibase
  changeset with a backfill from existing `fish_stock_events`, plus the
  JPA entity and a repository with a finder and the atomic conditional
  deduct query the later over-harvest guard (STORY-004) will use. Does
  **not** include: wiring this into any existing stock-event write path
  (STORY-002), the read endpoint (STORY-003), or the harvest guard itself
  (STORY-004).
- **Existing code touched/read:** `FeedStockRepository`/`FeedStock`
  (reused pattern for the conditional-update query),
  `fish_stock_events` table shape (changeset 17), `db.changelog-master.xml`,
  `application-test.properties` (confirms tests use H2 +
  `ddl-auto=create-drop`, Liquibase disabled in tests — so the entity
  mapping, not the changeset SQL, is what repository tests exercise).
- **Implementation plan:**
  1. Add Liquibase changeset `26-add-fish-stock-balances.xml`: create
     table (id, pond_id, fish_type_id, tenant_id, balance), unique
     constraint on (pond_id, fish_type_id, tenant_id), CHECK
     (balance >= 0), backfill `INSERT ... SELECT` from
     `fish_stock_events` grouped by (pond_id, fish_type_id, tenant_id)
     summing `quantity_delta`. Register it in `db.changelog-master.xml`.
  2. Add `model/FishStockBalance.java` (entity, `TenantOwned`,
     `@Filter(tenantFilter)`, `TenantGuardListener`, matching the
     project's existing entity conventions).
  3. Add `repository/FishStockBalanceRepository.java`: a finder
     (`findByTenantIdAndPondIdAndFishTypeId`) and a `@Modifying`
     conditional `deductBalance` query mirroring
     `FeedStockRepository.deductStock`.
- **Tests to write first:**
  1. `deductBalance_withSufficientBalance_returnsOneAndDeducts`
  2. `deductBalance_withInsufficientBalance_returnsZero`
  3. `deductBalance_withWrongTenant_returnsZero`
  4. `findByTenantIdAndPondIdAndFishTypeId_returnsExpectedRow`
- **Risks/dependencies:** none — first story in the chain.
- **Definition of done:** changeset registered, entity + repository
  compile, all four tests pass, no existing test regresses.
