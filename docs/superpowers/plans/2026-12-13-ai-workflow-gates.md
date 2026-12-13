# AI Workflow Gates Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Failing or untested changes cannot merge, stock and money writes are tested on real PostgreSQL, and agents read one versioned set of rules.

**Architecture:** GitHub branch protection enforces the existing `ci` check. New PostgreSQL tests and a migration check run inside the `backend` job, so `ci` covers them. The workflow documents move into the monorepo.

**Tech Stack:** GitHub Actions, `gh`, Gradle, Spring Boot 4.2.0, Testcontainers 2.0.5 (version from the Boot BOM), PostgreSQL 15, Liquibase.

**Spec:** `docs/superpowers/specs/2026-12-13-ai-workflow-improvements-design.md` (steps 1 to 3 only)

## Global Constraints

- Work in a separate worktree branched from `origin/main`.
- `$OUTER` is the folder that contains the main checkout. It is not in Git.
- Tests use `postgres:15-alpine`, the production major version.
- Never modify an existing Liquibase changeset. No `any` types. No try/catch in controllers.
- Editing `.github/workflows/` is in scope for Task 4 only.
- Never merge a pull request; a human merges. Ask before any change to GitHub settings.
- One pull request per task, in order. Tasks 2 and 3 need Docker.

## Review Focus

- Two requests stocking a new pond and fish type at once: both are kept (Task 2).
- A sub-tenant feeding from its parent's stock: log and deduction are both saved (Task 3).
- A documentation-only pull request, where jobs are skipped: still mergeable (Task 1).
- A changeset reason added to a pull request description after CI failed: CI re-runs (Task 4).
- An offline self-hosted runner: there is a written way to unblock merges (Task 1).

---

### Task 1: Protect `main`

**Files:**
- Create: `scripts/protect-main.sh`
- Create: `docs/ci-gates.md`

**Interfaces:**
- Produces: `main` requires the status check named `ci`.

- [ ] **Step 1: Confirm the current state**

Run: `gh api repos/aqua-grow-cloud/aqua-grow/branches/main/protection`
Expected: `404 Branch not protected`

- [ ] **Step 2: Write `scripts/protect-main.sh`**

It sends this body with `gh api -X PUT repos/aqua-grow-cloud/aqua-grow/branches/main/protection --input -`:

```json
{
  "required_status_checks": { "strict": false, "contexts": ["ci"] },
  "enforce_admins": true,
  "required_pull_request_reviews": { "required_approving_review_count": 0 },
  "required_conversation_resolution": true,
  "restrictions": null,
  "allow_force_pushes": false,
  "allow_deletions": false
}
```

- [ ] **Step 3: Write `docs/ci-gates.md`**

State what is required, why approvals are 0 (no self-approval), and the runner fallback: change the `SELF_HOSTED` repository variable from `true`, re-run the checks, then restore it.

- [ ] **Step 4: Ask the owner for approval, then run the script**

Run: `bash scripts/protect-main.sh`, then the command from Step 1.
Expected: `contexts` is `["ci"]`, `enforce_admins.enabled` is `true`.

- [ ] **Step 5: Commit and open the pull request (this is the documentation-only check)**

```bash
git add scripts/protect-main.sh docs/ci-gates.md docs/superpowers
git commit -m "Protect main and record the merge gates"
```
Expected: `ci` passes with `backend` and `frontend` skipped, and the pull request is mergeable.

- [ ] **Step 6: Prove a failing check blocks**

On a throwaway branch, add a failing assertion to any API test and open a draft pull request.
Run: `gh pr view <number> --json mergeStateStatus` after `ci` finishes.
Expected: `BLOCKED`. Fix the assertion, leave one review comment unresolved, and after `ci` passes expect `BLOCKED` again. Close the pull request and delete the branch.

---

### Task 2: Stock, harvest and batch tests on PostgreSQL

**Files:**
- Modify: `api/build.gradle`
- Create: `api/src/test/java/com/aquagrow/api/support/PostgresTest.java`
- Create: `api/src/test/java/com/aquagrow/api/support/PostgresContainerConfig.java`
- Modify: `api/src/test/java/com/aquagrow/api/service/FishStockPersistenceTest.java`
- Create: `api/src/test/java/com/aquagrow/api/service/BatchPersistenceTest.java`
- Modify: `api/src/main/java/com/aquagrow/api/repository/FishStockBalanceRepository.java`
- Modify: `api/src/main/java/com/aquagrow/api/service/FishStockBalanceService.java` and its mock test

**Interfaces:**
- Produces: `@PostgresTest`, a type annotation that Task 3 reuses.
- Produces: `int FishStockBalanceRepository.upsertBalance(String id, String tenantId, String pondId, String fishTypeId, int delta)`

- [ ] **Step 1: Add test dependencies**

`testImplementation` for `org.springframework.boot:spring-boot-testcontainers`, `org.testcontainers:testcontainers-postgresql` and `org.testcontainers:testcontainers-junit-jupiter`, with no versions.

- [ ] **Step 2: Create the annotation and container**

