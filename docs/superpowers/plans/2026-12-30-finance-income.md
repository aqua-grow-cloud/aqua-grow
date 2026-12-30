# Income and the money dashboard in finance: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Finance shows what harvests sold for, records what buyers paid, and takes over the money dashboard; the farm app keeps no money pages.

**Architecture:** The farm keeps every harvest. Finance asks it for harvests through a small Java contract, handed over by `ModuleLauncher` once both run in the one process. Finance stores only payments, each on one harvest. The farm asks finance, through the same contract, before it deletes a harvest.

**Tech Stack:** Java 21, Spring Boot 4.2, Spring Modulith, Liquibase, PostgreSQL 15, Testcontainers; Vue 3, TypeScript, Vuetify, TanStack Query, Vitest, echarts 6 with vue-echarts 8.

**Spec:** `docs/superpowers/specs/2026-12-30-finance-income-design.md`

## Releases

One pull request per release, each from a fresh `origin/main`. A person merges and deploys.

| Release | Tasks | Going back |
|---|---|---|
| 1. Show | 1 to 5 | Previous version |
| 2. Pay | 6 to 9 | Previous version; recorded payments stay in the database |
| 3. Remove | 10 | Previous farm app |

## Global Constraints

- Money is rupees with two decimals. A harvest's value is its `revenue`, rounded half up; no value counts as 0.00.
- Finance's Java uses no farm code. Farm may use only `warehouse :: contract` and `finance :: contract`.
- **Ask the other module first.** Finance calls the farm, and the farm calls finance, before running any query of their own in that request and never inside a transaction. Open-in-view keeps a connection from the first query to the end of the request, so the other order lets two full pools wait for each other.
- Every query in a contract's implementation names the company. No company is bound on the other module's threads.
- Finance's changelog: `src/main/resources/finance/db/changelog/changesets/`, with `logicalFilePath="db/changelog/changesets/<file name>"`, registered in `db.changelog-master.xml`. No released changeset changes.
- Every write in finance takes an `Idempotency-Key`, as in `ExpenseController`.
- No existing endpoint changes shape. No `try/catch` in controllers. TypeScript strict, no `any`.
- The repository is public: test data and texts use invented names and amounts only.
- Protected files this plan may touch: one line in `.github/workflows/publish.yml` and one in `finance-ui/Dockerfile` (Task 3).

## Review Focus

1. A harvest is corrected below what was paid: it shows as overpaid, and lowers nobody else's debt (Task 7).
2. Two people pay the same harvest at once, or one of a ticked group was just paid: one wins, the other is told, and nothing of the group is saved (Task 6).
3. A harvest without a buyer, batch, value or date: listed as "No buyer name" and "No batch", and breaks no sorting or total (Tasks 2, 3).
4. The farm does not answer: Income says so and never shows zero; expenses keep working (Tasks 2, 4).
5. A harvest is deleted while a payment is being saved: To do shows the leftover payment, and it can be reversed (Tasks 7, 9).

---

## Release 1: Show

### Task 1: The farm hands its harvests to finance

**Files:**
- Create: `finance/contract/build.gradle` (copy of `warehouse/contract/build.gradle`, comment adapted)
- Create in `finance/contract/src/main/java/com/aquagrow/finance/contract/`: `package-info.java` (`@NamedInterface("contract")`), `HarvestSale.java`, `HarvestSales.java`, `HarvestSalesReceiver.java`
- Create: `api/src/main/java/com/aquagrow/api/finance/FarmHarvestSales.java`
- Modify: `settings.gradle` (`'finance:contract'`), `finance/build.gradle` and `api/build.gradle` (`implementation project(':finance:contract')`), `api/.../api/package-info.java`, `HarvestLogRepository.java`, `ModuleLauncher.java`, `AquaGrowApiApplication.java`, `AGENTS.md`
- Test: `api/src/test/java/com/aquagrow/api/finance/FarmHarvestSalesTest.java`, `ModuleLauncherTest.java`, `ModuleBoundariesTest.java`

**Interfaces, produced:**

```java
/** One harvest as finance sees it. Everything but the id and amount may be null. */
public record HarvestSale(String id, LocalDate date, String buyer, String batchId, String pondId, Double weightKg,
                          BigDecimal amount) {}

public interface HarvestSales {
    List<HarvestSale> of(String tenantId);
    Optional<HarvestSale> find(String tenantId, String harvestId);
}

/** Finance's side: takes the farm's harvests once the farm has started. */
public interface HarvestSalesReceiver { void connect(HarvestSales sales); }
```

