#!/usr/bin/env bash
# Tests scripts/is-head-of-main.sh, and that scripts/bump-config.sh takes every service a publish builds, in both
# layouts of the config repo. Needs kustomize.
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

# fixture <layout> <service>...: a config repo at $CONFIG holding those services, at the paths the real one uses.
# "tagged" writes the tag on the image; "kustomize" leaves the image untagged and sets newTag in the overlay.
CONFIG="$TMP/config"
overlay_of() {
    case "$1" in
        api|resource-monitor) echo "apps/api/overlays/cloudpe/$1" ;;
        *) echo "apps/$1/overlays/cloudpe" ;;
    esac
}
fixture() {
    local layout="$1" svc overlay image suffix
    shift
    rm -rf "$CONFIG"
    for svc in "$@"; do
        overlay="$CONFIG/$(overlay_of "$svc")"
        image="ghcr.io/aqua-grow-cloud/aqua-grow-$svc"
        suffix=""
        [ "$layout" = tagged ] && suffix=":20261001-0945"
        mkdir -p "$overlay" "$CONFIG/apps/base-$svc"
        printf 'apiVersion: v1\nkind: Pod\nmetadata:\n  name: %s\nspec:\n  containers:\n    - name: app\n      image: %s\n' \
            "$svc" "$image$suffix" > "$CONFIG/apps/base-$svc/pod.yaml"
        printf 'resources:\n  - pod.yaml\n' > "$CONFIG/apps/base-$svc/kustomization.yaml"
        # as many ../ as the overlay is deep
        printf 'resources:\n  - %s\n' "$(overlay_of "$svc" | sed 's|[^/]*|..|g')/apps/base-$svc" \
            > "$overlay/kustomization.yaml"
        if [ "$layout" = kustomize ]; then
            printf 'images:\n  - name: %s\n    newTag: 20261001-0945\n' "$image" >> "$overlay/kustomization.yaml"
        fi
    done
}
# How many of the services' overlays render their image at $TAG
rendered() {
    local svc n=0
    for svc in "$@"; do
        if kustomize build "$CONFIG/$(overlay_of "$svc")" | grep -q "image: ghcr.io/aqua-grow-cloud/aqua-grow-$svc:$TAG\$"; then
            n=$((n + 1))
        fi
    done
    echo "$n"
}
bump() { bash "$SCRIPTS/bump-config.sh" "$CONFIG" "$TAG" "$@" > "$TMP/out" 2>&1; }

WITHOUT_WAREHOUSE="api mcp resource-monitor frontend"
TAG=20261220-abcdef0
# shellcheck disable=SC2086 # one service per word, here and below
for layout in tagged kustomize; do
    fixture "$layout" $SERVICES
    if [ -n "$SERVICES" ] && bump $SERVICES && [ "$(rendered $SERVICES)" = "$(wc -w <<<"$SERVICES" | tr -d ' ')" ]; then
        ok "$layout: every service a publish builds is bumped"
    else
        fail "$layout: every service a publish builds is bumped"
    fi

    # Until the config repo has the warehouse's manifests, its two services are skipped and the others still bumped.
    fixture "$layout" $WITHOUT_WAREHOUSE
    if bump $SERVICES && [ "$(rendered $WITHOUT_WAREHOUSE)" = 4 ]; then
        ok "$layout: services without a manifest yet do not hold back the others"
    else
        fail "$layout: services without a manifest yet do not hold back the others"
    fi
done

fixture kustomize warehouse warehouse-ui
if bump warehouse && [ "$(TAG=20261001-0945; rendered warehouse-ui)" = 1 ]; then
    ok "bumping the warehouse leaves the warehouse UI alone"
else
    fail "bumping the warehouse leaves the warehouse UI alone"
fi

# A manifest that names the image but holds no tag to update must not pass as "not deployed yet"
fixture kustomize warehouse
printf 'resources:\n  - ../../../base-warehouse\n' > "$CONFIG/$(overlay_of warehouse)/kustomization.yaml"
if bump warehouse; then
    fail "an image with no tag to set is an error"
else
    ok "an image with no tag to set is an error"
fi

[ "$failures" = 0 ] || { echo "$failures failed"; exit 1; }