`PostgresContainerConfig` is a `@TestConfiguration(proxyBeanMethods = false)` with a `@Bean @ServiceConnection PostgreSQLContainer postgres()` using `postgres:15-alpine`.

`@PostgresTest` combines:

```java
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresContainerConfig.class)
@TestPropertySource(properties = {"spring.liquibase.enabled=true", "spring.jpa.hibernate.ddl-auto=validate"})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
```

Services must commit as they do in production, so each test class empties its tables in `@BeforeEach` and reads lazy collections inside a `TransactionTemplate`.

- [ ] **Step 3: Move `FishStockPersistenceTest` to `@PostgresTest`**

Drop `TestEntityManager` and `flushAndClear`. Create a real pond (`status` "Active") and batch in `setUp`. Keep every existing test name and assertion.

- [ ] **Step 4: Write `BatchPersistenceTest`**

```java
void createBatch_persistsBatchEverySeedAndEveryEvent()   // two seeds, 100 and 50: 1 batch, 2 seeds, 2 SEED events, balances 100 and 50
void addFishSeed_persistsTheSeedAndItsEvent()            // add 40: seed count 3, balance 40
void logMortality_persistsTheEvent()                     // 5 from 100: MORTALITY event -5, balance 95
void moveFishSeed_persistsSeedSplitAndBothTransferEvents() // move 10: source seed 90, new seed 10, TRANSFER_OUT -10, TRANSFER_IN +10
```

- [ ] **Step 5: Run them**

Run: `./gradlew :api:test --tests '*PersistenceTest'`
Expected: PASS

- [ ] **Step 6: Prove the gate catches the original bug**

Temporarily remove both `flushAutomatically = true` from `FishStockBalanceRepository`, run Step 5, expect FAIL, then restore.

- [ ] **Step 7: Write the failing concurrency test in `FishStockPersistenceTest`**

`adjustBalance_concurrentFirstStocking_keepsBoth`: two threads released by a latch each add 50 to a pond and fish type with no row. Assert neither throws and the balance is 100. Repeat 20 times with a new pond each time.
Expected: FAIL with a unique constraint violation.

- [ ] **Step 8: Implement `upsertBalance` and use it for positive deltas**

Native query, `@Modifying(flushAutomatically = true, clearAutomatically = true)`:
`INSERT ... ON CONFLICT (pond_id, fish_type_id, tenant_id) DO UPDATE SET balance = fish_stock_balances.balance + excluded.balance`.
`adjustBalance` keeps the guarded update for negative deltas. Update `FishStockBalanceServiceTest` to match.

- [ ] **Step 9: Run all API tests and commit**

Run: `./gradlew :api:test`
Expected: PASS

```bash
git add api
git commit -m "Test stock writes on PostgreSQL and keep concurrent stockings"
```

---

### Task 3: Feed and money tests, and a guard on update queries

**Files:**
- Create: `api/src/test/java/com/aquagrow/api/service/FeedPersistenceTest.java`
- Create: `api/src/test/java/com/aquagrow/api/service/MoneyPersistenceTest.java`
- Create: `api/src/test/java/com/aquagrow/api/repository/ModifyingQueryTest.java`
- Modify: `api/src/main/java/com/aquagrow/api/repository/FeedStockRepository.java`

**Interfaces:**
- Consumes: `@PostgresTest` from Task 2.

- [ ] **Step 1: Write `ModifyingQueryTest`**

`everyModifyingQueryFlushesBeforeItClears`: scan `com.aquagrow.api.repository` for methods annotated `@Modifying`; for each with `clearAutomatically`, assert `flushAutomatically` is true.

- [ ] **Step 2: Run it**

Run: `./gradlew :api:test --tests '*ModifyingQueryTest'`
Expected: FAIL naming `FeedStockRepository.deductStock`

- [ ] **Step 3: Add `flushAutomatically = true` to that method, and re-run**

Expected: PASS

- [ ] **Step 4: Write `FeedPersistenceTest`** (stock starts at 100 kg)

```java
void createFeedLog_persistsLogAndDeductsStock()          // 10 kg: 1 log, stock 90
void createFeedLogsBulk_persistsEveryLogAndDeductsOnce() // 10 + 15: 2 logs, stock 75
void updateFeedLog_persistsAmountAndStock()              // 10 to 25: log 25, stock 75
void deleteFeedLog_removesLogAndRestoresStock()          // 0 logs, stock 100
void createFeedLog_bySubTenant_deductsParentStock()      // log owned by sub-tenant, parent stock 90
void createFeedLog_overStock_savesNothing()              // 101 kg: BusinessException, 0 logs, stock 100
```

- [ ] **Step 5: Write `MoneyPersistenceTest`**

```java
void createSalaryPayment_persistsPaymentAndClearsAdvance() // advance 500: 1 payment, advanceTaken 0.0
void createSalaryPayment_twiceInAMonth_keepsOne()          // second throws BusinessException, 1 payment
void receiveOrder_persistsStatusAndAddsStock()             // 100 + 40: RECEIVED, stock 140
void receiveOrder_twice_addsStockOnce()                    // stock 140
void logExpenditure_persists()                             // 1 row with the given amount
```