`ModuleLauncher.connect(List<ConfigurableApplicationContext> modules, ConfigurableApplicationContext farm)`.

- [ ] **Step 1: Write the failing tests**
  - `FarmHarvestSalesTest`, a `@PostgresTest` that saves logs for `t1` and `t2` and binds no `TenantContext`:
    - `givesOnlyTheNamedCompanysHarvests`: `of("t1")` holds exactly t1's ids.
    - `anotherCompanysHarvestIsNotFound`: `find("t2", idOfT1)` is empty.
    - `theAmountIsTheRevenueToThePaisa`: revenue `100.005` gives `100.01`; revenue null gives `0.00`.
    - `leavesTheThreadWithoutACompany`: `TenantContext.getTenantId()` is null after a call; if it was `"x"` before, it is `"x"` after.
  - `ModuleLauncherTest.financeGetsTheFarmsHarvests`: a module with a `HarvestSalesReceiver` bean receives the farm's `HarvestSales` bean; a module without one is skipped.
  - `ModuleBoundariesTest`: `"api"` allows `List.of("warehouse :: contract", "finance :: contract")`.
- [ ] **Step 2: Run them**

  `./gradlew :api:test --tests "*FarmHarvestSalesTest" --tests "*ModuleLauncherTest" --tests "*ModuleBoundariesTest"`. Expected: does not compile, `HarvestSales` is missing.
- [ ] **Step 3: Implement**
  - `HarvestLogRepository`: `List<HarvestLog> findByTenantId(String tenantId)` and `Optional<HarvestLog> findByIdAndTenantId(String id, String tenantId)`.
  - `FarmHarvestSales implements HarvestSales`, a `@Component`: binds `TenantContext` to the given company for the call and restores what was there in `finally`. `weightKg` is `biomassWeight`. Amount: `BigDecimal.valueOf(revenue).setScale(2, RoundingMode.HALF_UP)`.
  - `ModuleLauncher.connect`: if farm has a `HarvestSales`, gives it to every module's `HarvestSalesReceiver`. `main` calls it with the context `farm.run(args)` returns.
  - `AGENTS.md`, "Backend modules": "Farm reaches the warehouse only through `warehouse/contract`, and finance only through `finance/contract`". Add: "Ask the other module before your own first query, never inside a transaction."
- [ ] **Step 4: Run them again.** Expected: PASS. Then `./gradlew :api:build :finance:build`. Expected: BUILD SUCCESSFUL, and `finance/build/libs` still holds exactly one jar.
- [ ] **Step 5: Commit** `"Let finance read the farm's harvests"`

### Task 2: Finance answers with sales

**Files:**
- Create in `finance/src/main/java/com/aquagrow/finance/`: `service/FarmSales.java`, `service/SaleReportService.java`, `controller/SaleController.java`, `exception/FarmUnavailableException.java`, `dto/SaleResponse.java`, `dto/SaleFilter.java`, `dto/SalePage.java`, `dto/SaleTotals.java`
- Modify: `exception/GlobalExceptionHandler.java`
- Test: `controller/SaleApiTest.java`, `service/SaleReportServiceTest.java`, `support/FakeHarvestSales.java`; `api/.../modules/CombinedStartTest.java`

**Interfaces:**
- Consumes: Task 1's contract.
- Produces:
  - `FarmSales implements HarvestSalesReceiver` with `List<HarvestSale> all()` and `HarvestSale require(String harvestId)`, both for `CallerContext.require().tenantId()`.
  - `SaleResponse(String id, LocalDate date, String buyer, String batchId, String pondId, Double weightKg, BigDecimal amount)`
  - `SaleFilter(LocalDate from, LocalDate to, String batchId, String buyer)`
  - `SaleTotals(BigDecimal sold)`; `SalePage(List<SaleResponse> items, long total, int page, int size, SaleTotals totals)`
  - `GET /api/sales?from&to&batchId&buyer&page&size`, `GET /api/sales/entries?from&to` (a list of `SaleResponse`)

