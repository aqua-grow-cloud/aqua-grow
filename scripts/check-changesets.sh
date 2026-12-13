#!/usr/bin/env bash
# Usage: check-changesets.sh <base-ref>
# Fails if a Liquibase changeset that exists on <base-ref> is edited, renamed or deleted by this branch.
# A pull request that has to do so says why: a line in PR_BODY starting "Changeset-edit-reason:".
# Exit codes: 0 allowed, 1 refused, 2 the comparison could not be made.
set -euo pipefail

BASE="${1:?usage: check-changesets.sh <base-ref>}"
DIR=api/src/main/resources/db/changelog/changesets

changed="$(git diff --no-renames --name-status "${BASE}...HEAD" -- "$DIR")" || exit 2
touched="$(printf '%s\n' "$changed" | awk 'NF && $1 != "A"')"

if [ -z "$touched" ]; then
    echo "No released changeset is changed."
    exit 0
fi

printf 'Released changesets changed by this branch:\n%s\n' "$touched"

if printf '%s\n' "${PR_BODY:-}" | grep -qE '^Changeset-edit-reason:[[:space:]]*[^[:space:]]'; then
    echo "Allowed: the pull request states a reason."
    exit 0
fi

cat <<'MESSAGE'
Databases that already ran a changeset do not run it again, so add a new changeset instead.
If it really must change, add a line to the pull request description:
Changeset-edit-reason: <why>
MESSAGE
exit 1
