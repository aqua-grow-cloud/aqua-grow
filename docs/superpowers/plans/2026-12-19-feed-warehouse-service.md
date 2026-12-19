# Feed Warehouse Service Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A warehouse service and UI that issue feed to independent farm businesses against revocable tokens.

**Architecture:** New `warehouse/` Spring Boot service with its own schema in the shared PostgreSQL, and a new
`warehouse-ui/` Vue app. `api` draws from it over HTTP when a company is switched on, and keeps today's local stock
otherwise.

**Tech Stack:** Java 21, Spring Boot 4.2, JPA, Liquibase, PostgreSQL 15, Testcontainers, Vue 3, Vuetify, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-19-feed-warehouse-service-design.md`

## Global Constraints

- All rules in `AGENTS.md` apply: tenant filter on every entity, no try/catch in controllers, new changesets only.
- One branch from `origin/main` and one pull request per part (A to E). Never merge.
- Java package `com.aquagrow.warehouse`; schema `warehouse`; service port `8092`.
- Weight is `BigDecimal`, `numeric(14,3)`, in kg. Price per kg is `numeric(12,2)`.
- Role `warehouse-admin` for the operator; role `warehouse-system` for `api`'s own service login.
- Company id = `parent_tenant_id`, or `tenant_id` when there is no parent. Account id = `tenant_id`.
- Headers: `Idempotency-Key` (keys kept 90 days), `X-Feed-Token`.
- Stock writes are tested on real PostgreSQL (`@PostgresTest`, copied from `api/src/test/java/com/aquagrow/api/support/`).
- Every task runs the cycle: write the tests, see them fail, implement, see them pass, commit.

## Review Focus

1. A farm logs feed just after midnight local time: the date is "today" in `warehouse.time-zone`, not UTC (Task 7).
2. Daily maximum 120 kg, two 80 kg draws arrive together: exactly one is issued (Task 7).
3. The warehouse stops answering after it issued but before `api` saved the log: no feed stays issued (Task 11).
4. A feed log is edited to a different date or feed type near the daily maximum: one atomic replace (Tasks 7, 11).
5. `Grower 3mm` and `grower 3mm ` are one feed type, not two stock rows (Task 3).

## Decisions this plan adds to the spec

- `api` needs its own service login (`warehouse-system`) so it can undo a draw or close access when no user is
  signed in. It may only do those things, never draw.
- A warehouse feed type name is compared trimmed and case-insensitively.
- The operator enrols a company by entering its tenant id and name.
- `api` stores the feed token in a server-side column that is never serialized.
- A company can be `SUSPENDED`, which puts it back on its own local stock.

---

# Part A: Warehouse service, stock and procurement

### Task 1: Module, schema and caller identity

**Files:**
- Modify: `settings.gradle` (add `'warehouse'`)
- Create: `warehouse/build.gradle` (same dependencies as `api/build.gradle`, without opencsv)
- Create: `warehouse/src/main/resources/application.properties`, `db/changelog/db.changelog-master.xml`,
  `db/changelog/changesets/01-schema.xml`
- Create: `warehouse/src/main/java/com/aquagrow/warehouse/WarehouseApplication.java`,
  `config/SecurityConfig.java`, `security/{Caller,CallerContext,CallerFilter,TenantGuard,TenantGuardListener,TenantAspect,OperatorScope}.java`,
  `exception/{BusinessException,GlobalExceptionHandler}.java`
- Test: `warehouse/src/test/java/com/aquagrow/warehouse/security/{CallerFilterTest,TenantGuardTest}.java`

**Interfaces (produces):**
- `record Caller(String accountId, String companyId, String companyName, boolean operator, boolean system)`
- `CallerContext.get(): Caller`
- `<T> T OperatorScope.call(Supplier<T> work)`: inside it the tenant filter is off and the guard permits any owner.
  Only operator controllers and the draw, return and system services use it.
- `String warehouse.operator-tenant-id`, the `tenantId` of operator records.

Liquibase keeps its own bookkeeping in `public` under `warehouse_databasechangelog` and
`warehouse_databasechangeloglock`; changeset 01 creates schema `warehouse`; Hibernate `default_schema=warehouse`.

- [ ] Tests:
```java
assertThat(callerFor(claims("tenant_id", "b1", "parent_tenant_id", "p1")).companyId()).isEqualTo("p1");
assertThat(callerFor(claims("tenant_id", "t1")).companyId()).isEqualTo("t1");
mvc.perform(get("/api/me").with(jwtWithoutTenant())).andExpect(status().isForbidden());
assertThatThrownBy(() -> TenantGuard.checkLoad(recordOf("c2"))).isInstanceOf(TenantIsolationException.class); // caller c1
OperatorScope.call(() -> { TenantGuard.checkLoad(recordOf("c2")); return null; });                          // allowed
mvc.perform(get("/api/operator/companies").with(companyUser())).andExpect(status().isForbidden());
```
- [ ] Implement. `/api/operator/**` requires `warehouse-admin`, `/api/system/**` requires `warehouse-system`, the
  rest requires a tenant claim. Actuator rules as in `api`'s `SecurityConfig`.
- [ ] Run `./gradlew :warehouse:test`; expect PASS. Commit.

### Task 2: Companies

**Files:** Create `model/Company.java`, `repository/CompanyRepository.java`, `service/CompanyService.java`,
`controller/{OperatorCompanyController,MeController}.java`, changeset `02-companies.xml`; test `CompanyServiceTest`.

**Interfaces (produces):**
- `enum CompanyStatus { ENROLLED, ACTIVE, SUSPENDED }` (`ACTIVE` = switched on)
- `Company enrol(String companyId, String name)`, `Company switchOn(String companyId)`, `Company suspend(String companyId)`
- `Company requireEnrolled()`: the caller's company, `ENROLLED` or `ACTIVE`, else `BusinessException`
- `GET /api/me` returns `{ "status": "NOT_ENROLLED" | "ENROLLED" | "ACTIVE" | "SUSPENDED" }`

- [ ] Tests: enrolling twice throws; `requireEnrolled()` throws for unknown and `SUSPENDED` companies;
  `/api/me` returns `NOT_ENROLLED` for an unknown company.
- [ ] Implement, run, commit.

### Task 3: Stock, history and prices

**Files:** Create `model/{StockItem,StockMovement,CompanyPrice}.java`, repositories,
`service/StockService.java`, `controller/OperatorStockController.java`, changeset `03-stock.xml`; test `StockServiceTest`.

**Interfaces (produces):**
- `StockItem { String id; String feedType; String feedKey; BigDecimal onHandKg; BigDecimal sellingPrice; BigDecimal threshold; }`,
  `feedKey = feedType.trim().toLowerCase(Locale.ROOT)`, unique
- `StockItem lockByFeedType(String feedType)` (`PESSIMISTIC_WRITE`)
- `StockItem receive(String feedType, BigDecimal kg, String orderId)` (creates the item if missing)
- `StockItem adjust(String feedType, BigDecimal deltaKg, String reason)`
- `BigDecimal priceFor(String companyId, String feedType)`: company price, else selling price
- `void move(StockItem item, BigDecimal deltaKg, MovementType type, String reference)`; the only writer of `onHandKg`

- [ ] Tests:
```java
service.receive("Grower 3mm", kg(100), "o1"); service.receive("grower 3mm ", kg(50), "o2");
assertThat(items.findAll()).singleElement().extracting(StockItem::getOnHandKg).isEqualTo(kg(150));
assertThatThrownBy(() -> service.adjust("Grower 3mm", kg(-151), "count")).isInstanceOf(BusinessException.class);
assertThatThrownBy(() -> service.adjust("Grower 3mm", kg(-1), " ")).isInstanceOf(BusinessException.class);
assertThat(movements.findAll()).hasSize(2);
```
- [ ] Implement, run, commit.

### Task 4: Suppliers and purchase orders

**Files:** Create `model/{Supplier,PurchaseOrder,OrderStatus,PaymentStatus}.java`, repositories,
`service/{PurchaseOrderService,OrderMessageService}.java`, `controller/{OperatorSupplierController,OperatorOrderController}.java`,
changeset `04-procurement.xml`; test `PurchaseOrderServiceTest`.

**Interfaces:** consumes `StockService.receive`. Fields follow `api`'s `Supplier` and `FeedOrder`, plus
`PurchaseOrder.pricePerKg` (nullable only for copied orders). The message text follows `api`'s `WhatsAppMessageService`.

- [ ] Tests: receiving twice adds stock once; receiving a `CANCELLED` order throws; cancelling a `RECEIVED` order
  throws; receiving a new feed type creates the stock item; an order without a positive quantity or price throws.
- [ ] Implement (status changes are conditional updates, as `api`'s `markReceived`), run, commit.
- [ ] Open the Part A pull request.

---

# Part B: Access, draws and reservations

### Task 5: Idempotency

**Files:** Create `idempotency/{IdempotencyRecord,IdempotencyRepository,IdempotencyService}.java`, changeset
`05-idempotency.xml`; test `IdempotencyServiceTest`.

**Interfaces (produces):**
`<T> T execute(String companyId, String key, Object body, Class<T> type, Supplier<T> action)`

In one transaction: `INSERT ... ON CONFLICT DO NOTHING` on unique `(tenant_id, idem_key)` first, so a concurrent
twin waits for the winner's commit. Inserted: run `action`, store its JSON. Not inserted: compare the SHA-256 of
the body, then return the stored response. A thrown action rolls the row back. A scheduled job deletes rows older
than 90 days.

- [ ] Tests: same key and body runs the action once and returns equal results; same key, other body throws; two
  threads with one key run it once; after a thrown action the same key runs again; a blank key throws; two
  companies may use the same key.
- [ ] Implement, run, commit.

### Task 6: Access requests and tokens

**Files:** Create `model/{FeedAccess,AccessStatus}.java`, repository, `service/AccessService.java`,
`controller/{AccessController,OperatorAccessController}.java`, changeset `06-access.xml`; test `AccessServiceTest`.

**Interfaces (produces):**
- `enum AccessStatus { PENDING, APPROVED, REJECTED, REVOKED, CLOSED }`; "Expired" is `APPROVED` past `validTo`
- `record AccessRequest(String batchId, String batchName, List<String> pondNames, List<String> feedTypes, BigDecimal expectedKgPerDay, LocalDate validFrom, LocalDate validTo)`
- `POST /api/access-requests`, `GET /api/access-requests/mine`, `POST /api/access-requests/{id}/token` → `{ "token": "..." }`,
  `POST /api/access-requests/{id}/close`
- `POST /api/operator/access-requests/{id}/approve` `{ feedTypes, maxKgPerDay, validFrom, validTo }`, `/reject`, `/revoke`
- `FeedAccess requireUsable(String accessId, String token)`: row locked; checks company, account, status, token
- Token: 32 `SecureRandom` bytes, base64url; only its SHA-256 hex is stored

- [ ] Tests:
```java
var a = approved("batch-1"); String t1 = service.collectToken(a.id()); String t2 = service.collectToken(a.id());
assertThatThrownBy(() -> service.requireUsable(a.id(), t1)).hasMessageContaining("not valid");
assertThat(service.requireUsable(a.id(), t2).getId()).isEqualTo(a.id());
service.revoke(a.id());
assertThatThrownBy(() -> service.requireUsable(a.id(), t2)).hasMessageContaining("revoked");
```
  Also: a second open request for the same account and batch throws; `REJECTED`, `REVOKED`, `CLOSED` cannot be
  approved; approval cannot widen feed types, kg or dates beyond the request; another account of the same company
  cannot collect or use the token; an unenrolled company cannot request.
- [ ] Implement, run, commit.

### Task 7: Reservations, draws and returns

**Files:** Create `model/{Reservation,FeedIssue}.java`, repositories,
`service/{ReservationService,DrawService}.java`, `controller/{DrawController,AvailabilityController,OperatorReservationController,SystemController}.java`,
changeset `07-issues.xml`; test `DrawServiceTest`, `ReservationServiceTest`.

**Interfaces (produces):**
- `record DrawRequest(String accessId, String feedType, List<Line> lines, List<String> replacesIssueIds)`,
  `record Line(LocalDate feedingDate, BigDecimal kg)`
- `record DrawResult(List<Issued> issues)`, `record Issued(String issueId, LocalDate feedingDate, BigDecimal kg, BigDecimal pricePerKg)`
- `POST /api/draws` (both headers), `POST /api/draws/{issueId}/returns` `{ kg }` (key only, no token)
- `POST /api/system/draws/cancel` `{ companyId, key }` → the issues made under that key, after returning them; an
  unused key is recorded as used so a late request is refused
- `POST /api/system/access/{id}/close`
- `GET /api/availability` → `[{ feedType, availableKg }]`
- `void setReservation(String companyId, String feedType, BigDecimal kg)`
- `BigDecimal available(String companyId, StockItem item)` = own reservation + on hand − all reservations

Order of work, one transaction: lock the access row, then the stock item(s) sorted by `feedKey`; undo
`replacesIssueIds`; check all lines; issue. `FeedIssue.fromReservedKg` records the reserved part, so a return puts
it back there first-reserved, last-returned.

- [ ] Tests (stock 100 kg, c1 reserves 60):
```java
assertThat(available("c1")).isEqualTo(kg(100));
assertThat(available("c2")).isEqualTo(kg(40));
assertThatThrownBy(() -> drawAs("c2", kg(41))).hasMessageContaining("Not enough");
assertThatThrownBy(() -> reservations.setReservation("c2", "Grower", kg(41))).isInstanceOf(BusinessException.class);
var r = drawAs("c1", kg(80));                       // 60 reserved + 20 shared
returnKg(r.issues().get(0).issueId(), kg(30));      // 20 to shared, 10 to the reservation
assertThat(reservation("c1")).isEqualTo(kg(10));
assertThatThrownBy(() -> returnKg(r.issues().get(0).issueId(), kg(51))).isInstanceOf(BusinessException.class);
```
  Also: with max 120, two concurrent 80 kg draws give one issue; a bulk draw with one bad line issues nothing;
  a feed type outside the approval, a date outside `validFrom..validTo`, or after today in `warehouse.time-zone`
  is refused (fix the clock at 00:30 local); replacing a 100 kg issue with 110 kg under max 120 succeeds; an
  adjustment taking stock below total reservations is refused; a draw after `system/draws/cancel` of its key is
  refused.
- [ ] Add the reservation check to `StockService.adjust`. Implement, run, commit.

### Task 8: Usage report

**Files:** Create `service/UsageService.java`, `controller/{UsageController,OperatorUsageController}.java`; test `UsageServiceTest`.

**Interfaces (produces):**
- `record UsageRow(String companyId, String companyName, String batchId, String batchName, YearMonth month, String feedType, BigDecimal netKg)`
- `GET /api/operator/usage?from=2026-01&to=2026-12&feedType=`, `GET /api/usage/mine` (same shape, own company)

- [ ] Tests: net of returns; grouped by feeding date, not issue date; `mine` never includes another company.
- [ ] Implement as one grouped query, run, commit. Open the Part B pull request.

---

# Part C: Warehouse UI

### Task 9: App shell and screens

**Files:** Create `warehouse-ui/` with the toolchain and versions of `frontend/package.json` (no orval, echarts,
uuid): `src/{main.ts,App.vue,router/index.ts}`, `src/plugins/keycloak.ts` (client id `aqua-grow-warehouse`),
`src/api/{client.ts,types.ts}` (`VITE_WAREHOUSE_URL`), and
`src/features/{usage,access,stock,orders,suppliers,companies}/`, each with `<Feature>Page.vue` and `api/`.
`usage/pivot.ts` holds the pivot.

**Interfaces:**
- `pivotUsage(rows: UsageRow[], months: string[]): { companies: CompanyRow[]; totals: number[]; grandTotal: number }`,
  `CompanyRow = { companyId: string; name: string; byMonth: number[]; total: number; batches: BatchRow[] }`
- Writes send `Idempotency-Key: crypto.randomUUID()`, made once when a dialog opens, so a double click repeats it.

Screens match the agreed mockups: usage (home) with feed type filter and expandable batches; requests with
approve, reject, revoke; stock with reservation bars and history; orders and suppliers as `frontend`'s pages;
companies with enrol, switch on, suspend. Users without `warehouse-admin` see "You don't have access to the warehouse."

- [ ] Tests: `pivotUsage` fills missing months with 0 and totals correctly; batches nest under their company; the
  access page shows approve only for `PENDING` and revoke only for `APPROVED`; a double click on approve sends one key.
- [ ] Implement, run `npm test -- --run && npm run build` in `warehouse-ui`; expect both to pass. Commit.
- [ ] Add a `warehouse-ui` CI job copied from `frontend` without `api:generate`. Open the Part C pull request.

---

# Part D: Aqua Grow integration

### Task 10: Warehouse client, company status and access

**Files:** In `api`: create `warehouse/{WarehouseClient,WarehouseProperties,CompanyFeedStatusService}.java`,
`model/{FeedAccessLink,FeedCompanyStatus}.java`, repositories, `service/FeedAccessService.java`,
`controller/FeedAccessController.java`, changeset `27-warehouse-access.xml`; modify `application.properties`.

**Interfaces (produces):**
- `boolean CompanyFeedStatusService.isSwitchedOn()`: `GET /api/me`, cached 60 s in the table; unreachable = last
  known value; never seen = false
- `WarehouseClient`: one method per warehouse endpoint; user calls forward the bearer token, `system` calls use
  client credentials; 3 s connect and 10 s read timeout; a refusal becomes `BusinessException` with its message
- `GET /api/feed-access`, `POST /api/feed-access` `{ batchId, feedTypes, expectedKgPerDay, validFrom, validTo }`
- `String tokenFor(String batchId)`: the stored token, collecting it on first use after approval
- When every seed of a batch is `Harvested` or `Completed`, mark the link for closing; a scheduled job calls
  `system/access/{id}/close` until it succeeds

- [ ] Tests: unreachable warehouse keeps the cached status; the token never appears in any JSON response; batch
  and pond names are read from `api`'s own records, not the request; harvesting the last seed closes the access;
  a failing close does not fail the harvest and is retried.
- [ ] Implement, run `./gradlew :api:test`, commit.

### Task 11: Feeding through the warehouse

**Files:** Create `model/{FeedDraw,FeedLogIssue}.java`, repositories, `service/{WarehouseFeedingService,FeedDrawRecovery}.java`,
changeset `28-warehouse-draws.xml`; modify `service/FeedService.java`, `controller/{FeedLogController,FeedStockController,FeedOrderController,SupplierController}.java`.

**Interfaces:**
- Consumes `isSwitchedOn()`, `tokenFor(batchId)`, `DrawRequest`.
- `FeedLogController` create, bulk, update and delete take an optional `Idempotency-Key`; absent = generated.
- `FeedService` branches once: not switched on = today's code unchanged.
- `FeedDraw { String idemKey; DrawState state; String resultLogIds; }`, `DrawState { PENDING, DONE, UNDONE }`
- `FeedLogIssue(feedLogId, issueId, kg)`: a log can have several issues

Draw: commit a `PENDING` row; call the warehouse; in a second transaction lock the row, require `PENDING`, save
the logs and issue links, mark `DONE`. `FeedDrawRecovery` takes `PENDING` rows older than 5 minutes, locks them,
calls `system/draws/cancel`, marks `UNDONE`. A retry with a `DONE` key returns the saved logs.

Edit: less feed, same date and type = return; anything else = draw with `replacesIssueIds`. Delete = return every
issue. Logs with no issue link are edited locally and move no warehouse stock. Local stock, order and supplier
writes are refused for a switched-on company.

- [ ] Tests (`@PostgresTest`, `WarehouseClient` mocked): a warehouse refusal saves no log; warehouse down saves no
  log and says so; a failed log save is undone by recovery; a repeated key draws once; editing 40 to 30 kg returns
  10; changing the date sends `replacesIssueIds`; delete returns all issues; a company that is not switched on
  still deducts local stock (existing tests pass unchanged); a sub-account draws as itself, not its parent.
- [ ] Implement, run `./gradlew :api:test`, commit.

### Task 12: Aqua Grow screens and MCP

**Files:** Modify `frontend/src/features/batches/BatchDetailPage.vue`,
`frontend/src/features/operations/components/{FeedLogForm,FeedStockAlertsWidget}.vue`, `frontend/src/App.vue`;
create `frontend/src/features/batches/{components/FeedAccessCard.vue,api/feedAccess.ts}`; in `mcp` modify
`client/{AquaGrowApiClient,FarmDataClient}.java`, `service/{FeedingWriteMcpService,FeedMcpService}.java`.

**Interfaces:** `GET /api/feed-access` also returns `switchedOn: boolean` and `availability: [{ feedType, availableKg }]`,
which drive both apps. It also returns `enrolled: boolean`: an enrolled company sees the access card, so it can get
tokens before it is switched on. `bulkFeed(BulkFeedLogRequest request, String idempotencyKey)`, keyed by the preview token.

- [ ] Tests: enrolled shows the access card; switched on also hides Feed Stock, Feed Orders and Suppliers; a refusal message
  appears on the feeding form; a double submit reuses one key; `confirm_feeding` sends the preview token as key;
  `preview_feeding` is BLOCKED without approved access.
- [ ] Implement, run `./gradlew :mcp:test` and `cd frontend && npm test -- --run && npm run build`, commit.
- [ ] Open the Part D pull request, describing the API changes.

---

# Part E: Deployment and move

### Task 13: Build, data copy and runbook

**Files:** Modify `.github/workflows/ci.yml` (add `warehouse` to the backend matrix, its path filter and the image
matrix with port 8092) and `publish.yml`; create `scripts/warehouse-copy.sql`,
`docs/superpowers/plans/warehouse-rollout.md`.

- [ ] `warehouse-copy.sql` copies the operator tenant's suppliers, feed orders and feed stock into `warehouse.*`,
  taking `-v operator=<tenant id>`, stops if any copied stock row has a unit other than kg, and is safe to run twice. Test it on a Testcontainers database: two runs give
  the same row counts.
- [ ] The runbook lists, in order: deployment repository changes (service, UI hosting, database user); Keycloak
  clients `aqua-grow-warehouse` and the `api` service client, and both roles; run the copy; enrol; approve running
  batches; switch on; how to switch a company back (`suspend`, local stock resumes as last recorded).
- [ ] `SUSPENDED` must read as not switched on in `CompanyFeedStatusService`; add that test.
- [ ] Run `./gradlew build`; expect BUILD SUCCESSFUL. Commit and open the Part E pull request.

**Order:** A, B, then C and D in either order, then E. Until E, nothing changes for any farm.