- [ ] **Step 1: Write the failing tests**
  - `SaleApiTest`, laid out like `ExpenseApiTest`, with `FakeHarvestSales` connected to `FarmSales`:
    - `salesAreNewestFirstFilteredAndPaged`: three harvests; `size=2` gives two items, `total` 3 and `totals.sold` for all three. `buyer=ali` finds "Alimama Traders" whatever the case. `size=0`, `size=201` and `page=-1` give 400.
    - `aHarvestWithoutBuyerBatchValueOrDateIsListedLast`: status 200, amount 0, last in the list; left out when `from` or `to` is given.
    - `anotherCompanySeesNothing`: manager of `t2` and a branch of `t1` get `total` 0.
    - `anOperatorIsRefused`: 403.
    - `withoutTheFarmIncomeSaysSoAndExpensesWork`: no `HarvestSales` connected: `/api/sales` gives 503 with "Income cannot be read right now. Try again in a minute."; `/api/expenses` gives 200. The same 503 when the farm's call throws.
  - `CombinedStartTest.financeReadsTheFarmsHarvests`: with one row in `harvest_logs`, finance's `/api/sales` returns its id and value.
- [ ] **Step 2: Run** `./gradlew :finance:test --tests "*Sale*"`. Expected: does not compile.
- [ ] **Step 3: Implement**
  - `FarmSales` keeps the farm's object in an `AtomicReference`. Not connected, or a `RuntimeException` from the farm (logged): `FarmUnavailableException`. An unknown id: `NotFoundException`.
  - The handler maps `FarmUnavailableException` to 503 with `ErrorResponse.systemError(message)`.
  - `SaleReportService` is not transactional. It filters, sorts (date newest first, nulls last, then id) and adds in memory: a company has hundreds of harvests, not millions. Page limits as in `ExpenseReportService`.
- [ ] **Step 4: Run** `./gradlew :finance:test` and `./gradlew :api:test --tests "*CombinedStartTest"`. Expected: PASS.
- [ ] **Step 5: Commit** `"Answer with the farm's sales in finance"`

### Task 3: The Income page, and correcting a harvest

**Files:**
- Create in `finance-ui/src/features/income/`: `IncomePage.vue`, `api/salesApi.ts`, `components/SaleDetails.vue`, `IncomePage.test.ts`; `finance-ui/src/test/sales.ts`
- Modify: `finance-ui/src/api/types.ts`, `App.vue`, `router/index.ts`, `env.d.ts`, `Dockerfile`; `.github/workflows/publish.yml`
- Modify: `frontend/src/features/harvesting/HarvestPage.vue`, `components/HarvestEditDialog.vue`, and their tests

**Interfaces, produced:**
- `types.ts`: `Sale`, `SalePage`, `SaleTotals`, field for field as the Java records.
- `salesApi.ts`: `ALL_SALES = ['sales'] as const`, `SaleQuery`, `useSales(query: Ref<SaleQuery>, enabled?: Ref<boolean>)`, `useSaleEntries(period: Ref<Period>, enabled?: Ref<boolean>)`, `farmHarvestLink(id: string): string`.
- The farm app opens the edit form of a harvest at `/harvest?edit=<id>`.

- [ ] **Step 1: Write the failing tests**
  - `IncomePage.test.ts`:
    - shows date, buyer, batch name, weight and amount, and the total as "Sold";
    - "No buyer name" and "No batch" where they are missing;
    - filters send `from`, `to`, `batchId` and `buyer`, and go back to page 1;
    - a 503 shows the service's words and no "₹0";
    - a row's details link to `<farm app>/harvest?edit=h1`;
    - nowhere "Paid", "Owed" or "Unpaid" (release 1 only; Task 9 replaces this test).
  - `App.test.ts`: "Income" is in the menu after Overview, for main accounts and branches.
  - `HarvestEditDialog.test.ts`: a changed date and batch are sent; the batch field is disabled while the harvest is final.
  - `HarvestPage.test.ts`: `/harvest?edit=h1` opens that harvest's form, an unknown id opens nothing; the delete question contains "The fish go back into the pond's stock".
