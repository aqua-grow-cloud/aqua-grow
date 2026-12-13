# Merge gates

`main` is protected by `scripts/protect-main.sh`. The rules apply to admins too.

| Rule | Why |
|---|---|
| Changes arrive by pull request | Nothing lands without checks |
| The `ci` check must pass | It covers the backend, container and frontend jobs; a skipped job counts as passed |
| Review conversations must be resolved | Findings are answered before merge |
| No force pushes or branch deletion | History stays intact |

No approvals are required yet, because GitHub does not let an author approve their own pull request.
Raise `required_approving_review_count` once there is a second reviewer or agents open pull requests from a bot account.

## If the self-hosted runner is offline

Jobs stay queued and nothing can merge. In the repository settings, under **Secrets and variables > Actions > Variables**:

1. Change `SELF_HOSTED` from `true` to `false`.
2. Re-run the checks. They now run on GitHub's runners.
3. Set it back to `true` when the runner is healthy.
