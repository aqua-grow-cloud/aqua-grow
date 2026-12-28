#!/bin/bash
# Print, as a JSON array, the services whose source differs from what cloudpe runs.
#   scripts/changed-services.sh <aqua-grow-config checkout> <service>...
# Run from a full clone of this repository, at the commit being published.
# Each service is compared with the commit in its deployed image tag (<date>-<sha>), not with the previous push, so
# a failed publish or an unmerged bump PR loses nothing. When that commit cannot be told, the service is published.
set -euo pipefail

CONFIG="${1:?config repo checkout}"
shift
[ "$#" -gt 0 ] || { echo "no services given" >&2; exit 2; }

. "$(dirname "$0")/overlay-for.sh"

# What goes into a service's image
paths_for() {
  case "$1" in
    frontend|warehouse-ui|finance-ui) echo "$1" ;;
    # api's image also holds the finance and warehouse jars
    api) echo "$1 finance warehouse build-logic gradle gradlew build.gradle settings.gradle gradle.properties docker" ;;
    *) echo "$1 build-logic gradle gradlew build.gradle settings.gradle gradle.properties docker" ;;
  esac
}

changed=()
for svc in "$@"; do
  overlay="$(overlay_for "$svc")"
  image="ghcr.io/aqua-grow-cloud/aqua-grow-$svc"
  sha=""
  if [ -d "$CONFIG/$overlay" ]; then
    rendered="$(kustomize build "$CONFIG/$overlay")"
    sha="$(sed -nE "s|.*image: ${image}:[0-9]{8}-([0-9a-f]{7,40})$|\1|p" <<<"$rendered" | sed -n 1p)"
  fi
  if [ -z "$sha" ] || ! git cat-file -e "$sha^{commit}" 2>/dev/null; then
    echo "$svc: no deployed commit to compare with, publishing" >&2
    changed+=("$svc")
  elif git diff --quiet "$sha" HEAD -- $(paths_for "$svc"); then
    echo "$svc: unchanged since $sha" >&2
  else
    echo "$svc: changed since $sha, publishing" >&2
    changed+=("$svc")
  fi
done

if [ "${#changed[@]}" -eq 0 ]; then
  echo '[]'
else
  printf '%s\n' "${changed[@]}" | jq -Rsc 'split("\n") | map(select(. != ""))'
fi
