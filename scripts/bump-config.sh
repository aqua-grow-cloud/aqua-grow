#!/bin/bash
# Point the cloudpe manifests at new image tags and check that the affected overlays still build.
#   scripts/bump-config.sh <aqua-grow-config checkout> <tag> <service>...
# Services: api, mcp, resource-monitor, frontend.
# A service is skipped when its tag in the config checkout is from a commit that already contains the new one, so
# that a re-run of an older publish does not offer to take it back. ALLOW_DOWNGRADE=true turns that off (rollbacks).
# The commits are looked up in the app repository (APP_REPO, default: the one holding this script), with full history.
set -euo pipefail

CONFIG="${1:?config repo checkout}"
TAG="${2:?image tag}"
shift 2
[ "$#" -gt 0 ] || { echo "no services given" >&2; exit 2; }

REGISTRY="ghcr.io/aqua-grow-cloud"
APP_REPO="${APP_REPO:-$(cd "$(dirname "$0")/.." && pwd)}"
ALLOW_DOWNGRADE="${ALLOW_DOWNGRADE:-false}"

# The commit a YYYYMMDD-<sha7> tag was built from; fails for any other tag and for a commit not in the history.
commit_of() {
  [[ "$1" =~ ^[0-9]{8}-([0-9a-f]{7,40})$ ]] || return 1
  git -C "$APP_REPO" rev-parse --verify --quiet "${BASH_REMATCH[1]}^{commit}"
}

new_commit=""
if [ "$ALLOW_DOWNGRADE" != true ]; then
  # A shallow history would hide that the deployed commit is newer.
  [ "$(git -C "$APP_REPO" rev-parse --is-shallow-repository)" = false ] \
    || { echo "$APP_REPO is a shallow checkout or not a git repository" >&2; exit 1; }
  new_commit="$(commit_of "$TAG")" || { echo "tag $TAG names no commit in $APP_REPO" >&2; exit 1; }
fi

# Succeeds, setting newer, when one of the service's manifests already has the new commit or a later one.
newer_tag_in() {
  local image="$1" current commit status
  shift
  for current in $(grep -ho "$image:[0-9A-Za-z._-]*" "$@" | sed 's/.*://' | sort -u); do
    if ! commit="$(commit_of "$current")"; then
      echo "cannot tell which commit $current is from, replacing it" >&2
      continue
    fi
    status=0
    git -C "$APP_REPO" merge-base --is-ancestor "$new_commit" "$commit" || status=$?
    case "$status" in
      0) newer="$current"; return 0 ;;
      1) ;;
      *) exit "$status" ;;
    esac
  done
  return 1
}

overlay_for() {
  case "$1" in
    api)              echo "apps/api/overlays/cloudpe/api" ;;
    resource-monitor) echo "apps/api/overlays/cloudpe/resource-monitor" ;;
    mcp)              echo "apps/mcp/overlays/cloudpe" ;;
    frontend)         echo "apps/frontend/overlays/cloudpe" ;;
    *) echo "unknown service: $1" >&2; return 1 ;;
  esac
}

for svc in "$@"; do
  overlay="$(overlay_for "$svc")"
  image="$REGISTRY/aqua-grow-$svc"
  files="$(grep -rl --include='*.yaml' "$image:" "$CONFIG/apps" || true)"
  [ -n "$files" ] || { echo "no manifest references $image" >&2; exit 1; }
  # shellcheck disable=SC2086 # one path per word, as in the loop below
  if [ "$ALLOW_DOWNGRADE" != true ] && newer_tag_in "$image" $files; then
    echo "$svc skipped: $newer already contains the commit of $TAG"
    continue
  fi
  for f in $files; do
    sed -E -i.bak "s|(${image}:)[0-9A-Za-z._-]+|\1${TAG}|g" "$f"
    rm -f "$f.bak"
  done
  echo "$svc -> $TAG"
  kustomize build "$CONFIG/$overlay" > /dev/null
  echo "  $overlay builds"
done
