# One backend with three modules: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Run farm (`api`), finance and warehouse as one process and one deployment, with boundaries that CI enforces and direct Java calls from farm to warehouse instead of REST.

**Architecture:** One JVM starts three Spring contexts, each with its own port, security, database user, schema and pool. The warehouse publishes a small contract package. Farm calls it on a separate thread, so farm's session, tenant and sign-in never reach warehouse code. Spring Modulith fails the build on any other dependency between modules.

**Tech Stack:** Java 21, Spring Boot 4.2.0, Spring Modulith 2.2.0, Gradle, Liquibase, PostgreSQL 15, Testcontainers, Kustomize, ArgoCD.

**Spec:** `docs/superpowers/specs/2026-12-28-modular-backend-assessment.md` (approach B, chosen on 28 December 2026)

## Releases

| Release | Repository | Content | Going back |
|---|---|---|---|
| 1. One process | both | `2026-12-28-combined-api.md`, Tasks 1 to 6, with the corrections below | As written there |
| 2. Boundaries | aqua-grow, one PR | Task 1 | Revert |
| 3. Direct calls, switched off | aqua-grow, one PR | Tasks 2 to 5 | Leave it off |
| 4. Switch on | config, one PR per task | Tasks 6 and 7 | See Task 6 |
| 5. Clean up | all | Tasks 8 and 9, and Task 7 of the combined plan | Harder, so last |

Release 1 frees the memory. Do it before the finance switch, while finance is empty. The later releases can wait.

## Corrections to the combined plan

Already included in `2026-12-28-combined-api.md`; listed here for the reasons.

1. **Task 1, step 6: plain jars go to their own folder.** `docker/jvm.Dockerfile` copies `*.jar` from `build/libs` and expects exactly one. Use:
   ```groovy
   tasks.named('jar') { enabled = true; destinationDirectory = layout.buildDirectory.dir('plain-libs') }
   ```
2. **Task 2, step 5: farm must stop first.** Spring closes the contexts in the order they started, so the warehouse would stop while farm is still finishing requests (seen in a trial). Start the modules with `app.setRegisterShutdownHook(false)`, and add one `SpringApplication.getShutdownHandlers().add(...)` that closes them in reverse order. These handlers run after farm has closed. `CombinedStartTest.apiStopsBeforeItsModules` sends SIGTERM and checks the order of the `Closing` or pool shutdown lines in the output.
3. **Task 5: allow time to stop.** Three contexts stop one after the other, each with up to 30 s for open requests. Set `terminationGracePeriodSeconds: 100`.
4. **Task 4, step 2: `resource-monitor` is paused, not removed.** It is a running feature, so it is only paused; agreed on 28 December. Set it back to one replica at the end of Task 6: about 2,330 MiB on `node-0` still fits.
5. **Task 7 waits** until release 4 has run for two weeks. Until then the old images are the way back.

## Global Constraints

- Ports: farm 8080, warehouse 8092, finance 8093. Hosts, paths, response bodies and Keycloak rules do not change.
- Three database users, three schemas, three pools. No schema change in this plan.
- Farm may use `com.aquagrow.warehouse.contract` and nothing else of another module. Finance and warehouse may use no other module.
- Farm compiles against `:warehouse:contract` only. `:warehouse` and `:finance` stay `runtimeOnly`.
- Request keys, stored request bodies and the recovery job stay: a crash between two commits is still possible.
- `WAREHOUSE_DIRECT` unset means REST, exactly as before, until Task 9 removes REST. After that it means no warehouse:
  every company feeds from its own stock.
- Spring Modulith is `2.2.0`, added to `gradle/libs.versions.toml`.
- One pull request per release or task as listed. Never merge; a human does. No `kubectl apply`.

## Review Focus

1. A draw sent over REST gets no answer, then is repeated or undone directly after the switch. Expected: the same issue, once. Task 3.
2. A direct call is made while farm's thread has a session, tenant or user. Expected: the warehouse sees only the named company. Tasks 3 and 4.
3. The warehouse is slow or its pool is empty. Expected: farm answers "cannot be reached" within the read timeout, and the recovery job sorts out the draw. Task 4.
4. A refusal has another status or text than over REST. Expected: identical, because farm keeps or drops a pending draw by its status. Task 3.
5. `WAREHOUSE_DIRECT=true` without the warehouse module. Expected: the start fails with a clear message. Task 4.

