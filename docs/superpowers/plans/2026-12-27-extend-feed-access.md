# Extend or Change Feed Access Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A farm can extend or raise a batch's feed access without feeding ever stopping, and can enter feeding for 3 days after access ends.

**Architecture:** The warehouse stores each change request in its own table and applies an approved one to the existing `feed_access` row, so the token stays the same. The farm API passes changes through and stores nothing. The farm app, warehouse app and MCP server read new fields on the access.

**Tech Stack:** Spring Boot 4.2, Java 21, PostgreSQL, Liquibase, Vue 3, TypeScript, Vuetify, TanStack Query, JUnit 5, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-27-extend-feed-access-design.md` ("rule N" below means its numbered rules)

## Global Constraints

- Work on `feature/extend-feed-access`, branched from `origin/main`. One pull request.
- Never edit an existing changeset. Every table and index says `schemaName="warehouse"`.
- Every entity has `tenantId`, `tenantFilter` and `TenantGuardListener`, as `FeedAccess` does.
- No try/catch in controllers; refuse with `BusinessException`. TypeScript strict, no `any`.
- Do not touch `.github/workflows/`, `docker/`, `build-logic/` or deployment configuration.
- Late entry: `warehouse.late-entry-days`, default 3. "Today" is the warehouse's (`Clock`, `warehouse.time-zone`).
- 1 bag = 40 kg. Bags are the default unit in the farm's change form. The API always carries kg.
- New fields read by another service, or replayed from a stored answer, are boxed (`Boolean`, not `boolean`): they may be missing. Missing means today's behaviour.
- Lock order: the access row first, then stock items.

## Review Focus

1. A stored answer from before the upgrade is replayed for a repeated request: it is returned, not a server error (Task 2).
2. "grower" asked when "Grower" is already approved: not a new feed type, and the approved spelling stays (Task 3).
3. The batch is closed while a change waits: the change is cancelled and leaves the operator's list (Task 3).
4. A maximum that is not a whole number of bags (210 kg) opens in the form and is sent back as exactly 210 when untouched (Task 6).
5. The operator approves a change the farm has just replaced: they see why, and the list refreshes (Task 7).

---

### Task 1: Late entry in the warehouse

**Files:**
- Create: `warehouse/src/main/java/com/aquagrow/warehouse/service/LateEntry.java`
- Modify: `AccessService.java` (same package), `warehouse/src/main/resources/application.properties`
- Test: `AccessServiceTest.java`, `DrawServiceTest.java`; add `LateEntry.class` to `@Import` there and in `UsageServiceTest.java`

**Interfaces:**
- Produces: `@Component LateEntry(@Value("${warehouse.late-entry-days:3}") int days)`, refusing a negative number at startup, with
  - `LocalDate lastDay(FeedAccess access)`: `validTo` plus the days, or null before approval
  - `boolean isDrawable(FeedAccess access, LocalDate today)`: approved, and `today` is not after `lastDay`

- [ ] **Step 1: Write the failing tests**

`DrawServiceTest` (its `TODAY` is 2026-12-20):

```java
@Test
void feedingWithinTheDatesCanBeEnteredForThreeDaysAfterTheEnd() {
    FeedAccess ended = approvedAccess(C1, "batch-late", TODAY.minusDays(10), TODAY);
    String token = as(C1, () -> accessService.collectToken(ended.getId()));

    clock.set(HALF_PAST_MIDNIGHT.plus(3, ChronoUnit.DAYS));
    assertThat(drawOn(ended, token, TODAY).issues()).hasSize(1);
    assertThatThrownBy(() -> drawOn(ended, token, TODAY.plusDays(1))).hasMessageContaining("outside this access");

    clock.set(HALF_PAST_MIDNIGHT.plus(4, ChronoUnit.DAYS));
    assertThatThrownBy(() -> drawOn(ended, token, TODAY)).hasMessageContaining("expired");
}

