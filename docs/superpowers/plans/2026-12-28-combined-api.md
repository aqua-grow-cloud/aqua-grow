# Run finance and warehouse inside api: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Run `api`, `warehouse` and `finance` in one Java process, each still on its own port and public address, to free about 800 MB on the node that keeps running out of memory.

**Architecture:** `api`'s `main` starts three separate Spring applications in one JVM: warehouse (8092), finance (8093), then api (8080). Each keeps its own security rules, database user, schema, changelog and connection pool. The Kubernetes Services `aqua-grow-finance` and `aqua-grow-warehouse` point at the `api` pod, so the ingresses, web apps and Keycloak clients do not change.

**Tech Stack:** Java 21, Spring Boot 4.2, Liquibase, PostgreSQL 15, Testcontainers, Kustomize, ArgoCD.

**Spec:** the Design section below; there is no separate document.

---

## Design

### Why

On 28 December the node `node-0` (3.8 GB) froze twice for about three minutes while `api` ran two copies during a rollout, and `api`'s database restarted. A Spring service costs about 360 MB before it does any work, and three of them load nearly the same classes.

Measured in Docker on arm64 with Java 21, PostgreSQL 15 and the same light requests:

| | Memory | Start |
|---|---|---|
| `api` + finance + warehouse, separate | 413 + 367 + 371 = **1,151 MB** | 17 s for `api` |
| All three in one process, `-Xmx256m` | **474 MB** | 21 s |

The separate figures match production within a few percent. The combined one has not run in production or under real load; allow for 500-600 MB.

| `node-0` | Now | After |
|---|---|---|
| `api`, finance, warehouse | 1,091 MiB | about 500 MiB |
| `resource-monitor` | 230 MiB | 230 MiB (paused during the move) |
| Whole node | 2,936 MiB (77%) | about 2,330 MiB (61%) |

### Options

| Option | Result |
|---|---|
| **Three applications in one process (chosen)** | Saves the most for little change. Rules and data access stay apart |
| One Spring application with three packages | Might save somewhat more, but `/api/me` exists in finance and warehouse, about 30 class names repeat, and three security setups, tenant filters and entity managers would have to be merged. A mistake there shows one company another's data |
| Tune Java, stay separate | An estimated 30-60 MB per service |

### What gets worse

- **They fail together.** A crash or memory shortage in one stops all three, and a module that cannot start stops the new `api` pod from starting.
- **They are released together.** Any change to finance or warehouse restarts `api`.
- **One pod holds all three database passwords.** Separate database users still guard against mistakes in code, but no longer against someone who takes over the process. The warehouse also serves outside companies.

Splitting one out again stays possible, because no code crosses between them.

### Not included

`mcp` (212 MB) stays separate: it uses other libraries, and the gain has not been measured. The web apps, Keycloak and Poshan do not change. The node still has no spare for growth: a larger or third worker remains a separate decision.

## Global Constraints

- Ports: api 8080, warehouse 8092, finance 8093.
- Public addresses stay `api.`, `warehouse-api.` and `finance-api.aqua-grow.cloud`.
- Database users stay `aquagrow`, `aquagrow_warehouse` and `aquagrow_finance`.
- **No released changeset may run again.** Liquibase identifies a changeset by id, author and file path, so a moved file must keep its old path as `logicalFilePath`.
- `api` must not compile against finance or warehouse: `runtimeOnly` dependencies only.
- `AQUAGROW_MODULES` unset means `api` alone, exactly as today.
- Do this **before** the finance switch (step 6 of `finance-rollout.md`), while finance is still empty.
- Never merge; a human does. No `kubectl apply`: the config repo deploys.

## Review Focus

1. A module picks up `api`'s settings, such as its database user, because both read the same environment variable. Expected: it refuses to start. Task 2.
2. A changeset runs again on a database the separate services created. Expected: nothing runs. Task 1.
3. One module fails while the others are up. Expected: the process ends with exit code 1, not half a service. Task 2.
4. A token or website allowed for one module is tried on another's port. Expected: refused as today. Task 2.
5. Finance changes but `api`'s image is not rebuilt. Expected: `changed-services.sh` lists `api`. Task 3.

## Files

| File | Change |
|---|---|
| `{finance,warehouse}/src/main/resources/` | `application.properties` and `db/` move into a folder named after the module; `log4j2-spring.xml` is deleted |
| `{finance,warehouse}/build.gradle` | Also produce a plain jar |
| `api/src/main/java/com/aquagrow/api/modules/ModuleLauncher.java` | New: starts the modules |
| `api/src/main/java/com/aquagrow/api/AquaGrowApiApplication.java` | Starts the modules, then api |
| `scripts/changed-services.sh`, `.github/workflows/{ci,publish}.yml` | `api`'s image contains the modules |
| config repo: `apps/{api,finance,warehouse}` | Settings, Services, removed Deployments |

