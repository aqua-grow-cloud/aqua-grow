#!/bin/bash
# Point the cloudpe manifests at new image tags and check that the affected overlays still build.
#   scripts/bump-config.sh <aqua-grow-config checkout> <tag> <service>...
# Services: api, mcp, resource-monitor, frontend, warehouse, warehouse-ui.
# The tag is the newTag of the image's `images:` entry in a kustomization.yaml (an entry is `- name:` then its
# keys). A tag written on the image itself (`image: name:tag`, the older layout) is updated too.
# The warehouse and its UI are published before the config repo deploys them: until a manifest there references
# their image, they are skipped with a notice, so that they never hold back the bump of the other services.
set -euo pipefail

CONFIG="${1:?config repo checkout}"
TAG="${2:?image tag}"
shift 2
[ "$#" -gt 0 ] || { echo "no services given" >&2; exit 2; }

REGISTRY="ghcr.io/aqua-grow-cloud"

# set_new_tag <kustomization.yaml> <image>: set newTag in that image's entry, leaving the rest of the file as is.
# Fails when the entry has no newTag.
set_new_tag() {
  awk -v image="$2" -v tag="$TAG" '
    $1 == "-" { ours = ($2 == "name:" && $3 == image) }
    ours && $1 == "newTag:" { sub(/newTag:.*/, "newTag: " tag); done = 1 }
    { print }
    END { exit !done }
  ' "$1" > "$1.new" || { rm -f "$1.new"; echo "$1: no newTag for $2" >&2; return 1; }
  mv "$1.new" "$1"
}

overlay_for() {
  case "$1" in
    api)              echo "apps/api/overlays/cloudpe/api" ;;
    resource-monitor) echo "apps/api/overlays/cloudpe/resource-monitor" ;;
    mcp)              echo "apps/mcp/overlays/cloudpe" ;;
    frontend)         echo "apps/frontend/overlays/cloudpe" ;;
    warehouse)        echo "apps/warehouse/overlays/cloudpe" ;;
    warehouse-ui)     echo "apps/warehouse-ui/overlays/cloudpe" ;;
    *) echo "unknown service: $1" >&2; return 1 ;;
  esac
}

for svc in "$@"; do
  overlay="$(overlay_for "$svc")"
  image="$REGISTRY/aqua-grow-$svc"
  # The image name ends here: aqua-grow-warehouse must not match aqua-grow-warehouse-ui
  end='([^0-9A-Za-z._/-]|$)'
  if ! grep -rqE --include='*.yaml' "$image$end" "$CONFIG/apps"; then
    case "$svc" in
      warehouse|warehouse-ui) echo "$svc is not deployed yet (no manifest references $image), skipped"; continue ;;
      *) echo "no manifest references $image" >&2; exit 1 ;;
    esac
  fi
  tagged="$(grep -rl --include='*.yaml' "$image:" "$CONFIG/apps" || true)"
  for f in $tagged; do
    sed -E -i.bak "s|(${image}:)[0-9A-Za-z._-]+|\1${TAG}|g" "$f"
    rm -f "$f.bak"
  done
  entries="$(grep -rlE --include='kustomization.yaml' "^[[:space:]]*-[[:space:]]+name:[[:space:]]+${image}[[:space:]]*$" "$CONFIG/apps" || true)"
  for f in $entries; do
    set_new_tag "$f" "$image"
  done
  echo "$svc -> $TAG"
  rendered="$(kustomize build "$CONFIG/$overlay")"
  # Without this, a bump that changed nothing the overlay uses would look like a deploy
  if ! grep -qE "image: $image:$TAG\$" <<<"$rendered"; then
    echo "$overlay does not render $image:$TAG" >&2
    exit 1
  fi
  echo "  $overlay renders it"
done
