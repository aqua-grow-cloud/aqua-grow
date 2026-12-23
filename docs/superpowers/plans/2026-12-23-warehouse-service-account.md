# Warehouse Service Account Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `api` calls the feed warehouse with its own service login, and only feeding roles can write warehouse feed logs.

**Architecture:** The service login names the company and account in headers, and the warehouse binds them as the `Caller`, so everything behind the filter is unchanged. The role rule sits in `FeedService`, where a write is routed to the warehouse.

**Tech Stack:** Spring Boot 4.2, Java 21, Spring Security resource server, JUnit 5, Testcontainers (Docker needed).

**Spec:** `docs/superpowers/specs/2026-12-23-warehouse-service-account-design.md`

## Global Constraints

- Headers: `X-Company-Id` (`parent_tenant_id`, or `tenant_id` when there is none), `X-Account-Id` (`tenant_id`), `X-Company-Name` (percent-encoded UTF-8, left out when the login has none).
- Feeding roles: `Admin`, `Manager`, `manager`, `pond-manager`, `feeder`. Not `Operator`, not harvester-only.
- No changes to `frontend/`, `mcp/`, the Liquibase changelogs, workflows or deployment settings.
- Tokens and secrets are never logged.

## Review Focus

- A user's own token that carries forged `X-Company-Id` headers: refused, never acted on (Task 1).
- A company name with non-ASCII letters or spaces: arrives unchanged (Tasks 1 and 2).
- A branch login: the company is the parent, the account is the branch; a blank parent claim counts as none (Task 2).
- A user without a feeding role on a company that is not switched on: feeds as before (Task 3).
- The warehouse refuses the service token (401): the token is dropped and the next call signs in again, for company calls too (Task 2).

---

### Task 1: Warehouse accepts company calls only from the service login