---

## Part A: code (aqua-grow, one pull request)

### Task 1: Give each module its own resource folder

All three services have `application.properties`, `log4j2-spring.xml` and `db/changelog/db.changelog-master.xml` at the same path. In one process only one of each would be found.

**Files:**
- Move: `<m>/src/main/resources/{application.properties,db}` to `<m>/src/main/resources/<m>/`, for `<m>` = `finance`, `warehouse`
- Delete: `<m>/src/main/resources/log4j2-spring.xml`
- Modify: `<m>/build.gradle`, `<m>/src/main/java/com/aquagrow/<m>/*Application.java`, `<m>/src/test/resources/config/application.properties`
- Modify the changelog paths in: `finance/.../support/FarmDatabase.java`, `warehouse/.../WarehouseCopyScriptTest.java`, `warehouse/.../WarehouseDatabaseUserTest.java`
- Test: `<m>/src/test/java/com/aquagrow/<m>/ChangelogPathTest.java`

**Interfaces:**
- Produces: settings at `classpath:/finance/application.properties` and `classpath:/warehouse/application.properties`; plain jars from `:finance` and `:warehouse`.

- [ ] **Step 1: Write the failing test, one per module.** `everyChangesetKeepsItsReleasedPath` parses `finance/db/changelog/db.changelog-master.xml` with Liquibase's `ClassLoaderResourceAccessor` and asserts:

```java
assertThat(changeLog.getChangeSets()).isNotEmpty().allSatisfy(changeSet ->
        assertThat(changeSet.getFilePath()).startsWith("db/changelog/changesets/"));
```

- [ ] **Step 2: Run it.** `./gradlew :finance:test --tests ChangelogPathTest` and the same for `:warehouse`. Expected: FAIL, the changelog is not found.
- [ ] **Step 3: Move the files.** In the master changelogs the includes become `finance/db/changelog/changesets/...`. In each changeset file add only `logicalFilePath="db/changelog/changesets/<file name>"` to `<databaseChangeLog>`. Do not touch a `<changeSet>`.
- [ ] **Step 4: Give the module's settings their own variable names.** In the moved `application.properties`: `classpath:finance/db/changelog/db.changelog-master.xml`, and for warehouse likewise. Rename the variables as below, with `WAREHOUSE_` for warehouse. The database user and password get **no default**, so a missing one stops the start instead of falling back to `api`'s.

| Old | New |
|---|---|
| `SPRING_DATASOURCE_URL`, `_USERNAME`, `_PASSWORD` | `FINANCE_SPRING_DATASOURCE_URL`, `_USERNAME`, `_PASSWORD` |
| `CORS_ALLOWED_ORIGINS` | `FINANCE_CORS_ALLOWED_ORIGINS` |
| `SERVER_PORT` | `FINANCE_SERVER_PORT` |

- [ ] **Step 5: Keep the module's own tests and `main` working.** In `src/test/resources/config/application.properties` add `spring.config.import=classpath:/finance/application.properties` plus a test value for the database user and password. An imported file wins over the file importing it, so check that `finance.time-zone` still gets its test value; set `FINANCE_TIME_ZONE=Asia/Kolkata` there if it does not. The `main` methods pass `--spring.config.location=classpath:/finance/`.
- [ ] **Step 6: Enable the plain jar** in both `build.gradle` files, in its own folder: `docker/jvm.Dockerfile` copies `*.jar` from `build/libs` and expects exactly one.

```groovy
tasks.named('jar') { enabled = true; destinationDirectory = layout.buildDirectory.dir('plain-libs') }
```

- [ ] **Step 7: Run** `./gradlew :finance:build :warehouse:build`. Expected: all tests pass, including `ChangelogPathTest`.
- [ ] **Step 8: Commit** "Keep each module's settings and changelog in its own folder".

### Task 2: Start the modules from api

**Files:**
- Create: `api/src/main/java/com/aquagrow/api/modules/ModuleLauncher.java`
- Modify: `api/src/main/java/com/aquagrow/api/AquaGrowApiApplication.java`, `api/build.gradle`, `api/src/main/resources/log4j2-spring.xml`
- Test: `api/src/test/java/com/aquagrow/api/modules/ModuleLauncherTest.java`, `CombinedStartTest.java`

**Interfaces:**
- Consumes: the resource folders of Task 1.
- Produces: `static List<ConfigurableApplicationContext> ModuleLauncher.start(String modules)`; the variable `AQUAGROW_MODULES`, a comma-separated list of `warehouse` and `finance`.

