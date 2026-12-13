#!/usr/bin/env bash
# Usage: check-changesets.sh <base-ref>
# Fails if a Liquibase changeset that exists on <base-ref> is edited, renamed or deleted by this branch,
# or if the master changelog no longer includes it in the same order.
# A pull request that has to do so says why: a line in PR_BODY starting "Changeset-edit-reason:".
# Exit codes: 0 allowed, 1 refused, 2 the comparison could not be made.
set -euo pipefail

BASE="${1:?usage: check-changesets.sh <base-ref>}"
DIR=api/src/main/resources/db/changelog/changesets
MASTER=api/src/main/resources/db/changelog/db.changelog-master.xml

# The include elements of the master changelog at a commit, in order, ignoring commented-out ones.
includes() {
    git show "$1:$MASTER" | awk '
        { text = text $0 "\n" }
        END {
            while ((start = index(text, "<!--"))) {
                rest = substr(text, start + 4)
                end = index(rest, "-->")
                text = substr(text, 1, start - 1) (end ? substr(rest, end + 3) : "")
            }
            printf "%s", text
        }' | { grep -oE '<include[^>]*>' || true; }
}

changed="$(git diff --no-renames --name-status "${BASE}...HEAD" -- "$DIR")" || exit 2
touched="$(printf '%s\n' "$changed" | awk 'NF && $1 != "A"')"

base_commit="$(git merge-base "$BASE" HEAD)" || exit 2
before="$(includes "$base_commit")" || exit 2
after="$(includes HEAD)" || exit 2
# A line only on the base side of the diff is an include that was removed or moved.
dropped="$(diff <(printf '%s\n' "$before") <(printf '%s\n' "$after") | grep '^<' || true)"
touched="$(printf '%s\n%s\n' "$touched" "$dropped" | sed '/^$/d')"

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
