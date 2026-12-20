#!/usr/bin/env bash
# Tests scripts/bump-config.sh and scripts/publish-baseline.sh in throwaway Git repositories.
set -euo pipefail

SCRIPTS="$(cd "$(dirname "$0")" && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

# kustomize is not what is under test
mkdir "$TMP/bin"
printf '#!/bin/sh\nexit 0\n' > "$TMP/bin/kustomize"
chmod +x "$TMP/bin/kustomize"
export PATH="$TMP/bin:$PATH"

# The app history: old -> new on main, side branching off old.
APP="$TMP/app"
git init -q -b main "$APP"
git -C "$APP" config user.email test@example.com
git -C "$APP" config user.name test
commit() { git -C "$APP" commit -qm "$1" --allow-empty && git -C "$APP" rev-parse HEAD; }
OLD="$(commit old)"
NEW="$(commit new)"
git -C "$APP" checkout -q -b side "$OLD"
SIDE="$(commit side)"
git -C "$APP" checkout -q main

tag() { echo "$1-${2:0:7}"; }

failures=0
ok() { echo "ok   $1"; }
fail() {
    echo "FAIL $1"
    sed 's/^/     /' "$TMP/out"
    failures=$((failures + 1))
}

CONFIG="$TMP/config"
# manifest <service> <tag>
manifest() {
    mkdir -p "$CONFIG/apps/$1"
    echo "          image: ghcr.io/aqua-grow-cloud/aqua-grow-$1:$2" > "$CONFIG/apps/$1/deployment.yaml"
}
deployed() { sed 's/.*://' "$CONFIG/apps/$1/deployment.yaml"; }
# bump <tag> <service>...
bump() {
    local code=0
    APP_REPO="${APP_REPO:-$APP}" bash "$SCRIPTS/bump-config.sh" "$CONFIG" "$@" > "$TMP/out" 2>&1 || code=$?
    return "$code"
}

# check <name> <deployed tag> <new tag> <expected tag afterwards>
check() {
    rm -rf "$CONFIG"
    manifest api "$2"
    if bump "$3" api && [ "$(deployed api)" = "$4" ]; then ok "$1"; else fail "$1"; fi
}

check "a newer commit is deployed"            "$(tag 20261201 "$OLD")" "$(tag 20261202 "$NEW")" "$(tag 20261202 "$NEW")"
check "an older commit is skipped"            "$(tag 20261201 "$NEW")" "$(tag 20261202 "$OLD")" "$(tag 20261201 "$NEW")"
check "the same commit is skipped"            "$(tag 20261201 "$NEW")" "$(tag 20261202 "$NEW")" "$(tag 20261201 "$NEW")"
check "a diverged commit is deployed"         "$(tag 20261201 "$SIDE")" "$(tag 20261202 "$NEW")" "$(tag 20261202 "$NEW")"
check "a tag without a commit is replaced"    "20261014-0945"           "$(tag 20261202 "$OLD")" "$(tag 20261202 "$OLD")"
check "a commit missing from history is replaced" "20261201-fffffff"    "$(tag 20261202 "$OLD")" "$(tag 20261202 "$OLD")"
ALLOW_DOWNGRADE=true check "a rollback is deployed when asked for" \
    "$(tag 20261201 "$NEW")" "$(tag 20261202 "$OLD")" "$(tag 20261202 "$OLD")"

rm -rf "$CONFIG"
manifest api "$(tag 20261201 "$NEW")"
manifest mcp "$(tag 20261201 "$OLD")"
if bump "$(tag 20261202 "$OLD")" api mcp && grep -q "api skipped" "$TMP/out" \
    && [ "$(deployed api)" = "$(tag 20261201 "$NEW")" ]; then
    ok "a skip is reported and names the service"
else
    fail "a skip is reported and names the service"
fi
manifest mcp "$(tag 20261201 "$OLD")"
if bump "$(tag 20261202 "$NEW")" api mcp && [ "$(deployed mcp)" = "$(tag 20261202 "$NEW")" ]; then
    ok "a skipped service does not hold back the others"
else
    fail "a skipped service does not hold back the others"
fi

manifest api "$(tag 20261201 "$NEW")"
if ! bump 20261202-fffffff api && [ "$(deployed api)" = "$(tag 20261201 "$NEW")" ]; then
    ok "a new tag that names no commit is an error"
else
    fail "a new tag that names no commit is an error"
fi

git clone -q --depth 1 "file://$APP" "$TMP/shallow"
if ! APP_REPO="$TMP/shallow" bump "$(tag 20261202 "$NEW")" api && grep -q shallow "$TMP/out"; then
    ok "a shallow app checkout is an error"
else
    fail "a shallow app checkout is an error"
fi

# baseline <name> <expected sha> <candidate shas, newest first>; HEAD is NEW
baseline() {
    local got
    got="$(cd "$APP" && bash "$SCRIPTS/publish-baseline.sh" <<<"$3" 2> "$TMP/out")" || got="exit $?"
    if [ "$got" = "$2" ]; then ok "$1"; else echo "got: $got" >> "$TMP/out"; fail "$1"; fi
}
baseline "the latest successful publish is the baseline" "$NEW" "$NEW"$'\n'"$OLD"
baseline "a commit that is not in HEAD's history is passed over" "$OLD" "$SIDE"$'\n'"$OLD"
baseline "a commit that is gone is passed over" "$OLD" "ffffffffffffffffffffffffffffffffffffffff"$'\n'"$OLD"
baseline "no successful publish means no baseline" "" ""

[ "$failures" = 0 ] || { echo "$failures failed"; exit 1; }