## Tried before writing this

In a throwaway copy of `main` at `d69eb54`, on 28 December 2026:

| Question | Result |
|---|---|
| Does Modulith accept today's packages? | Yes. It finds `api`, `finance` and `warehouse`, and `verify()` passes |
| Does it catch a violation? | Yes, both farm using finance and farm using a warehouse service |
| Do modules keep their own settings with `setEnvironmentPrefix`? | Yes. Finance got its own user, and not farm's CORS origins |
| Do the warehouse's rules hold for a direct call on another thread? | Yes, on PostgreSQL: another company sees nothing and is refused |
| Do request keys match between REST and direct calls? | Yes, in both directions |

Not tried: the whole direct path from farm, and any of it under load.

## Files

| File | Change |
|---|---|
| `{api,finance,warehouse}/src/main/java/com/aquagrow/<module>/package-info.java` | New: allowed dependencies |
| `api/src/test/java/com/aquagrow/api/modules/ModuleBoundariesTest.java` | New |
| `warehouse/contract/` | New Gradle library: what farm may use |
| `warehouse/src/main/java/com/aquagrow/warehouse/direct/DirectFeedWarehouse.java` | New: answers direct calls |
| `api/warehouse-client/.../WarehouseClient.java` | Becomes an interface; the REST code moves to `RestWarehouseClient` |
| `api/src/main/java/com/aquagrow/api/warehouse/DirectWarehouseClient.java` | New: farm's side of a direct call |
| `api/src/main/java/com/aquagrow/api/{warehouse/WarehouseConfig,modules/ModuleLauncher,AquaGrowApiApplication}.java` | Choose the client, hand over the warehouse |

---

## Release 2: boundaries

### Task 1: Fail the build when a module reaches into another

**Files:**
- Modify: `gradle/libs.versions.toml`, `{api,finance,warehouse}/build.gradle`
- Create: the three `package-info.java` files, `ModuleBoundariesTest.java`

**Interfaces:**
- Produces: `@ApplicationModule` on `com.aquagrow.api`, `com.aquagrow.finance` and `com.aquagrow.warehouse`.

- [ ] **Step 1: Write the failing test.**

```java
class ModuleBoundariesTest {
    private final ApplicationModules modules = ApplicationModules.of("com.aquagrow");

    @Test void thereAreExactlyThreeModules() {
        assertThat(modules.stream().map(m -> m.getIdentifier().toString()))
                .containsExactlyInAnyOrder("api", "finance", "warehouse");
    }

    @Test void everyModuleNamesWhatItMayUse() {
        assertThat(modules.stream()).allSatisfy(m -> assertThat(
                m.getBasePackage().getAnnotation(ApplicationModule.class)).isPresent());
    }

    @Test void noModuleReachesIntoAnother() {
        modules.verify();
    }
}
```

- [ ] **Step 2: Run** `./gradlew :api:test --tests ModuleBoundariesTest`. Expected: does not compile, Modulith is missing.
- [ ] **Step 3: Add the libraries.** `spring-modulith-api` as `compileOnly` in all three services, `spring-modulith-core` as `testImplementation` in `api`. Run again. Expected: `everyModuleNamesWhatItMayUse` FAILS.
- [ ] **Step 4: Add the three `package-info.java` files**, each with `@ApplicationModule(allowedDependencies = {})`. If `getAnnotation` has another name in 2.2.0, use its equivalent; keep the assertion.
- [ ] **Step 5: Run again.** Expected: PASS.
- [ ] **Step 6: Prove that it bites.** Add a field of type `com.aquagrow.finance.FinanceApplication` to any farm class, with a temporary `implementation project(':finance')`. Expected: FAIL with `Module 'api' depends on module 'finance'`. Undo both.
- [ ] **Step 7: Run** `./gradlew :api:build :finance:build :warehouse:build` and commit "Fail the build when a module reaches into another". The `backend` job already runs this test, so no workflow changes.

---

## Release 3: direct calls, switched off

### Task 2: Publish the warehouse's contract

A move without a change in behaviour. The farm services keep using `WarehouseClient`.

