#!/bin/bash
# Pick the commit a publish compares against: the first of the given commits that is in HEAD's history.
#   scripts/publish-baseline.sh < head SHAs of the successful Publish runs, newest first
# Prints nothing when there is none, which means: build everything.
set -euo pipefail

while IFS= read -r sha; do
  [ -n "$sha" ] || continue
  # fails as well for a commit that is gone
  if git merge-base --is-ancestor "$sha" HEAD 2>/dev/null; then
    echo "$sha"
    exit 0
  fi
done