- [ ] **Step 1: Write the failing unit tests** in `ModuleLauncherTest`:

```java
@Test void startsNothingWhenNoModuleIsNamed() {
    assertThat(ModuleLauncher.start(null)).isEmpty();
    assertThat(ModuleLauncher.start(" ")).isEmpty();
}

@Test void refusesAnUnknownModule() {
    assertThatThrownBy(() -> ModuleLauncher.start("finance,payroll"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("payroll");
}
```

- [ ] **Step 2: Write the failing `CombinedStartTest`.** It needs a real process, because settings come from environment variables. Start `java -cp <java.class.path> com.aquagrow.api.AquaGrowApiApplication` with `ProcessBuilder` against a Testcontainers PostgreSQL 15, prepared with api's changelog and then `scripts/finance-db-user.sql` and `scripts/warehouse-db-user.sql`. Use free ports. Tests:
  - `eachModuleSignsInAsItsOwnUser`: `pg_stat_activity` shows all three users; readiness is 200 on all three ports.
  - `eachPortServesOnlyItsOwnApi`: `/v3/api-docs` lists `/api/ponds` only on api, `/api/draws` only on warehouse and `/api/expenses` only on finance.
  - `eachPortAllowsOnlyItsOwnWebsites`: finance's origin gets 200 on finance and 403 on warehouse.
  - `eachPortRefusesATokenForAnotherModule`: sign tokens with a test key served from a local JWKS address. A `Manager` token with audience `aqua-grow-finance` gets past sign-in on finance and gets 401 on warehouse.
  - `aModuleWithoutItsDatabaseUserStopsTheProcess`: without `FINANCE_SPRING_DATASOURCE_USERNAME` the process ends with exit code 1.
  - `releasedChangesetsDoNotRunAgain`: fill the database once from the base branch's changelog paths, start, and compare the row counts of the three changelog tables before and after.
- [ ] **Step 3: Run both.** `./gradlew :api:test --tests '*modules*'`. Expected: FAIL, `ModuleLauncher` does not exist.
- [ ] **Step 4: Add the modules to `api/build.gradle`** as `runtimeOnly project(':finance')` and `runtimeOnly project(':warehouse')`.
- [ ] **Step 5: Implement `ModuleLauncher.start`.** It validates every name before starting any, and finds the application class by name (`com.aquagrow.finance.FinanceApplication`, `com.aquagrow.warehouse.WarehouseApplication`). For each one:

```java
SpringApplication app = new SpringApplication(Class.forName(className));
app.setEnvironmentPrefix(name);   // reads FINANCE_SPRING_..., never api's SPRING_...
app.run("--spring.config.location=classpath:/" + name + "/");   // overrides api's SPRING_CONFIG_LOCATION
```

  Call `app.setRegisterShutdownHook(false)` on each module, and add one `SpringApplication.getShutdownHandlers().add(...)` that closes the modules in reverse order. Spring closes contexts in the order they started, so without this the warehouse stops while farm is still finishing requests. These handlers run after api has closed. `CombinedStartTest.apiStopsBeforeItsModules` sends SIGTERM and checks the order in the output.
- [ ] **Step 6: Change `main`:** start the modules named in `AQUAGROW_MODULES`, then api **last**, so that the pod is ready only once all are up. On any `Throwable` log it and call `System.exit(1)`: the web servers already started would otherwise keep a half-working process alive.
- [ ] **Step 7: Fix the shared logging setup.** The first application to start sets up logging, and it does not know api's level. In api's `log4j2-spring.xml` use `${spring:logging.level.com.aquagrow.api:-INFO}`. `CombinedStartTest` also asserts that the output does not contain `Error while converting string`.
- [ ] **Step 8: Run** `./gradlew :api:build`. Expected: PASS, with api's existing tests unchanged.
- [ ] **Step 9: Commit** "Run finance and warehouse inside api when AQUAGROW_MODULES names them".

### Task 3: Rebuild api when a module changes

**Files:** `scripts/changed-services.sh`, `scripts/test-publish.sh`

- [ ] **Step 1: Write the failing check** in `test-publish.sh`, next to the other `changed-services.sh` checks: a commit that changes only `finance/` lists `api`, and so does one that changes only `warehouse/`.
- [ ] **Step 2: Run** `bash scripts/test-publish.sh`. Expected: those two FAIL.
- [ ] **Step 3: In `paths_for`** add a case for `api` with the shared paths plus `finance warehouse`.
- [ ] **Step 4: Run it again.** Expected: every line `ok`. The port check reads `SERVER_PORT:` and still finds `FINANCE_SERVER_PORT:8093`.
- [ ] **Step 5: Correct the comment in `ci.yml`** that says the services share no Gradle project, commit, and open the pull request.