**Files:**
- Create: `warehouse/contract/build.gradle` (as `api/warehouse-client/build.gradle`: plain jar, no boot jar), `package-info.java` with `@NamedInterface("contract")`, `FeedWarehouse.java`, `FeedWarehouseRefusal.java`
- Move to `com.aquagrow.warehouse.contract`: `WarehouseApi.java`, `WarehouseCompany.java`
- Modify: `settings.gradle`, `warehouse/build.gradle`, `api/warehouse-client/build.gradle` (`api project(':warehouse:contract')`), farm's `package-info.java`, imports in farm
- Rename: class `WarehouseClient` to `RestWarehouseClient`, `WarehouseClientTest` to `RestWarehouseClientTest`

**Interfaces:**
- Produces, in `com.aquagrow.warehouse.contract`:

```java
public interface FeedWarehouse {
    String me(WarehouseCompany company);
    String requestEnrolment(WarehouseCompany company, String name);
    List<WarehouseApi.Availability> availability(WarehouseCompany company);
    WarehouseApi.Access requestAccess(WarehouseCompany company, String key, String jsonBody);
    WarehouseApi.AccessChange changeAccess(WarehouseCompany company, String key, String accessId,
                                           WarehouseApi.AccessChangeRequest request);
    List<WarehouseApi.Access> myAccesses(WarehouseCompany company);
    String collectToken(WarehouseCompany company, String accessId);
    WarehouseApi.DrawResult draw(WarehouseCompany company, String key, String feedToken, String jsonBody);
    WarehouseApi.ReturnResult returnFeed(WarehouseCompany company, String key, String issueId, BigDecimal kg);
    WarehouseApi.DrawResult systemCancelDraw(String companyId, String key);
    WarehouseApi.ReturnResult systemReturn(String key, String companyId, String issueId, BigDecimal kg);
    WarehouseApi.Access systemCloseAccess(String companyId, String accessId);
}

/** The warehouse's no, with the status its REST API answers. Anything else it throws means: outcome unknown. */
public class FeedWarehouseRefusal extends RuntimeException {
    public FeedWarehouseRefusal(int status, String message);
    public int getStatus();
}
```

- Produces, in farm: `interface WarehouseClient` with the same twelve methods and today's signatures, so without `WarehouseCompany`. `draw` takes the stored JSON body. `usage`, `closeAccess` and `draw(..., DrawRequest)` have no caller in farm and stay on `RestWarehouseClient` only.

- [ ] **Step 1: Move and rename** as listed. Change farm's `allowedDependencies` to `"warehouse :: contract"`.
- [ ] **Step 2: Run** `./gradlew :api:build :warehouse:build`. Expected: PASS with changes to imports and to the renamed test only. `ModuleBoundariesTest` now covers farm's use of the contract.
- [ ] **Step 3: Commit** "Publish the warehouse's contract as its own library".

### Task 3: Answer direct calls in the warehouse

The existing controllers hold the request keys, operation names and operator scope. `DirectFeedWarehouse` calls them as plain objects, so those rules stay in one place. It adds only what the web layer does around them.

**Files:**
- Create: `warehouse/src/main/java/com/aquagrow/warehouse/direct/DirectFeedWarehouse.java`
- Test: `warehouse/src/test/java/com/aquagrow/warehouse/direct/DirectFeedWarehouseTest.java`

**Interfaces:**
- Consumes: `FeedWarehouse` and `FeedWarehouseRefusal` from Task 2.
- Produces: a Spring bean of type `FeedWarehouse` in the warehouse context.

- [ ] **Step 1: Write the failing tests.** `@SpringBootTest` with `PostgresContainerConfig` and MockMvc, with the set-up of `DrawApiTest`. Farm's thread is imitated by making direct calls from a new thread.

