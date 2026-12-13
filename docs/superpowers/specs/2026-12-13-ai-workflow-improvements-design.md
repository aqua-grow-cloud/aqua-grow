# Improving the AI feature-development workflow

Date: 2026-12-13 | Status: draft, awaiting owner approval

## Intent

Agent-built work should not be able to reach production broken, without making small changes slow.

What prompted this (the harvest checkout release):

- #14 merged with the `frontend` check failing and four review comments open. #15 merged while checks were still running.
- Batch creation and other stock writes were silently discarded. Service tests mocked the database, so nothing caught it.
- The automatic review once failed by exceeding its 15-turn limit.
- `docs/workflow` is outside the Git repository, and the outer and inner `AGENTS.md` disagree.
- `main` has no branch protection or rulesets.

## Goals

- A failing, unfinished or unreviewed change cannot merge.
- Writes to stock and money are tested against real PostgreSQL.
- One versioned set of rules that every agent reads.
- Process effort proportional to risk.

## Non-goals and anti-goals

- No custom orchestration bot or new CI platform.
- Not proving that documents are good; reviewers judge that.
- A failure would be: gates that block routine work so often that people bypass them.

## Approaches considered

| Approach | Trade-off |
|---|---|
| A. Enforce in GitHub and CI (**chosen**) | Cannot be talked around by an agent; needs CI and settings upkeep |
| B. Stricter instructions for agents | Cheap, but only asks for compliance, which is what failed |
| C. Custom gate service that tracks the 14 phases | Most complete, but a new system to build and run for a small team |

## Design

### Step 1: Block bad merges

Protect `main`: require a pull request, require the `ci` check, require resolved conversations, block force pushes, include admins.
No required approvals until a second reviewer or a bot author account exists, because GitHub does not allow self-approval.

Done when: a pull request with a failing `ci` check, or an open conversation, cannot be merged by the owner.

### Step 2: Test what really runs

- Run stock, harvest, batch and money service tests against real PostgreSQL (Testcontainers), with transactions committing as in production.
- Add a CI job that applies all Liquibase changesets to an empty database, and then the new ones on top of `main`'s schema.
- Fail the job if a changeset that is already on `main` was modified, unless the pull request says why.

Done when: reintroducing the old balance query (no flush before clear) makes `ci` fail.

### Step 3: One source of rules

- Move `docs/workflow` into the `aqua-grow` repository.
- Replace the outer `AGENTS.md` with a pointer to `aqua-grow/AGENTS.md`.
- Add `CODEOWNERS` for `docs/workflow`, Liquibase changesets and security code. It takes effect once approvals are required.

Done when: a session started in either folder is led to the same rules.

### Step 4: Size the process

| Change | Required |
|---|---|
| Small fix | Tests and review |
| Feature | Short spec, task list, tests and review |
| Data model, money, stock or security | The full phase set and owner approval |

The highest matching row applies.

### Step 5: Reliable review

Raise the review job's turn limit above 15. After it has completed reliably on several pull requests, make it a required check.

### Step 6: Safer release

Before the `cloudpe` bump is merged: take a database backup, and run a smoke test (create a batch, record and delete a harvest, then check stock)
against the built API image with a throwaway PostgreSQL in CI. The release workflows show no pre-production environment, so this does not assume one.

## Order

Steps 1 to 3 first. Steps 4 to 6 follow once those are in use.

## Constraints and risks

- With `ci` required, an offline self-hosted Mac runner blocks every merge. Fallback: change the `SELF_HOSTED` repository variable from `true` so jobs use GitHub runners.
- Real-database tests make CI slower.
- Step 3 moves files; links to `docs/workflow` in the outer folder need updating.

## Left to the builder

Test class layout, the Testcontainers setup, job names, and the exact turn limit.

## Calls to check

- No required approvals at first.
- The fallback runner relies on `SELF_HOSTED` behaving as the CI file suggests; verify before relying on it.