After the merge, Publish deploys a new `api` image that behaves as before, since `AQUAGROW_MODULES` is unset. The separate finance and warehouse images also change with this commit. **Merge Task 4 first**, before this pull request, so that they find their settings under the new names.

---

## Part B: rollout (aqua-grow-config, one pull request per task)

Merge each one only after the check of the one before it, outside farm working hours.

### Task 4: Prepare the settings

- [ ] **Step 1:** In `apps/finance/base/deployment.yaml` and `apps/warehouse/base/deployment.yaml` add the new variable names next to the old ones. Old and new images then both start.
- [ ] **Step 2:** Pause `resource-monitor` with `replicas: 0`; Task 6 turns it back on. It frees 230 MB, and Publish still finds its image. Its checks watch only `api`'s pod: the `postgres-api` selector matches nothing.
- [ ] **Step 3:** Set `maxSurge: 0` and `maxUnavailable: 1` on `api`, finance, warehouse and `mcp`, so that no rollout runs two copies. Each rollout then stops that service for about a minute.
- [ ] **Step 4:** Render every overlay with `kustomize build`. After the merge check that all pods are ready and memory on `node-0` is below 2,750 MiB.

### Task 5: Turn the modules on in api

- [ ] **Step 1:** In `apps/api/base/api/deployment.yaml`:
  - `AQUAGROW_MODULES=warehouse,finance`
  - `JAVA_TOOL_OPTIONS=-Xmx256m`
  - finance's and warehouse's settings under their new names, with the passwords from the existing secrets `finance-db` and `warehouse-db`
  - `WAREHOUSE_URL=http://localhost:8092`
  - memory request `576Mi`, limit `768Mi`; CPU limit `1`
  - container ports 8092 and 8093
  - `terminationGracePeriodSeconds: 100`, because three contexts stop one after the other
- [ ] **Step 2:** Merge. The old finance and warehouse pods still serve all traffic. Expected in `api`'s log: three `Started` lines and no changeset run.
- [ ] **Step 3:** Check through `kubectl port-forward` that 8092 and 8093 answer 200 on `/actuator/health/readiness` and 401 on `/api/me`. Watch memory for a day. **Go on only if the pod stays below 650 MiB.**

**Going back:** revert the pull request.

### Task 6: Send the traffic to api and remove the old pods

- [ ] **Step 1:** In `apps/finance/base/service.yaml` and `apps/warehouse/base/service.yaml` set the selector to `app: aqua-grow-api`. Names and ports stay, so the ingresses do not change.
- [ ] **Step 2:** Delete both `deployment.yaml` files and their entries in `kustomization.yaml`. Keep the sealed secrets, which `api` now reads.
- [ ] **Step 3:** Merge, then check:
  - `finance-api` and `warehouse-api` answer 200 on `/actuator/health/readiness` with valid certificates
  - signing in to the finance, warehouse and farm apps works
  - feeding a batch from the warehouse and undoing it works
  - `node-0` is at about 2,100 MiB, with `resource-monitor` still paused
- [ ] **Step 4:** Set `api` back to `maxSurge: 1`, `maxUnavailable: 0`, so that its rollouts no longer interrupt all three. The second copy of about 500 MB now fits. Set `resource-monitor` back to one replica.

**Going back:** revert the pull request; the old pods come back and the Services point at them again.

---

## Part C: clean up (aqua-grow, one pull request)

### Task 7: Stop publishing the separate images

Only after two weeks of direct calls, see `2026-12-28-modular-backend.md`. Until then the old images are the way back.

**Files:** `.github/workflows/{ci,publish}.yml`, `scripts/{overlay-for,bump-config,test-publish}.sh`, `AGENTS.md`, `docs/superpowers/plans/{finance,warehouse}-rollout.md`

- [ ] **Step 1:** Remove `warehouse` and `finance` from `services` and the port list in `publish.yml`, from `docker-backend` in `ci.yml`, and from the scripts. Keep them in the `backend` job, which runs their tests.
- [ ] **Step 2:** Update `AGENTS.md` to say both run inside `api`, and that their resources live in their own folder.
- [ ] **Step 3:** In the rollout guides, `deploy/aqua-grow-finance` and `deploy/aqua-grow-warehouse` become `deploy/aqua-grow-api`, with the new variable names. `finance-copy.sql` does not change.
- [ ] **Step 4:** Run `bash scripts/test-publish.sh` and `./gradlew build`. Expected: all pass. Commit and open the pull request.
