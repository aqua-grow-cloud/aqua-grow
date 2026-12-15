# Merge gates

`main` is protected by `scripts/protect-main.sh`. The rules apply to admins too.

| Rule | Why |
|---|---|
| Changes arrive by pull request | Nothing lands without checks |
| The `ci` check must pass | It covers the backend (api, mcp and resource-monitor build in parallel), container and frontend jobs; a skipped job counts as passed |
| Review conversations must be resolved | Findings are answered before merge |
| No force pushes or branch deletion | History stays intact |

No approvals are required yet, because GitHub does not let an author approve their own pull request.
Raise `required_approving_review_count` once there is a second reviewer or agents open pull requests from a bot account.

## Database changesets

Databases that already ran a changeset never run it again, so a released one is not edited: add a new changeset.
On every pull request that touches the backend, the `backend (api)` job:

1. fails if a changeset on the base branch is edited, renamed or deleted, or is removed from or moved within
   `db.changelog-master.xml` (`scripts/check-changesets.sh`);
2. builds the base branch's schema on an empty PostgreSQL 15 and applies the pull request's changelog on top
   (`MigrationUpgradeTest`).

If a released changeset must change, add a line to the pull request description, which re-runs the checks:

    Changeset-edit-reason: <why>

The upgrade still fails on the changed checksum unless the changeset also declares `validCheckSum`.
Changeset 26 already declares `ANY`, so for it the reason line is the only guard.
The upgrade runs on an empty schema, so it does not catch a change that only fails on existing rows.

## If the self-hosted runner is offline

Jobs stay queued and nothing can merge. In the repository settings, under **Secrets and variables > Actions > Variables**:

1. Change `SELF_HOSTED` from `true` to `false`.
2. Re-run the checks. They now run on GitHub's runners.
3. Set it back to `true` when the runner is healthy.