| Test | Asserts |
|---|---|
| `aKeyUsedOverRestIsReplayedDirectly`, and the reverse | Same `issueId`; one row in `feed_issues`. Bodies with `10`, `10.0` and `10.50` kg |
| `aRestDrawCanBeUndoneDirectly` | Stock is back to 100 kg; the key is refused with 409 afterwards |
| `aReturnFinishedOnTheOtherPathHappensOnce` | `returnFeed` over REST, then `systemReturn` directly with the same key: one return |
| `refusalsMatchRest` (parameterised) | For each row of the table in step 3, the status and message equal those of the same request through MockMvc |
| `anotherCompanySeesNothing` | `myAccesses` for `c2` is empty; `draw` for `c2` with the access of `c1` is refused with 404 |
| `aCallNeedsACompany` | A blank `companyId` is refused with 403 and `No company named` |
| `theCallerIsClearedAfterEveryCall` | `CallerContext.get()` is null after a success and after a refusal |
| `answersEqualRest` | `myAccesses`, `availability` and `me` equal the REST body read into `WarehouseApi` records |

- [ ] **Step 2: Run** `./gradlew :warehouse:test --tests '*DirectFeedWarehouseTest'`. Expected: FAIL, the class is missing.
- [ ] **Step 3: Implement `DirectFeedWarehouse`.** Each method does the following:
  - Bind `new Caller(accountId or companyId, companyId, companyName, false, true)`, and all nulls for the `system*` methods. Trim the ids and name; over 255 characters they count as missing, as in `CallerFilter`. Clear the caller in `finally`.
  - Log company, account, user and method name at INFO, as `CallerFilter` does. Never log the feed token.
  - Read JSON bodies with the context's `JsonMapper` into the warehouse's own request record, so that the stored hash matches REST. Unreadable JSON is refused with 400. `changeAccess` writes its record to JSON first.
  - Validate `AccessRequest`, `AccessChangeRequest` and `EnrolmentRequest` with the `Validator` bean.
  - Turn the answer into `WarehouseApi` records through the same `JsonMapper`.
  - Turn exceptions into `FeedWarehouseRefusal`, most specific first, and let every other one through:

| Exception | Status | Message |
|---|---|---|
| Validation | 400 | `Validation failed. Please check the highlighted fields.` |
| `IdempotencyConflictException` | 422 for `OTHER_REQUEST`, else 409 | its own |
| `BusinessException`, `IllegalArgumentException` | 400 | its own |
| `TenantIsolationException`, also as a cause | 404 for `NOT_FOUND`, else 403 | its own |
| `AccessDeniedException` | 403 | `This action is not allowed` |
| The four types of `handleConflict` | 409 | `This clashes with another change. Refresh and try again.` |

- [ ] **Step 4: Run** `./gradlew :warehouse:build`. Expected: PASS. Commit "Let the warehouse answer direct calls".

### Task 4: Call the warehouse directly from farm

**Files:**
- Create: `api/src/main/java/com/aquagrow/api/warehouse/DirectWarehouseClient.java`
- Modify: `WarehouseProperties.java`, `WarehouseConfig.java`, `ModuleLauncher.java`, `AquaGrowApiApplication.java`
- Test: `DirectWarehouseClientTest.java`, `WarehouseConfigTest.java`

**Interfaces:**
- Consumes: `FeedWarehouse`; `ModuleLauncher.start(String)` from the combined plan.
- Produces: `DirectWarehouseClient(FeedWarehouse warehouse, WarehouseProperties properties, Supplier<WarehouseCompany> company) implements WarehouseClient, AutoCloseable`; `warehouse.direct` (boolean, default `false`, `WAREHOUSE_DIRECT`); `static void ModuleLauncher.handOver(List<ConfigurableApplicationContext> modules, SpringApplication farm)`.

- [ ] **Step 1: Write the failing tests** with a hand-written fake `FeedWarehouse`:

| Test | Asserts |
|---|---|
| `nothingOfFarmReachesTheWarehouse` | With a transaction, a `TenantContext` and a signed-in user on the calling thread, the fake sees none of the three |
| `theCompanyIsReadOnTheCallersThread` | The fake gets the company of the signed-in user |
| `aRefusalKeepsItsStatus` | `FeedWarehouseRefusal(422, "x")` becomes `WarehouseRefusalException` with status 422 and message `x` |
| `anyOtherFailureIsUnavailable` | An `IllegalStateException` becomes `WarehouseUnavailableException`, after `max-attempts` tries |
| `collectingATokenIsNeverRepeated` | One try only |
| `aSlowWarehouseIsGivenUpAfterTheReadTimeout` | With 100 ms, `WarehouseUnavailableException` within 1 s |
| `aCallStillWaitingWhenGivenUpNeverRuns` | With all threads busy, a call that timed out in the queue does not run later |
| `directIsOffByDefault`, `directNeedsTheWarehouseModule` | `RestWarehouseClient` without the setting. With it and no `FeedWarehouse` bean, the start fails naming `AQUAGROW_MODULES` |
| `directCountsAsConfigured` | `isConfigured()` is true with `direct` and no URL |

