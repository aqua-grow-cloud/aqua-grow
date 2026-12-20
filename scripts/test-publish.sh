#!/usr/bin/env bash
# Tests scripts/is-head-of-main.sh, and that scripts/bump-config.sh takes every service a publish builds.
set -euo pipefail

SCRIPTS="$(cd "$(dirname "$0")" && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

failures=0
ok() { echo "ok   $1"; }
fail() {
    echo "FAIL $1"
    sed 's/^/     /' "$TMP/out"
    failures=$((failures + 1))
}

# An origin with two commits on main, and a clone of it standing in for the workflow's checkout.
ORIGIN="$TMP/origin"
git init -q -b main "$ORIGIN"
git -C "$ORIGIN" config user.email test@example.com
git -C "$ORIGIN" config user.name test
commit() { git -C "$ORIGIN" commit -qm "$1" --allow-empty && git -C "$ORIGIN" rev-parse HEAD; }
OLD="$(commit old)"
git clone -q "file://$ORIGIN" "$TMP/checkout"

# head_check <name> <commit> <expected output, or "error">
head_check() {
    local got
    got="$(cd "$TMP/checkout" && bash "$SCRIPTS/is-head-of-main.sh" "$2" 2> "$TMP/out")" || got=error
    if [ "$got" = "$3" ]; then ok "$1"; else echo "got: $got" >> "$TMP/out"; fail "$1"; fi
}

head_check "the head of main may bump"                 "$OLD" true
NEW="$(commit new)"
head_check "a commit main has moved past may not"      "$OLD" false
head_check "the new head is seen without a new fetch"  "$NEW" true
git -C "$TMP/checkout" remote set-url origin "file://$TMP/gone"
head_check "an unreachable origin is an error"         "$NEW" error

# The services publish.yml builds, so that this test follows the workflow.
SERVICES="$(sed -n "s/^ *services='\[\(.*\)\]'.*/\1/p" "$SCRIPTS/../.github/workflows/publish.yml" | tr -d '"' | tr ',' ' ')"
# warehouse-ui is added only when WAREHOUSE_PUBLIC_URL is set; it must be bumped then too
SERVICES="${SERVICES:+$SERVICES warehouse-ui}"

# kustomize is not what is under test
mkdir "$TMP/bin"
printf '#!/bin/sh\nexit 0\n' > "$TMP/bin/kustomize"
chmod +x "$TMP/bin/kustomize"

CONFIG="$TMP/config"
TAG=20261220-abcdef0
for svc in $SERVICES; do
    mkdir -p "$CONFIG/apps/$svc"
    echo "          image: ghcr.io/aqua-grow-cloud/aqua-grow-$svc:20261001-0945" > "$CONFIG/apps/$svc/deployment.yaml"
done
bumped() { grep -rh "image:" "$CONFIG" | grep -c ":$TAG\$" || true; }

# shellcheck disable=SC2086 # one service per word
if [ -n "$SERVICES" ] && PATH="$TMP/bin:$PATH" bash "$SCRIPTS/bump-config.sh" "$CONFIG" "$TAG" $SERVICES > "$TMP/out" 2>&1 \
    && [ "$(bumped)" = "$(wc -w <<<"$SERVICES" | tr -d ' ')" ]; then
    ok "every service a publish builds is bumped"
else
    fail "every service a publish builds is bumped"
fi

# Until the config repo has the warehouse's manifests, its two services are skipped and the others still bumped.
rm -rf "$CONFIG/apps/warehouse" "$CONFIG/apps/warehouse-ui"
TAG=20261221-fedcba9
# shellcheck disable=SC2086 # one service per word
if PATH="$TMP/bin:$PATH" bash "$SCRIPTS/bump-config.sh" "$CONFIG" "$TAG" $SERVICES > "$TMP/out" 2>&1 \
    && [ "$(bumped)" = 4 ]; then
    ok "services without a manifest yet do not hold back the others"
else
    fail "services without a manifest yet do not hold back the others"
fi

[ "$failures" = 0 ] || { echo "$failures failed"; exit 1; }