@Test
void aRevokedAccessTakesNoLateEntry() {
    FeedAccess ended = approvedAccess(C1, "batch-late", TODAY.minusDays(10), TODAY);
    String token = as(C1, () -> accessService.collectToken(ended.getId()));
    clock.set(HALF_PAST_MIDNIGHT.plus(1, ChronoUnit.DAYS));
    as(OPERATOR, () -> accessService.revoke(ended.getId()));
    assertThatThrownBy(() -> drawOn(ended, token, TODAY)).hasMessageContaining("revoked");
}
```

Add the helper `drawOn(FeedAccess access, String token, LocalDate date)`: 10 kg of Grower as `C1`.

In `AccessServiceTest`:
- `pendingOrExpiredAccessGivesNoToken`: end the access `today.minusDays(4)` instead of `minusDays(1)`.
- `aSecondOpenRequestForTheSameAccountAndBatchIsRefused`: with an access ended `today.minusDays(3)`, a new request is refused with "Extend the current access instead"; ended `today.minusDays(4)`, it is accepted.

- [ ] **Step 2: Run them and see them fail**

Run: `./gradlew :warehouse:test --tests '*AccessServiceTest' --tests '*DrawServiceTest'`
Expected: compile failure without `LateEntry`; with an empty one, the late draw fails with "This access has expired".

- [ ] **Step 3: Implement**

- `LateEntry` as above; add `warehouse.late-entry-days=${WAREHOUSE_LATE_ENTRY_DAYS:3}` with a comment to `application.properties`.
- `AccessService.requireApproved` refuses as expired only when `!lateEntry.isDrawable(access, today())`. This covers both drawing and collecting a token.
- `AccessService.request`: a pending access still refuses with today's message. An approved one that is drawable refuses with exactly "Extend the current access instead". `DrawService` needs no change.

- [ ] **Step 4: Run the same command.** Expected: PASS.

- [ ] **Step 5: Commit** with the spec and this plan: `Accept late feeding for three days after access ends`

---

### Task 2: Store changes and show them on an access

**Files:**
- Create: `warehouse/src/main/resources/db/changelog/changesets/08-access-changes.xml`; in `model/` `AccessChangeStatus.java` and `FeedAccessChange.java`; `repository/FeedAccessChangeRepository.java`; `dto/AccessChangeResponse.java`
- Modify: `db.changelog-master.xml`, `dto/AccessResponse.java`, `AccessController.java`, `OperatorAccessController.java`, `AccessService.java`
- Test: `AccessApiTest.java`

**Interfaces:**
- Consumes: `LateEntry` from Task 1
- Produces:
  - `enum AccessChangeStatus { PENDING, APPROVED, DECLINED, REPLACED, CANCELLED }`
  - `FeedAccessChange` with the spec's columns, in camel case: `previousFeedTypes`, `previousMaxKgPerDay`, `previousValidTo`, and the same three for `asked…` and `granted…`
  - `FeedAccessChangeRepository`: `Optional<FeedAccessChange> findByAccessIdAndStatus(String, AccessChangeStatus)`, `List<FeedAccessChange> findByAccessIdIn(Collection<String>)`, `List<FeedAccessChange> findByStatus(AccessChangeStatus, Sort)`
  - `record AccessChangeResponse(String id, String accessId, String companyId, String companyName, String batchId, String batchName, List<String> pondNames, List<String> currentFeedTypes, BigDecimal currentMaxKgPerDay, LocalDate currentValidTo, List<String> askedFeedTypes, BigDecimal askedMaxKgPerDay, LocalDate askedValidTo, List<String> grantedFeedTypes, BigDecimal grantedMaxKgPerDay, LocalDate grantedValidTo, AccessChangeStatus status, Instant createdAt, Instant decidedAt)` with `of(FeedAccessChange change, FeedAccess access, String companyName)`. `current…` holds the access's values while pending and `previous…` once decided; a change closed undecided keeps the access's values.
  - `AccessResponse` gains, at the end: `LocalDate lateEntryUntil, Boolean drawable, Boolean changeable, AccessChangeResponse latestChange`
  - `AccessService.toResponses(List<FeedAccess> accesses, Map<String, String> companyNames): List<AccessResponse>`, which reads all latest changes in one query. Every access endpoint uses it.

- [ ] **Step 1: Write the failing tests** in `AccessApiTest`

- `anApprovedAccessSaysHowLongItCanBeUsedAndChanged`: after approval to `today+10`, `/mine` shows `lateEntryUntil = today+13`, `drawable = true`, `changeable = true`, and no `latestChange`.
- `anEndedAccessStaysDrawableDuringLateEntry`: with `valid_to = today-1`, `expired`, `drawable` and `changeable` are all true; with `today-4`, only `expired` is.
- `aWaitingChangeKeepsAnEndedAccessChangeable`: insert a `PENDING` row with JDBC and set `valid_to = today-10`; `drawable = false`, `changeable = true`, `latestChange.status = PENDING`.
- `anAnswerStoredBeforeTheUpgradeIsStillReplayed`: make a request, remove `drawable`, `changeable`, `lateEntryUntil` and `latestChange` from its stored `response` in `warehouse.idempotency_keys`, and repeat it with the same key: 200 and the same `id`.
- `onlyOneChangeMayWaitPerAccess`: a second `PENDING` row for one access violates the unique index.

Delete `feed_access_changes` before `feed_access` in the `clear()` of `AccessApiTest`, `AccessServiceTest` and `DrawServiceTest`.

- [ ] **Step 2: Run** `./gradlew :warehouse:test --tests '*AccessApiTest'`. Expected: FAIL, the fields and table do not exist.

- [ ] **Step 3: Implement**

- Changeset `warehouse-08-access-changes`: column types as in `06-access.xml`; `asked_*` not null, `previous_*` and `granted_*` nullable; foreign key `access_id` to `warehouse.feed_access(id)`; index on `access_id`; and by `<sql>`:
  `CREATE UNIQUE INDEX ux_feed_access_changes_pending ON warehouse.feed_access_changes (access_id) WHERE status = 'PENDING'`. Include a rollback, and register the file in the master changelog.
- `changeable` is: approved, and either `isDrawable` or with a pending change (rule 2).
- `latestChange` is the newest by `createdAt`.

- [ ] **Step 4: Run** `./gradlew :warehouse:test --tests '*AccessApiTest' --tests '*SchemaTest' --tests '*EntitiesAreGuardedTest'`. Expected: PASS.

- [ ] **Step 5: Commit**: `Store changes to feed access and show them on it`

---

### Task 3: Ask for, approve and decline a change

**Files** (under `warehouse/src/main/java/com/aquagrow/warehouse/`):
- Create: `service/AccessChangeService.java`, `dto/AccessChangeRequest.java`, `dto/AccessChangeApproval.java`, `controller/OperatorAccessChangeController.java`
- Modify: `service/AccessService.java`, `controller/AccessController.java`, `config/SecurityConfig.java`
- Test: create `service/AccessChangeServiceTest.java` (`@PostgresTest`, `TestClock`, set up like `DrawServiceTest`); extend `AccessApiTest.java`

**Interfaces:**
- Consumes: Tasks 1 and 2; `AccessService.lockForUpdate(String id)`
- Produces:
  - `record AccessChangeRequest(@NotEmpty @Size(max = 50) List<@NotBlank @Size(max = 255) String> feedTypes, @NotNull BigDecimal maxKgPerDay, @NotNull LocalDate validTo)`; `AccessChangeApproval` has the same three fields
  - `AccessChangeService`: `FeedAccessChange ask(String accessId, AccessChangeRequest request)`, `FeedAccessChange approve(String changeId, AccessChangeApproval approval)`, `FeedAccessChange decline(String changeId)`, `List<FeedAccessChange> findAll(AccessChangeStatus status)` (null for every status)
  - The four endpoints in the spec, answering `AccessChangeResponse`. Asking uses the idempotency operation `access-changes.create` with the ids `accessId` and `accountId`.

- [ ] **Step 1: Write the failing service tests**

The access is approved for Grower and Starter, 200 kg, `TODAY-10` to `TODAY+6`, unless stated.

| Test | Asserts |
|---|---|
| `anApprovedChangeWorksWithTheTokenAlreadyHeld` | A 280 kg draw is refused; ask 280 kg to `TODAY+90`; still refused; approve; the draw succeeds with the same token |
| `aWaitingOrDeclinedChangeLeavesTheAccessAsItWas` | Maximum, end date and feed types are unchanged and a 200 kg draw works, both while waiting and after declining |
| `aChangeCannotReduceTheAccess` | 199 kg, an end of `TODAY+5`, and leaving out Starter are each refused |
| `aChangeMustChangeSomething` | The current values are refused with "Change at least one value" |
| `aFeedTypeInOtherLettersIsNotNew` | `grower, STARTER` alone changes nothing (refused); with Finisher added, the approved types are exactly `Grower, Starter, Finisher` |
| `askingAgainReplacesTheWaitingChange` | The first is `REPLACED`, the second `PENDING`; approving the first is refused with "replaced" |
| `askingForTheSameAgainReturnsTheWaitingChange` | Same id, one row |
| `theOperatorMayGrantLessButNotLessThanNow` | Asked 280 kg to `TODAY+90`: granting 240 to `TODAY+30` works; 199, 281, an end before `TODAY+6` or after `TODAY+90`, a feed type not asked for, dropping a current type, and granting exactly the current values are refused |
| `aChangeRecordsWhatTheAccessWasBefore` | `previous…` is 200 kg, `TODAY+6`, both types; `granted…` is what was approved |
| `aRaisedMaximumAppliesToEarlierDates` | After approval of 280 kg, a 280 kg draw for `TODAY-1` succeeds (rule 13) |
| `aChangeSentInTimeCanBeApprovedAfterLateEntry` | Ask on the last late-entry day; 5 days later a draw is refused; approve; a draw for a missed day succeeds |
| `anEndedAccessCannotBeChangedAfterLateEntry` | Asking is refused with "Request feed access again" |
| `aGrantThatHasAlreadyPassedIsRefused` | Asked to `TODAY+8`; at `TODAY+12`, approval is refused and declining works |
| `aNewRequestIsRefusedWhileAChangeWaits` | Even after late entry: "Extend the current access instead"; accepted once the change is declined (rules 14, 15) |
| `revokingOrClosingCancelsTheWaitingChange` | `CANCELLED` after `revoke`, `close` and `closeAsSystem`; none remain in `findAll(PENDING)` |
| `onlyTheAccountThatHoldsTheAccessMayAsk` | Another branch, another company and a suspended company are refused |
| `aCompanyCannotDecide` | `approve`, `decline` and `findAll` throw `AccessDeniedException` |

Races, with the lock-wait helpers used in `AccessServiceTest`: a draw waiting on an approval sees the new maximum; two different asks at once leave exactly one `PENDING`; an approval waiting on a replacement, a revocation or a closing is refused.

- [ ] **Step 2: Write the failing API tests** in `AccessApiTest`

- Asking without a key gives 400. Repeating a key returns the same change. The same key from another account gives 422.
- The operator list shows company, batch, ponds, current and asked values. A farm login gets 403 on it, and the operator gets 403 on asking.
- `/mine` shows the waiting change as `latestChange`.

- [ ] **Step 3: Run** `./gradlew :warehouse:test --tests '*AccessChangeServiceTest' --tests '*AccessApiTest'`. Expected: compile failure.

- [ ] **Step 4: Implement**

- Asking and deciding take `lockForUpdate(accessId)`, then refresh the change before checking its status.
- `ask` calls `companies.requireEnrolled()` and checks the account as `close` does.
- When replacing, `saveAndFlush` the old row as `REPLACED` before inserting the new one: Hibernate otherwise inserts first and breaks the unique index.
- Compare feed types with the trimmed, lower-case key that `AccessService` uses. Make its `key` and `distinctFeedTypes` package-private and reuse them. Compare kg with `compareTo`.
- `AccessService` cancels a pending change in `revoke`, `close` and `closeAsSystem`, through the repository. `AccessChangeService` depends on `AccessService`, never the reverse.
- `AccessService.request` also refuses, with the Task 1 message, while the batch's approved access has a pending change.
- Deciding a change that is not waiting: "This change is no longer waiting: it was replaced", with the status as the last word.
- `SecurityConfig`: add `/api/access-requests/*/changes` to the `POST` list that needs `wh_draw`.

- [ ] **Step 5: Run** `./gradlew :warehouse:test`. Expected: PASS.

- [ ] **Step 6: Commit**: `Let farms ask to change feed access and the operator decide`

---

### Task 4: Pass changes through the farm API

**Files:**
- Create: `api/src/main/java/com/aquagrow/api/dto/FeedAccessChangeRequest.java`
- Modify: `WarehouseApi.java`, `WarehouseClient.java` (`api/warehouse-client`), `FeedAccessView.java`, `FeedAccessService.java`, `FeedAccessController.java`
- Test: `WarehouseClientTest`, `FeedAccessServiceTest`, `FeedAccessControllerTest`, `WarehousePathsTest`

**Interfaces:**
- Consumes: `POST /api/access-requests/{id}/changes` from Task 3
- Produces:
  - `WarehouseApi.AccessChangeRequest(List<String> feedTypes, BigDecimal maxKgPerDay, LocalDate validTo)`
  - `WarehouseApi.AccessChange(String id, String accessId, List<String> askedFeedTypes, BigDecimal askedMaxKgPerDay, LocalDate askedValidTo, String status, Instant createdAt, Instant decidedAt)`
  - `WarehouseApi.Access` and `FeedAccessView` gain, at the end: `LocalDate lateEntryUntil, Boolean drawable, Boolean changeable, WarehouseApi.AccessChange latestChange`
  - `WarehouseClient.changeAccess(String idempotencyKey, String accessId, WarehouseApi.AccessChangeRequest request): WarehouseApi.AccessChange`, repeatable
  - `FeedAccessChangeRequest`: the same three fields, validated as in `FeedAccessRequest` (`@Positive` maximum)
  - `FeedAccessService.change(String idempotencyKey, String accessId, FeedAccessChangeRequest request): WarehouseApi.AccessChange`
  - `POST /api/feed-access/{accessId}/changes`, needing an `Idempotency-Key` like the existing `POST`

- [ ] **Step 1: Write the failing tests**

- Client: `aChangeSendsItsKeyAndIsTriedAgainOnce`; `anAccessFromAnOlderWarehouseIsRead` (JSON without the new fields gives null for all four).
- Service: `aChangeIsPassedOnWithItsKey`; `aFinishedBatchCannotChangeItsAccess`; `anAccessBeingClosedCannotBeChanged`; `anotherFarmsAccessCannotBeChanged` ("There is no such access request", warehouse never called); `aRefusedChangePassesTheWarehousesMessageOn`; `theOverviewShowsAChangeWhoseAnswerWasLost` (`changeAccess` throws unavailable, then `overview` shows the change `myAccesses` returns).
- Controller: a missing key gives 400, a valid request returns the change, a zero maximum gives 400.
- Paths: `changingAccessHoldsNoConnectionWhileTheWarehouseIsAsked`, like its neighbours.

- [ ] **Step 2: Run** `./gradlew :api:warehouse-client:test :api:test --tests '*FeedAccess*' --tests '*WarehousePathsTest'`. Expected: compile failure.

- [ ] **Step 3: Implement.** Find the link with `findByTenantIdAndAccessIdIn(tenantId, List.of(accessId))`. Refuse if it is closing or closed, or its batch is finished or gone. Call `WarehouseCalls.requireNoOpenSession` first, as `request` does. Store nothing. Add nulls to the existing positional constructors in tests.

- [ ] **Step 4: Run the same command.** Expected: PASS.

- [ ] **Step 5: Commit**: `Pass feed access changes on to the warehouse`

---

### Task 5: Late feeding through the AI tools

**Files:**
- Modify: `mcp/src/main/java/com/aquagrow/mcp/client/FeedAccessOverview.java`
- Test: `FarmDataClientTest.java`; create `mcp/src/test/java/com/aquagrow/mcp/client/FeedAccessOverviewTest.java`

**Interfaces:**
- Consumes: `drawable` in the farm API's access view, from Task 4
- Produces: `FeedAccessOverview.Access` gains, at the end, `Boolean drawable`

- [ ] **Step 1: Write the failing test** `anEndedAccessCanFeedWhileTheWarehouseStillTakesEntries`. For an approved access that is not closing, `canFeed()` is:

| expired | drawable | canFeed |
|---|---|---|
| true | true | true |
| true | false | false |
| true | null | false |
| false | null | true |

It is false whenever `closing` is true or the status is not `APPROVED`.

- [ ] **Step 2: Run** `./gradlew :mcp:test --tests '*FeedAccessOverviewTest'`. Expected: compile failure.
- [ ] **Step 3: Implement**: use `drawable` when present, otherwise `!expired`.
- [ ] **Step 4: Run** `./gradlew :mcp:test`. Expected: PASS.
- [ ] **Step 5: Commit**: `Let AI tools enter late feeding`

---

### Task 6: Extend or change on the farm's batch page

**Files** (under `frontend/src/features/batches/`):
- Create: `feedUnits.ts`, `feedUnits.test.ts`, `components/ChangeAccessDialog.vue`, `components/ChangeAccessDialog.test.ts`
- Modify: `api/feedAccess.ts`, `components/FeedAccessCard.vue`, `components/FeedAccessCard.test.ts`

**Interfaces:**
- Consumes: Task 4's endpoint and access fields
- Produces:
  - `feedUnits.ts`: `KG_PER_BAG = 40`; `toKg(amount: number, unit: 'kg' | 'bags'): number`, rounded to 3 decimals; `fromKg(kg: number, unit: 'kg' | 'bags'): number`; `bagsText(kg: number): string`, at most 1 decimal, "1 bag" or "5 bags"
  - `FeedAccess` gains optional `lateEntryUntil`, `drawable`, `changeable`, `latestChange?: FeedAccessChange | null`
  - `useChangeFeedAccess()`, a mutation posting to `/api/feed-access/{id}/changes` with the key, then refreshing `['feed-access']`
  - `ChangeAccessDialog`: props `modelValue: boolean`, `access: FeedAccess`, `feedTypes: string[]`; emits `update:modelValue`

- [ ] **Step 1: Write the failing tests**

Units: `toKg(7, 'bags')` is 280; `toKg(fromKg(210, 'bags'), 'bags')` is 210; `bagsText(40)` is "1 bag"; `bagsText(220)` is "5.5 bags".

Card, with today fixed at 2026-12-27 and a maximum of 200 kg:

| Access | Card shows |
|---|---|
| Ends 2027-01-02, changeable | "200 kg (5 bags)", "Ends in 6 days", "Extend or change" |
| Ends 2027-01-04 | No "Ends in" |
| Ends today | "Ends today" |
| Change waiting: 280 kg to 2027-03-31 | "Change requested: 280 kg a day (7 bags), to 31 Mar 2027. Waiting for the warehouse. You can keep collecting 5 bags a day." |
| Same, but not drawable | The same without the last sentence |
| Change declined on 28 Dec | "Change declined on 28 Dec 2026. Your access is unchanged." |
| Expired, drawable, late entry until 2027-01-05, ended 2027-01-02 | "Ended 2 Jan 2027. You can enter feeding up to 2 Jan 2027 until 5 Jan 2027." and no "Request feed access" |
| Expired, not changeable, or `changeable` missing | "Request feed access" and no "Extend or change" |
| Batch completed, warehouse unreachable, or company suspended | No "Extend or change" |

(Set today to 2027-01-03 for the ended row.) "Ends in" shows from 7 days before the end.

Dialog:
- Opens in bags, filled in with 5 bags, the current end date and current feed types.
- Switching to kg shows 200, and back shows 5.
- Sending 7 bags posts `maxKgPerDay: 280`. With a maximum of 210 kg, changing only the end date posts exactly 210.
- A lower maximum, an earlier end date or no change shows a message and sends nothing. Current feed types cannot be removed.
- With a change waiting it says "Sending this replaces the change that is waiting."
- A double submit uses one key. When the warehouse cannot be reached, the dialog stays open with its values and the next send uses the same key. A refusal is shown in the dialog.

- [ ] **Step 2: Run** `cd frontend && npm test -- --run src/features/batches`. Expected: FAIL.

- [ ] **Step 3: Implement.** `canRequest` also requires that no access is `changeable`. Dates read like "2 Jan 2027". Use `useActionKey` and `useApiAction` as the request dialog does. Leave `FeedLogForm.vue` alone.

- [ ] **Step 4: Run the same command, then** `npm run build`. Expected: PASS and no type errors.

- [ ] **Step 5: Commit**: `Let farms extend or change feed access`

---

### Task 7: Decide changes in the warehouse app

**Files:**
- Create: in `warehouse-ui/src/features/access/`: `api/accessChangesApi.ts`, `components/AccessChangeRow.vue`, `components/ApproveChangeDialog.vue`
- Modify: `AccessPage.vue`, `warehouse-ui/src/api/types.ts`, `warehouse-ui/src/api/format.ts`
- Test: `AccessPage.test.ts`

**Interfaces:**
- Consumes: Task 3's operator endpoints
- Produces: `AccessChange` in `types.ts`, matching `AccessChangeResponse`; `Access` gains optional `drawable`, `changeable`; `useAccessChanges()` for `GET /api/operator/access-changes?status=PENDING`; `approveChange(id, approval)`, `declineChange(id)`. Query keys start with `accessKeys.all`, so `useRefreshAccess` refreshes both lists.

- [ ] **Step 1: Write the failing tests**

- Pending shows a change in the same table, marked "Change", with "200 → 280 kg", "2 Jan 2027 → 31 Mar 2027" and "+ Finisher". A value that stays is shown once. Other tabs show no changes.
- With only a change waiting, "No requests" is not shown.
- Approve opens with the asked values. Below current or above asked shows a message and sends nothing. A double click sends one approval with the granted values.
- Decline asks for confirmation and sends once.
- Approving a replaced change shows "This change is no longer waiting: it was replaced" and reloads the list.
- Revoke shows for an expired access that is `changeable`, and not for one that is not.

Add a default `GET /api/operator/access-changes` route returning `[]` to `serve()`, so existing tests keep passing.

- [ ] **Step 2: Run** `cd warehouse-ui && npm test -- --run src/features/access`. Expected: FAIL.
- [ ] **Step 3: Implement.** Move `formatDay` from `AccessPage.vue` to `src/api/format.ts` so the new components share it. Refresh after a refusal as well as after success.
- [ ] **Step 4: Run the same command, then** `npm run build`. Expected: PASS.
- [ ] **Step 5: Commit**: `Show and decide feed access changes`

---

### Task 8: Check everything together

- [ ] **Step 1: Run the full suites.** Docker must be running. Gradle runs the modules in one command; run the two UI suites beside it:
  - `./gradlew :warehouse:test :api:test :api:warehouse-client:test :mcp:test`
  - `cd frontend && npm test -- --run && npm run build`
  - `cd warehouse-ui && npm test -- --run && npm run build`

  Expected: all pass.
- [ ] **Step 2: Check that no released warehouse changeset was edited.** `scripts/check-changesets.sh` covers only the farm API, so run
  `git diff --name-status origin/main...HEAD -- warehouse/src/main/resources/db/changelog`.
  Expected: `08-access-changes.xml` added and the master changelog modified, nothing else.
- [ ] **Step 3: Check the upgrade.** On a database with the schema from `origin/main` and one approved access, start the new warehouse. Expected: the changeset applies, and the access still draws.
- [ ] **Step 4: Compare the screens with the approved mockup** in the browser: ends soon, change waiting, declined, ended, and the operator's row and approval form.
- [ ] **Step 5: Prepare the pull request** once the user asks for it. Its description names the new endpoints and fields, the `warehouse.late-entry-days` setting and its default, and the tests run.