- [ ] **Step 2: Run** `./gradlew :api:test --tests '*warehouse*'`. Expected: FAIL.
- [ ] **Step 3: Implement `DirectWarehouseClient`.** A fixed pool of 5 daemon threads named `warehouse-direct-`, one for each connection the warehouse will have after Task 7. Wait with `Future.get(readTimeout)`; on a timeout call `cancel(false)`, so that running work finishes as it does over REST and waiting work never starts. Use the retry rule of `RestWarehouseClient.send`. `close()` stops the pool and waits up to the read timeout.
- [ ] **Step 4: Hand over the warehouse.** `handOver` adds an initializer to farm's `SpringApplication` that registers the warehouse context's `FeedWarehouse` as the singleton `feedWarehouse`. Without a warehouse module it does nothing. `WarehouseConfig` takes an `ObjectProvider<FeedWarehouse>` and picks the client.
- [ ] **Step 5: Run** `./gradlew :api:build`. Expected: PASS, including `ModuleBoundariesTest`. Commit "Call the warehouse directly when WAREHOUSE_DIRECT is on".

### Task 5: Prove it in the combined process

**Files:** Modify `api/src/test/java/com/aquagrow/api/modules/CombinedStartTest.java`; create `scripts/measure-backend.sh`

- [ ] **Step 1: Add the tests**, each run once with `WAREHOUSE_DIRECT` off and once on, with equal results:
  - `aFeedingDrawsAndItsDeletionReturns`: `POST /api/feed-logs`, then `DELETE`. Stock and both sides' records match.
  - `companiesStayApartOnBothSides`: with farm tokens of two companies, B neither sees nor draws from A's access.
  - `aKilledProcessLeavesNoLostFeed`: hold a lock on farm's `feed_logs` so that the feeding cannot be saved after the draw is committed, kill the process with SIGKILL, start it again with `warehouse.draw-recovery-delay=PT1S` and `warehouse.draw-recovery-after=PT1S`. Stock is back to its starting weight.
  - Only with it on: `noRestCallIsMade`, with `WAREHOUSE_URL` unset and no sign-in for the service account configured.
- [ ] **Step 2: Run** `./gradlew :api:test --tests '*CombinedStartTest'`. Expected: PASS.
- [ ] **Step 3: Write `scripts/measure-backend.sh separate|rest|direct`.** It starts the images against a fresh PostgreSQL 15 container and sends the same mix of reads and feedings for 60 s at 10 requests a second. It prints memory at rest and after the load, start time, p95 and failed requests.
- [ ] **Step 4: Run all three, one after another**, and put the table in the pull request. Go on only if there are no failed requests, `direct` stays below 650 MiB, and its p95 is no worse than `separate`.
- [ ] **Step 5: Commit** "Test and measure direct warehouse calls" and open the pull request. State that no endpoint changed; `scripts/check-openapi.sh` shows no new drift.

---

## Release 4: switch on (aqua-grow-config)

### Task 6: Turn direct calls on

Do Step 1 before Step 2, or in the same change:

- [ ] **Step 1:** Make a stuck direct call and a stop fit farm's limits.
  - Set the warehouse's Hikari `connection-timeout` and PostgreSQL `lock_timeout` to 9 s, just under farm's 10 s read
    timeout: `WAREHOUSE_SPRING_DATASOURCE_HIKARI_CONNECTIONTIMEOUT=9000` and
    `WAREHOUSE_SPRING_DATASOURCE_HIKARI_CONNECTIONINITSQL="SET lock_timeout = '9s'"`. Otherwise stuck draws can hold
    all five direct threads, and three are enough to do it.
    The 9 s limit each wait, not a whole call. `lock_timeout` also applies to the warehouse's migrations at start: one
    that waits longer for a table fails, and `api` then does not start. Check this before a later schema change.
  - A stop can take 140 s in the worst case. Raise `terminationGracePeriodSeconds` to 150, or shorten
    `spring.lifecycle.timeout-per-shutdown-phase` in the three modules so that the stop fits the grace period.