- [ ] **Step 6: Run all API tests and commit**

Run: `./gradlew :api:test`
Expected: PASS. A failure here is a real bug: report it before changing production code.

```bash
git add api
git commit -m "Test feed and money writes on PostgreSQL"
```

---

### Task 4: Migration gate

**Files:**
- Create: `scripts/check-changesets.sh`
- Create: `scripts/test-check-changesets.sh`
- Create: `api/src/test/java/com/aquagrow/api/MigrationUpgradeTest.java`
- Modify: `.github/workflows/ci.yml`
- Modify: `docs/ci-gates.md`

**Interfaces:**
- Produces: `scripts/check-changesets.sh <base-ref>`, exit 1 if a changeset present on `<base-ref>` is modified or deleted, unless `PR_BODY` contains a line starting `Changeset-edit-reason:`.
- Produces: `MigrationUpgradeTest`, enabled by the environment variable `MIGRATION_BASE_DIR` (a copy of the base branch's `api/src/main/resources`).

- [ ] **Step 1: Write `scripts/test-check-changesets.sh`**

In a temporary Git repository, assert exit codes: new changeset file 0; edited existing file 1; deleted existing file 1; edited with `PR_BODY='Changeset-edit-reason: x'` 0.

- [ ] **Step 2: Run it**

Run: `bash scripts/test-check-changesets.sh`
Expected: FAIL, script not found

- [ ] **Step 3: Write `scripts/check-changesets.sh` and re-run**

Compare with `git diff --name-status <base-ref>...HEAD -- api/src/main/resources/db/changelog/changesets`; only `A` is free. Expected: PASS

- [ ] **Step 4: Write `MigrationUpgradeTest`**

`currentChangelogUpgradesTheBaseSchema`: on a `postgres:15-alpine` container, run Liquibase `update` from `MIGRATION_BASE_DIR`, then from `src/main/resources`, both with master `db/changelog/db.changelog-master.xml` through `DirectoryResourceAccessor`. Neither may throw.

- [ ] **Step 5: Run it against `origin/main`**

```bash
mkdir -p build/base && git archive origin/main api/src/main/resources | tar -x -C build/base
MIGRATION_BASE_DIR="$PWD/build/base/api/src/main/resources" ./gradlew :api:test --tests '*MigrationUpgradeTest' --rerun-tasks
```
Expected: PASS, 1 test run

- [ ] **Step 6: Wire it into `ci.yml`**

- `pull_request.types`: `[opened, synchronize, reopened, edited]`, so a description change re-runs CI.
- `backend` checkout: `fetch-depth: 0`.
- For pull requests only: run both scripts (`PR_BODY` passed through `env`, never interpolated into the script), extract the base resources as in Step 5 from `origin/${{ github.base_ref }}`, and set `MIGRATION_BASE_DIR` on the existing build step.

- [ ] **Step 7: Verify on a draft pull request**

Edit a comment inside an existing changeset: expect `ci` to fail. Add the reason line to the description: expect CI to re-run and this check to pass. Revert the edit.

- [ ] **Step 8: Document the rule in `docs/ci-gates.md` and commit**

```bash
git add scripts api/src/test .github/workflows/ci.yml docs/ci-gates.md
git commit -m "Gate changeset edits and schema upgrades in CI"
```

---

### Task 5: One source of rules

**Files:**
- Move: `$OUTER/docs/workflow/` (outside the repository) to `docs/workflow/`
- Modify: `AGENTS.md`
- Modify: `$OUTER/AGENTS.md` (outside the repository)
- Create: `.github/CODEOWNERS`

- [ ] **Step 1: Back up the outer folder, then copy it in**

Run: `cp -R $OUTER/docs/workflow $OUTER/backups/workflow-before-move && cp -R $OUTER/docs/workflow docs/workflow`
Run: `diff -r $OUTER/docs/workflow docs/workflow`
Expected: no output

- [ ] **Step 2: Point `AGENTS.md` at the process**

Add a short "Development process" section: follow `docs/workflow/phases/00-orchestrator.md`; merge gates are in `docs/ci-gates.md`.

- [ ] **Step 3: Write `.github/CODEOWNERS`**

Confirm the owner's GitHub login with them first. Cover `/docs/workflow/`, `/api/src/main/resources/db/changelog/`, `/api/src/main/java/com/aquagrow/api/security/` and `/api/src/main/java/com/aquagrow/api/config/SecurityConfig.java`.

- [ ] **Step 4: Commit and open the pull request**

```bash
git add docs/workflow AGENTS.md .github/CODEOWNERS
git commit -m "Version the development workflow with the code"
```

- [ ] **Step 5: After it merges, ask the owner, then retire the outer copies**

Replace `$OUTER/AGENTS.md` with one line pointing to `aqua-grow/AGENTS.md` (keep a copy in `$OUTER/backups/`), and remove `$OUTER/docs/workflow`.
Run: `test -f docs/workflow/README.md && test ! -d $OUTER/docs/workflow`
Expected: exit 0
