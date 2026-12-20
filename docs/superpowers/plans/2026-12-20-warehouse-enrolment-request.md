# Warehouse Enrollment Request Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A farm's Admin or Manager asks to enroll with the feed warehouse from Aqua Grow; the operator approves or rejects.

**Architecture:** Two new values of `CompanyStatus` (`REQUESTED`, `REJECTED`) in `warehouse`; `api` forwards the request with the user's login, as it does for feed access; each web app gets a small piece of UI. No schema change.

**Tech Stack:** Spring Boot 4.2 / Java 21, Vue 3 + Vuetify + TanStack Query, JUnit 5, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-20-warehouse-enrolment-request-design.md`

## Global Constraints

- Branch `feature/warehouse-enrolment-request`, one pull request, never merge.
- Code identifiers use the codebase's spelling `enrol`; UI text uses "Enroll" only where new, matching the surrounding screen's spelling (the warehouse UI says "Enrol").
- `REQUESTED` and `REJECTED` behave like not enrolled everywhere except the card and the operator's list.
- Roles that may ask: `Admin`, `Manager`. Status values are at most 20 characters.
- Tests use `@MockitoBean`; controllers have no try/catch; TypeScript has no `any`.

## Review Focus

- A `REQUESTED` company calls feed access, availability or draw: refused with "not enrolled".
- The operator switches on or suspends a `REQUESTED`/`REJECTED` company: refused.
- Two users of one company ask at once: one record, neither sees a server error.
- A sub-company asks: the record is the parent's id.
- The card is asked for while the warehouse is down: it says so and offers no button.

---

### Task 1: Warehouse statuses, request and decisions

**Files:**
- Modify: `warehouse/.../model/CompanyStatus.java`, `service/CompanyService.java`, `controller/OperatorCompanyController.java`, `config/SecurityConfig.java`
- Create: `controller/EnrolmentController.java`, `dto/EnrolmentRequest.java`
- Test: `warehouse/src/test/java/com/aquagrow/warehouse/` beside the existing company tests

**Interfaces — Produces:**
- `POST /api/enrolment` `{ "name": string }` (not blank, max 255) → `MeResponse(status)`; roles Admin or Manager, never the system login.
- `POST /api/operator/companies/{companyId}/approve` and `/reject` → `CompanyResponse`.
- `Company CompanyService.request(String name)`, `approve(String companyId)`, `reject(String companyId)`.

- [ ] Write failing tests, one per row of the spec's Rules table and per first four Review Focus lines, plus: an Operator-role login gets 403 from `POST /api/enrolment`.
- [ ] Run `./gradlew :warehouse:test`; expect the new tests to fail.
- [ ] Implement. `requireEnrolled` allows only `ENROLLED` and `ACTIVE`, with "Your company is not enrolled with the warehouse" for `REQUESTED` and `REJECTED`. `switchOn` and `suspend` refuse `REQUESTED` and `REJECTED` with "This company is not enrolled". `enrol` accepts `SUSPENDED`, `REQUESTED` and `REJECTED`. `request` on a concurrent insert answers with the existing record.
- [ ] Run `./gradlew :warehouse:test`; expect all to pass. Commit.

### Task 2: api forwards the request

**Files:**
- Modify: `api/.../warehouse/WarehouseClient.java`, `WarehouseApi.java`, `CompanyFeedStatusService.java`, `service/FeedAccessService.java`, `controller/FeedAccessController.java`, `config/SecurityConfig.java`, `dto/FeedAccessOverview.java` (comment)
- Create: `api/.../dto/EnrolmentRequest.java`
- Test: beside the existing feed access tests

**Interfaces:**
- Consumes: Task 1's `POST /api/enrolment`.
- Produces: `POST /api/feed-access/enrolment` `{ "name": string }` → `FeedAccessOverview`. Overview gains `String companyName` (the login's `parent_tenant_name`, else `tenant_name`, else null). `String WarehouseClient.requestEnrolment(String name)`.

- [ ] Failing tests: overview for `REQUESTED` and `REJECTED` has `enrolled=false`, `switchedOn=false`, no availability, and the status; a successful request is visible in the next overview without waiting for `status-cache-ttl`; Operator-role gets 403; no warehouse configured gives a `BusinessException`.
- [ ] Run `./gradlew :api:test`; expect failures.
- [ ] Implement. `enrolled` is true only for `ENROLLED`, `ACTIVE`, `SUSPENDED`. After the warehouse answers, record the answer in `FeedCompanyStatusRepository`. The path is already covered by `WarehousePaths` (`/api/feed-access/**`).
- [ ] Run `./gradlew :api:test`; expect pass. Commit.

### Task 3: Aqua Grow card

**Files:**
- Create: `frontend/src/features/operations/components/WarehouseEnrolmentCard.vue` and `.test.ts`
- Modify: `frontend/src/features/batches/api/feedAccess.ts` (statuses, `configured`, `companyName`, `useRequestEnrolment`), `features/operations/DashboardPage.vue`

**Interfaces — Consumes:** Task 2's endpoint and overview.

- [ ] Failing tests: hidden when not configured, and for a non-manager; `NOT_ENROLLED` and `REJECTED` show the name field and button; the name is prefilled from `companyName`; submitting posts `{ name }`; `REQUESTED` shows "Waiting for the warehouse to approve"; unreachable shows "The feed warehouse cannot be reached." and no button.
- [ ] Run `cd frontend && npm test -- --run`; expect failures.
- [ ] Implement, then run `npm test -- --run` and `npm run build`; expect pass. Commit.

### Task 4: Warehouse UI decisions

**Files:**
- Modify: `warehouse-ui/src/api/types.ts`, `features/companies/CompaniesPage.vue`, `features/companies/api/companiesApi.ts`
- Test: `features/companies/CompaniesPage.test.ts`

**Interfaces — Consumes:** Task 1's approve and reject.

- [ ] Failing tests: a `REQUESTED` company shows "Requested" with Approve and Reject and no Switch on or Suspend; each button posts to its path after confirmation; a `REJECTED` company shows "Rejected" with Enrol only.
- [ ] Run `cd warehouse-ui && npm test -- --run`; expect failures.
- [ ] Implement, then run `npm test -- --run` and `npm run build`; expect pass. Commit.

### Finish

- [ ] Add a short note to section 4 of `docs/superpowers/plans/warehouse-rollout.md`: a company can ask from its dashboard, and the operator approves under Companies.
- [ ] `./gradlew build`, then open the pull request. Note the new endpoint for the API contract.