- [ ] **Step 2:** Set `WAREHOUSE_DIRECT=true` in `apps/api/base/api/deployment.yaml`. Keep `WAREHOUSE_URL` and the service login, which are the way back until Task 9. Render every overlay.
- [ ] **Step 3:** Merge outside farm working hours, then check:
  - a real feeding from the warehouse and its deletion work, with matching records on both sides
  - `Direct call for company` lines appear, and no new `Service call for company` lines do
  - after a day, no feed draw is still pending and memory is below 650 MiB

**Going back:** only with an image from before Task 9 Step 2, and with `WAREHOUSE_URL`, the service login and the Service
it names still in place: set it to `false`. Request keys are the same on both paths, so open draws carry on. **With a
later image never set it to `false`:** every company would feed from its own stock. See `warehouse-rollout.md`.

### Task 7: Make the pools smaller

Now up to 30 connections, 15 of them kept idle.

- [ ] **Step 1:** Set a maximum of 5 and 1 idle for finance and warehouse through `FINANCE_SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE`, `..._MINIMUMIDLE` and the `WAREHOUSE_` ones. Farm keeps 10 and gets 2 idle. First run `measure-backend.sh` with these values: no failed request and no Hikari timeout in the log.
- [ ] **Step 2:** Merge and check `pg_stat_activity` after a day: at most 20 connections, about 4 at rest.

**Going back:** revert.

---

## Release 5: clean up

Start two weeks after Task 6 without a rollback.

### Task 8: One Service (aqua-grow-config)

- [ ] **Step 1:** Add the Service `aqua-grow-backend`, selector `app: aqua-grow-api`, with the named ports `farm` 80 to 8080, `finance` 8093 and `warehouse` 8092.
- [ ] **Step 2:** Point the three ingresses and `mcp`'s `AQUAGROW_API_URL` at it. Hosts, TLS and annotations stay. Merge, and check all three hosts and one `mcp` request.
- [ ] **Step 3:** In a second pull request remove the old Services, once `grep` finds no use of their names in the rendered overlays. The Deployment and image keep the name `aqua-grow-api`: a new name would stop all three modules once and change Publish, for no gain.

### Task 9: Retire the internal REST path and report

- [ ] **Step 1:** Carry out Task 7 of the combined plan.
- [ ] **Step 2:** Ask the user before this one, since it removes the way back to REST: delete `RestWarehouseClient`, its test and the `warehouse.url` and `warehouse.system.*` settings. Then remove the Keycloak client `aqua-grow-api-warehouse` in `aqua-grow-infrastructure` (`terraform/stacks/keycloak-base/warehouse.tf`) and its secret. The warehouse's REST endpoints stay.
  - `warehouse.direct` stays, as a safeguard. With `true`, `api` does not start without the warehouse in its process, so a wrong deployment cannot silently put companies back on their own stock. Without the setting, `api` alone and local runs still start and use no warehouse.
  - From then on `WAREHOUSE_DIRECT=false` is no longer the way back named in release 4 and Task 6: it puts every company on its own stock. See `warehouse-rollout.md`.
- [ ] **Step 3:** Update `AGENTS.md` (modules, contract, boundary test) and write `docs/superpowers/specs/2026-12-30-modular-backend-report.md`: architecture before and after, module diagram from Modulith's `Documenter`, moved components, manifest changes, memory and CPU before and after from the live cluster, test results, known limits, follow-ups.

---

## What the brief asks that this plan does differently

| Brief | Here | Why |
|---|---|---|
| One Spring application | One process, three contexts | Chosen as approach B: tenant and token rules stay untouched |
| Events between modules | None added | No module needs one today. A draw needs its answer at once |
| `/api/finance/**` style paths | Paths stay | They would break every client; the hosts already tell the modules apart |
| Name `aqua-grow-backend` | On the Service only | See Task 8 |
| Shared pool | Three smaller pools | One pool would need one database user for all three schemas |
