#!/usr/bin/env bash
# Tests scripts/check-changesets.sh in a throwaway Git repository.
set -euo pipefail

SCRIPT="$(cd "$(dirname "$0")" && pwd)/check-changesets.sh"
[ -f "$SCRIPT" ] || { echo "FAIL: $SCRIPT not found"; exit 1; }

REPO="$(mktemp -d)"
trap 'rm -rf "$REPO"' EXIT
DIR=api/src/main/resources/db/changelog/changesets
cd "$REPO"
git init -q -b main
git config user.email test@example.com
git config user.name test
mkdir -p "$DIR"
echo one > "$DIR/01-first.xml"
git add . && git commit -qm base

failures=0
# check <name> <expected exit code> <PR body> <command that changes the branch>
check() {
    git checkout -q -B change main
    eval "$4"
    git add -A && git commit -qm change --allow-empty
    local code=0
    PR_BODY="$3" bash "$SCRIPT" "${BASE:-main}" >/dev/null 2>&1 || code=$?
    if [ "$code" = "$2" ]; then
        echo "ok   $1"
    else
        echo "FAIL $1: expected exit $2, got $code"
        failures=$((failures + 1))
    fi
}

check "a new changeset is allowed"          0 "" "echo two > $DIR/02-second.xml"
check "a change elsewhere is allowed"       0 "" "echo x > other.txt"
check "an edited changeset is refused"      1 "" "echo edited > $DIR/01-first.xml"
check "a deleted changeset is refused"      1 "" "rm $DIR/01-first.xml"
check "a renamed changeset is refused"      1 "" "git mv $DIR/01-first.xml $DIR/01-renamed.xml"
check "a stated reason allows the edit"     0 $'Summary\r\nChangeset-edit-reason: fix a failed backfill\r\n' \
    "echo edited > $DIR/01-first.xml"
check "an empty reason does not"            1 $'Changeset-edit-reason: \r\n' "echo edited > $DIR/01-first.xml"
check "a mention mid-line does not"         1 "add a Changeset-edit-reason: line" "echo edited > $DIR/01-first.xml"
BASE=no-such-ref check "an unknown base ref is an error" 2 "" "echo two > $DIR/02-second.xml"

[ "$failures" = 0 ] || { echo "$failures failed"; exit 1; }