- [ ] **Step 2: Run** `npm test -- --run` in `finance-ui` and `frontend`. Expected: the new tests fail.
- [ ] **Step 3: Implement**
  - Route `/income`, icon `mdi-cash-plus`. Follow `ExpensesPage.vue`, narrow layout included. The dates filter is From and To; both start empty.
  - `farmHarvestLink` uses `VITE_FARM_APP_URL`, default `http://localhost:3000`. `finance-ui/Dockerfile`: `ARG VITE_FARM_APP_URL`. `publish.yml`, build args: `VITE_FARM_APP_URL=https://frontend.aqua-grow.cloud`.
  - `HarvestEditDialog`: Date (required) and Batch (the farm's batches), sent instead of `props.log`'s.
- [ ] **Step 4: Run** `npm test -- --run && npm run build` in both. Expected: PASS and a finished build.
- [ ] **Step 5: Commit** `"Show income in finance"`

### Task 4: The money dashboard and the balance per batch

**Files:**
- Create in `finance-ui/src/features/overview/`: `money.ts`, `money.test.ts`, `components/MoneyCharts.vue`
- Create in `finance-ui/src/features/reports/`: `components/BatchBalance.vue`, `BatchBalance.test.ts`
- Modify: `OverviewPage.vue` and its test, `ReportsPage.vue`, `api/types.ts` (`Batch.status: string`), `package.json` and its lock (`echarts` `^6.0.0`, `vue-echarts` `^8.0.1`)

**Interfaces, produced:**

```ts
export interface MonthMoney { month: string; sold: number; spent: number; net: number }
export interface BatchMoney { batchId: string | null; name: string; sold: number; spent: number; net: number }
export function moneyByMonth(sales: Sale[], expenses: Expense[], months: string[]): MonthMoney[]
export function moneyByBatch(sales: Sale[], expenses: Expense[], batches: Batch[]): BatchMoney[]
```

- [ ] **Step 1: Write the failing tests**
  - `money.test.ts`:
    - amounts land in the month of their date, months without any are 0, and dates outside the months are left out;
    - `0.1 + 0.2` gives `0.3`;
    - what has no batch, or a batch the farm no longer has, is one row "No batch", so the rows add up to all sales and all expenses;
    - rows with neither sales nor expenses are left out; the largest sold plus spent comes first.
  - `OverviewPage.test.ts`: a Sold card for the month. With sales answering 503 the charts' place says so with **Try again**, the Sold card shows "-", and the expense cards and To do still show.
  - `BatchBalance.test.ts`: rows and totals for spent, sold and net; an error instead of a table when either source fails.
- [ ] **Step 2: Run** `npm test -- --run` in `finance-ui`. Expected: the new tests fail.
- [ ] **Step 3: Implement**
  - `MoneyCharts.vue` holds both charts and is loaded with `defineAsyncComponent`, so other pages do not load echarts. Options, colours and the 3, 6, 12, 24 months choice (starting at 12) as in the farm's `MonthlyFinanceWidget.vue` and `BatchProfitabilityWidget.vue`. The batch chart takes batches whose status is `Completed`.
  - Data: `useSaleEntries` and `useEntries`, both without dates.
- [ ] **Step 4: Run** `npm test -- --run && npm run build`. Expected: PASS, and echarts in a chunk of its own.
- [ ] **Step 5: Commit** `"Show the money dashboard in finance"`

### Task 5: Check release 1

- [ ] **Step 1:** `./gradlew build`, and `npm test -- --run && npm run build` in `finance-ui` and `frontend`. Expected: all pass.
- [ ] **Step 2:** Run the combined `api` and both web apps against a local database with invented harvests. Look at Income, Overview and Reports on a wide and a narrow screen, and correct a harvest through the link.
- [ ] **Step 3:** Open a draft pull request. After its release, compare with the farm app, for each company: income total, sold and spent per month for 12 months, and each batch's balance. Every figure is equal to the sum of the harvests' `revenue`, each rounded to paise, or release 2 waits. The farm app adds before it rounds, and its monthly chart rounds each month to whole rupees, so it may differ by less than a rupee per month and by a few paise elsewhere. Keep the figures out of the repository.

---

## Release 2: Pay

### Task 6: Payments on a harvest

**Files:**
- Create: `08-sale-payments.xml` in finance's changesets; `model/SalePayment.java`, `repository/SalePaymentRepository.java`, `service/SalePaymentService.java`
- Modify: `db.changelog-master.xml`
- Test: `service/SalePaymentServiceTest.java` (`@PostgresTest`)

**Interfaces, produced:**

```java
// SalePaymentService, @Transactional. Callers read the harvests from FarmSales before calling it.
SalePayment pay(HarvestSale sale, NewPayment payment)          // ExpenseService.NewPayment
List<SalePayment> payInFull(List<HarvestSale> sales, PaymentMethod method, LocalDate date, // null: each harvest's own
                            BigDecimal expectedTotal)                          // the sum confirmed
SalePayment reverse(String paymentId, String reason)

// SalePaymentRepository
List<PaidSale> paidPerHarvest()                               // dto: record PaidSale(String harvestId, BigDecimal paid)
BigDecimal paidFor(String harvestId)
BigDecimal receivedBetween(LocalDate from, LocalDate to)
List<SalePayment> historyFor(String harvestId)                 // order as PaymentRepository.historyFor
List<SalePayment> findByReversalOfIsNullAndReversedByIdIsNull()
String holdHarvest(String name)                                // as ExpenseRepository.holdImport
```

- [ ] **Step 1: Write the failing tests**
  - `aHarvestIsPaidInParts`: 300.00 of 500.00, then 200.00; a further 1.00 is refused with "Nothing is owed for this harvest".
  - `noMoreThanIsOwed`: 500.01 of 500.00 is refused with "Only ₹500.00 is owed"; 0 and -1 with "The amount must be more than zero".
  - `moneyGivenBackAfterACorrection`: 500 paid, harvest now worth 400: -100 is accepted, -101 and 50 are refused.
  - `aPaymentMayBeBeforeTheHarvestButNotAfterToday`.
  - `twoPaymentsAtOnce`, with `Race`: two of 500 for 500.00; exactly one succeeds and `paidFor` is 500.00.
  - `payInFullSavesAllOrNone`: three harvests, the second already paid: refused with "One of these harvests was just paid. Refresh and try again.", and nothing is saved.
  - `payInFullUsesEachHarvestsOwnDate`; a harvest without a date is then refused with "A harvest has no date. Choose one date for all."
  - `atMostAHundredAtOnce`: 101, 0 or a repeated harvest is refused.
  - `twoGroupsInOppositeOrder`, with `Race`: groups (a, b) and (b, a) end without a deadlock, one succeeds.
  - `aReversalKeepsBothEntries` and `isReversedOnlyOnce`, as in `PaymentServiceTest`.
  - `anotherCompanysPaymentIsNotFound`.
- [ ] **Step 2: Run** `./gradlew :finance:test --tests "*SalePaymentServiceTest"`. Expected: does not compile.
- [ ] **Step 3: Implement**
  - Table `finance.sale_payments`: the columns of `payments`, with `harvest_id varchar(255) not null` for `expense_id`; index `ix_sale_payments_harvest (tenant_id, harvest_id)`; unique `uq_sale_payments_reversal_of (reversal_of)`; no foreign key to the harvest; rollback drops the table.
  - Entity guarded and filtered like `Payment`.
  - Each write first calls `holdHarvest("sale:" + tenantId + ":" + harvestId)`; `payInFull` in the order of the ids. The rules for amounts are those of `ExpenseService.pay`, with "owed" for "due" and "harvest" for "expense".
- [ ] **Step 4: Run** `./gradlew :finance:test`. Expected: PASS, `SchemaTest`, `ChangelogPathTest`, `EntitiesAreGuardedTest` and `FinanceDatabaseUserTest` included.
- [ ] **Step 5: Commit** `"Record payments on a harvest"`

### Task 7: Statuses, endpoints and To do

**Files:**
- Create: `model/SaleStatus.java`; `dto/`: `SaleDetail.java`, `SalePaymentResponse.java`, `PayInFullRequest.java`, `SaleSummary.java`, `SaleTodo.java`; `controller/SalePaymentController.java`
- Modify: `SaleResponse`, `SaleTotals`, `SaleFilter`, `SaleReportService`, `SaleController`
- Test: `SaleApiTest`, `SaleReportServiceTest`, `model/SaleStatusTest.java`

**Interfaces, produced:**
- `enum SaleStatus { UNPAID, PART_PAID, PAID, OVERPAID; static SaleStatus of(BigDecimal amount, BigDecimal paid) }`
- `SaleResponse` gains `BigDecimal paid, BigDecimal due, SaleStatus status`; `due` is amount less paid, negative if overpaid.
- `SaleTotals(sold, paid, owed)`, `owed` adding only what is above zero. `SaleFilter` gains `SaleStatus status` and `boolean open` (unpaid or part-paid).
- `SaleSummary(BigDecimal sold, BigDecimal received, BigDecimal owed)`: sold by harvest date and received by payment date within the period, owed for every date.
- `SaleTodo(int open, BigDecimal owed, List<SalePaymentResponse> withoutHarvest)`
- `SalePaymentResponse`: the fields of `PaymentResponse` and `harvestId`. `SaleDetail(SaleResponse sale, List<SalePaymentResponse> payments)`
- `PayInFullRequest(List<String> harvestIds, PaymentMethod method, LocalDate date, BigDecimal expectedTotal)`, date null for each harvest's own. `expectedTotal` is required, above zero, at most two decimals; when what is owed now adds up to something else: 400 "What is owed has changed. Refresh and try again.", nothing saved.

| Endpoint | Answers |
|---|---|
| `GET /api/sales?...&status&open` | `SalePage` |
| `GET /api/sales/summary?from&to` | `SaleSummary` |
| `GET /api/sales/to-do` | `SaleTodo` |
| `GET /api/sales/{id}` | `SaleDetail` |
| `POST /api/sales/{id}/payments` | `SaleDetail` |
| `POST /api/sales/payments` | `{"paid": <count>}` |
| `POST /api/sale-payments/{id}/reverse` | the harvest's `List<SalePaymentResponse>` wrapped as `{"payments": [...]}` |

- [ ] **Step 1: Write the failing tests**
  - `SaleStatusTest`: (500, 0) UNPAID; (500, 1) PART_PAID; (500, 500) PAID; (400, 500) OVERPAID; (0, 0) PAID.
  - `SaleApiTest`: pay in part, list with `status=PART_PAID`, pay the rest, reverse with a reason; the same key twice records once; an unknown harvest gives 404; another company can neither pay nor reverse.
  - `aCorrectedHarvestIsOverpaidAndHidesNobodysDebt`: harvest A paid 500 and now worth 400, harvest B owes 300: `totals.owed` is 300.
  - `receivedGoesByPaymentDate`: harvest in November paid in December: December has sold 0 and received 500.
  - `aPaymentWithoutItsHarvestIsInTheToDo`: remove the harvest from the fake: `withoutHarvest` has the payment, `summary.received` still counts it, no list or other total does, and it can be reversed, after which To do is empty.
  - `aRepeatAfterTheHarvestWentIsNotFound`: 404, and no second payment.
- [ ] **Step 2: Run** `./gradlew :finance:test --tests "*Sale*"`. Expected: fails.
- [ ] **Step 3: Implement.** Controllers read `FarmSales` first, then call `idempotency.execute(...)`. Every report reads `FarmSales` first, then `paidPerHarvest()`.
- [ ] **Step 4: Run** `./gradlew :finance:test`. Expected: PASS.
- [ ] **Step 5: Commit** `"Show what buyers owe"`

### Task 8: The farm keeps a harvest that has payments

**Files:**
- Create: `HarvestPayments.java` in `finance/contract`; `finance/.../service/StandingHarvestPayments.java`; `api/.../finance/HarvestPaymentCheck.java`
- Modify: `ModuleLauncher.handOver`, `HarvestLogController.deleteHarvestLog`, `SalePaymentRepository`
- Test: `StandingHarvestPaymentsTest` (`@PostgresTest`), `HarvestPaymentCheckTest`, `ModuleLauncherTest`, `CombinedStartTest`

**Interfaces, produced:**
- `interface HarvestPayments { boolean exist(String tenantId, String harvestId); }`: whether any payment stands.
- `HarvestPaymentCheck.requireNone(String harvestId)`, throwing farm's `BusinessException`.

- [ ] **Step 1: Write the failing tests**
  - `StandingHarvestPaymentsTest`, with no `Caller` bound: true for a payment, false once it is reversed, false for the same harvest id of another company.
  - `HarvestPaymentCheckTest`: with payments, "This harvest has payments in finance. Reverse them there first."; without payments, and without finance in the process, nothing happens. If finance's call fails: "Finance cannot be asked about payments right now. Try again in a minute.", and the harvest stays.
  - `CombinedStartTest.aPaidHarvestIsKept`: pay through finance, delete in farm gives 400 and the row is still there; reverse, delete gives 200 and the fish are back in the balance.
- [ ] **Step 2: Run** `./gradlew :finance:test :api:test --tests "*HarvestPayment*"`. Expected: does not compile.
- [ ] **Step 3: Implement.** `handOver` registers finance's bean in farm as `harvestPayments`, as it does `feedWarehouse`. The controller calls `requireNone(id)` and then the service, so finance is asked before farm's transaction. The query names the company: `existsByTenantIdAndHarvestIdAndReversalOfIsNullAndReversedByIdIsNull`.
- [ ] **Step 4: Run** `./gradlew build`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** `"Keep a harvest that has payments"`

### Task 9: Paying in the finance app

**Files:**
- Create in `finance-ui/src/features/income/components/`: `SalePaymentDialog.vue`, `PayInFullDialog.vue`, `SaleStatusChip.vue`
- Modify: `IncomePage.vue`, `SaleDetails.vue`, `salesApi.ts`, `types.ts`, `OverviewPage.vue`, `test/sales.ts`, and the tests

**Interfaces, consumed:** Task 7's endpoints. **Produced in `salesApi.ts`:** `useSale(id)`, `useSaleSummary(period)`, `useSaleTodo()`, `paySale(id)`, `payInFull`, `reverseSalePayment(id)`, `useRefreshSales()`.

- [ ] **Step 1: Write the failing tests**
  - Income: Sold, Paid and Owed cards; a status chip per row, "₹1,00,000 owed" when part-paid; `/income?open=true` starts with that filter and no dates.
  - Record payment: starts with what is owed; more than that shows "Only ₹… is owed" and sends nothing; for an overpaid harvest the title is "Record money given back" and the amount starts negative.
  - After no answer, reopening the dialog repeats the same key and body (as `PaymentDialog`).
  - Mark as paid in full: only harvests with money owed can be ticked; the dialog shows how many and the sum; "Each harvest's own date" sends `date: null`; a refusal keeps the ticks; changing a filter or page clears them; at most 100.
  - Reversal: needs a reason; both entries stay in the history.
  - Overview: Sold, Spent, Received and Owed by buyers; "1 harvest is not fully paid" and "3 harvests are not fully paid" link to `/income?open=true`; "A payment of ₹500 has lost its harvest" opens the reversal; if `/api/sales/to-do` fails, the page does not say "Nothing is waiting".
- [ ] **Step 2: Run** `npm test -- --run` in `finance-ui`. Expected: the new tests fail.
- [ ] **Step 3: Implement** with `WriteDialog`, `ReasonDialog`, `AmountField` and `useIdempotentWrite`. The month's expense amounts stay under the four cards.
- [ ] **Step 4: Run** `npm test -- --run && npm run build`. Expected: PASS.
- [ ] **Step 5: Look at it** in the browser on a wide and a narrow screen: a part payment, a reversal, a group, a refused deletion in the farm app.
- [ ] **Step 6: Commit** `"Record buyers' payments in finance"`, then a draft pull request.
- [ ] **Step 7: After its release**, the manager marks the old harvests: filter, tick, **Mark as paid in full** with each harvest's own date, leaving out what is still owed; then enters part payments. Check that Owed equals what the manager expects. Nobody else enters or changes these payments.

---

## Release 3: Remove

### Task 10: The farm app without money pages

**Files:**
- Modify: `frontend/src/App.vue`, `router/index.ts`, `features/operations/DashboardPage.vue`
- Test: `App.test.ts`, `router/index.test.ts`, `DashboardPage.test.ts`
- Modify: `docs/superpowers/plans/finance-rollout.md` (income is in finance)

**Interfaces, consumed:** `isFinanceOn()` and `financeAppLink(path)`.

- [ ] **Step 1: Write the failing tests**, with `test/financeOn.ts`:
  - finance on: "Finances" links to `<finance app>/income` in a new tab; the menu has no "Payroll"; `/finance` leads to finance's Income page and `/payroll` still to its Pay page; the dashboard has neither chart and asks finance for nothing; ponds, biomass, feed, FCR, survival, water, growth, timeline and pivots are still there;
  - finance off: menu, `/finance` and the dashboard are as before.
- [ ] **Step 2: Run** `npm test -- --run` in `frontend`. Expected: the finance-on tests fail.
- [ ] **Step 3: Implement.** `/finance` gets the same `beforeEnter` as `/payroll`. The Payroll menu item shows only when finance is off, so `App.vue` no longer needs its link to `/pay`. After a final harvest the Harvest page went to `/finance`; with finance on it stays, with an empty form. The money row on the dashboard shows only when finance is off, and the expenses query is not started when it is on.
- [ ] **Step 4: Run** `npm test -- --run && npm run build`. Expected: PASS.
- [ ] **Step 5: Commit** `"Leave money to finance in the farm app"`, then a draft pull request. After its release: old bookmarks of `/finance` and `/payroll`, the menu link and no Payroll item, and both branch logins see only their own income.