**Files:**
- Modify: `warehouse/src/main/java/com/aquagrow/warehouse/config/SecurityConfig.java`
- Modify: `warehouse/src/main/java/com/aquagrow/warehouse/security/{CallerFilter,Caller}.java`
- Modify: `warehouse/src/main/java/com/aquagrow/warehouse/controller/SystemController.java` (Javadoc only: the login now also draws, on a company's behalf)
- Create: `warehouse/src/test/java/com/aquagrow/warehouse/support/Logins.java`
- Test: `warehouse/src/test/java/com/aquagrow/warehouse/security/CallerFilterTest.java`, `controller/{AccessApiTest,CompanyApiTest,DrawApiTest,UsageApiTest,OperatorStockApiTest,OperatorProcurementApiTest}.java`

**Interfaces:**
- Produces: the header contract above; `Logins.farmApp(String accountId, String companyId)` and `Logins.farmApp(String accountId, String companyId, String companyName)`, both `RequestPostProcessor` (authority `ROLE_warehouse-system`, no tenant claim, the three headers).

- [ ] **Step 1: Write the failing tests** in `CallerFilterTest`

```java
@Test
void theServiceLoginActsForTheCompanyItNames() throws Exception {
    mvc.perform(get("/api/probe").with(Logins.farmApp("b1", "p1", "Ferme Été & Co")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accountId").value("b1"))
            .andExpect(jsonPath("$.companyId").value("p1"))
            .andExpect(jsonPath("$.companyName").value("Ferme Été & Co"))
            .andExpect(jsonPath("$.operator").value(false))
            .andExpect(jsonPath("$.system").value(false));
}

@Test
void aUsersTokenReachesNoCompanyPathWhateverHeadersItSends() throws Exception {
    mvc.perform(get("/api/probe").with(companyUser())).andExpect(status().isForbidden());
    mvc.perform(get("/api/probe").with(companyUser())
                    .header("X-Company-Id", "c2").header("X-Account-Id", "c2"))
            .andExpect(status().isForbidden());
}

@Test
void theServiceLoginMustNameBothCompanyAndAccount() throws Exception {
    mvc.perform(get("/api/probe").with(systemLogin())).andExpect(status().isForbidden());
    mvc.perform(get("/api/probe").with(systemLogin()).header("X-Company-Id", "c1"))
            .andExpect(status().isForbidden());
    mvc.perform(get("/api/probe").with(systemLogin()).header("X-Account-Id", "c1"))
            .andExpect(status().isForbidden());
}

@Test
void namingACompanyGivesNoOperatorOrSystemRights() throws Exception {
    mvc.perform(get("/api/operator/probe").with(Logins.farmApp("c1", "c1"))).andExpect(status().isForbidden());
}
```

Rewrite `theCallerIsBoundForTheRequestAndClearedAfterIt` to log in with `Logins.farmApp("b1", "p1")`, and drop the lines of `theSystemLoginReachesOnlySystemPaths` that expect 403 on `/api/probe` (covered above). `/api/system/**` still sees `system = true` even with headers.

- [ ] **Step 2: Run** `./gradlew :warehouse:test --tests "*CallerFilterTest"`. Expected: the new tests FAIL.
- [ ] **Step 3: Implement.** In `SecurityConfig`, replace the `/api/enrolment` matcher and the final `anyRequest()` with `anyRequest().hasRole("warehouse-system")`. In `CallerFilter`, for a system login outside `/api/system/` with both id headers non-blank, bind `new Caller(accountId, companyId, decodedName, false, false)`; without both, answer 403. Headers are read in that branch only. A name that cannot be decoded is a 403 too. A user's login keeps today's binding (the operator paths use it). Update the `Caller` and `CallerFilter` Javadoc.
- [ ] **Step 4: Move the API tests to the new login.** Every company-side request that used a user `jwt()` uses `Logins.farmApp(...)`; operator and `/api/system` logins stay. A test that expects a company user to be refused on operator paths stays. An enrolment test that expects a non-Admin user to be refused becomes "a user's token is refused" (the role check is `api`'s, pinned by `FeedEnrolmentAccessTest`).
- [ ] **Step 5: Run** `./gradlew :warehouse:test`. Expected: PASS.
- [ ] **Step 6: Commit** `Accept company calls only from the api's service login`

### Task 2: api calls the warehouse with its service login

**Files:**
- Modify: `api/src/main/java/com/aquagrow/api/warehouse/{WarehouseClient,WarehouseProperties}.java`
- Test: `api/src/test/java/com/aquagrow/api/warehouse/WarehouseClientTest.java`

**Interfaces:**
- Consumes: the header contract.
- Produces: no signature changes; every public method of `WarehouseClient` keeps its parameters.

- [ ] **Step 1: Write the failing tests.** `setUp` sets `TenantContext.setTenantId("t1")` (cleared in `tearDown`) besides the `Jwt`; a helper `expectSignIn()` expects the token request and answers `system-jwt`.

```java
@Test
void companyCallsUseTheApisOwnLoginAndNameTheSignedInAccount() {
    signIn("b1", "p1", Map.of("parent_tenant_name", "Ferme Été & Co"));
    expectSignIn();
    server.expect(requestTo(BASE + "/api/me"))
            .andExpect(header("Authorization", "Bearer system-jwt"))
            .andExpect(header("X-Company-Id", "p1"))
            .andExpect(header("X-Account-Id", "b1"))
            .andExpect(header("X-Company-Name", "Ferme+%C3%89t%C3%A9+%26+Co"))
            .andRespond(withSuccess("{\"status\":\"ACTIVE\"}", MediaType.APPLICATION_JSON));

    assertThat(client.me()).isEqualTo("ACTIVE");
    server.verify();
}
```

Also:
- `anAccountWithoutAParentIsItsOwnCompanyAndSendsNoNameItDoesNotHave`: parent `""`, no `tenant_name` → `X-Company-Id` = `X-Account-Id` = `t1`, `headerDoesNotExist("X-Company-Name")`.
- `aCompanyCallWithoutASignedInAccountIsRefused`: `TenantContext.clear()` → `client.me()` throws `BusinessException` "Sign in to use the feed warehouse", no request sent.
- `aRefusedServiceTokenIsDroppedForCompanyCallsToo`: 401 on `/api/me` → `WarehouseUnavailableException`; the next `me()` signs in again.
- Update the existing tests: no `Bearer user-jwt` anywhere; each first call expects the sign-in.

`signIn(tenantId, parentId, claims)` sets `TenantContext` and the authentication.

- [ ] **Step 2: Run** `./gradlew :api:test --tests "*WarehouseClientTest"`. Expected: FAIL.
- [ ] **Step 3: Implement.** Replace `userBearer()` with `private Consumer<HttpHeaders> asCompany()`, resolved before `call(...)`: account = `TenantContext.getTenantId()`, company = the parent id if it has text, else the account; name from the `Jwt` claim `parent_tenant_name` or `tenant_name` to match, `URLEncoder.encode(name, UTF_8)`. The 401 handler applies to every warehouse call. Update the class and `SystemLogin` Javadoc: the login is now needed for every warehouse call.
- [ ] **Step 4: Run** `./gradlew :api:test --tests "*WarehouseClientTest"`. Expected: PASS.
- [ ] **Step 5: Commit** `Call the warehouse with the api's service login`

### Task 3: Only feeding roles write warehouse feed logs

**Files:**
- Create: `api/src/main/java/com/aquagrow/api/exception/FeedingRoleRequiredException.java`
- Modify: `api/src/main/java/com/aquagrow/api/exception/GlobalExceptionHandler.java`, `api/src/main/java/com/aquagrow/api/service/FeedService.java`
- Modify: `docs/superpowers/plans/warehouse-rollout.md` (step 3: the service login now serves every warehouse call, so feeding fails without it)
- Test: `api/src/test/java/com/aquagrow/api/service/{FeedingRoleTest (new),WarehouseFeedingServiceTest}.java`

**Interfaces:**
- Produces: `FeedingRoleRequiredException extends RuntimeException`, answered as 403 with `ErrorResponse.businessError(message)`. Message: `Only an Admin, Manager, pond manager or feeder can log, change or delete warehouse feed`.

- [ ] **Step 1: Write the failing test** `FeedingRoleTest` (Mockito: a `FeedService` with a mocked `WarehouseFeedingService` set through `setWarehouseFeeding`, authentication put in `SecurityContextHolder`):
  - `aFeedingRoleMayWriteWarehouseFeed`, parameterised over the five roles: create reaches `warehouseFeeding.create`.
  - `othersMayNot`, parameterised over `Operator`, `harvester`, no role, no authentication: with `isSwitchedOn()` true, `createFeedLog`, `createFeedLogsBulk`, `updateFeedLog`, `deleteFeedLog` each throw `FeedingRoleRequiredException` and the mock gets no write.
  - `aLogHoldingWarehouseFeedIsProtectedEvenWhenTheCompanyIsSwitchedOff`: `isSwitchedOn()` false, `isDrawnFromWarehouse(id)` true → update and delete throw.
  - `feedingFromTheFarmsOwnStockIsUnchanged`: both false, role `Operator` → no `FeedingRoleRequiredException`.
  - In `GlobalExceptionHandler`'s terms: the handler method returns status 403 and the message.
- [ ] **Step 2: Run** `./gradlew :api:test --tests "*FeedingRoleTest"`. Expected: FAIL (class missing).
- [ ] **Step 3: Implement** `private static void requireFeedingRole()` in `FeedService`, reading `ROLE_*` authorities from `SecurityContextHolder`, called in each of the four warehouse branches before the warehouse service is used; add the `@ExceptionHandler`.
- [ ] **Step 4: Sign the existing tests in with a role.** `WarehouseFeedingServiceTest.signIn(...)` also sets an authentication with `ROLE_Admin` (on every thread that calls it); `tearDown` clears it.
- [ ] **Step 5: Run** `./gradlew :api:test`. Expected: PASS.
- [ ] **Step 6: Commit** `Limit warehouse feeding to feeding roles`

### Task 4: Verify the whole change

- [ ] **Step 1: Run** `./gradlew build`. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 2: Check** `git diff origin/main --stat`: only `api/`, `warehouse/` and `docs/`.
