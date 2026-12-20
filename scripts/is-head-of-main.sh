#!/bin/bash
# Print true when the commit is still the head of main on origin, false when main has moved past it.
#   scripts/is-head-of-main.sh <commit sha>
set -euo pipefail

SHA="${1:?commit sha}"
head="$(git ls-remote --exit-code origin refs/heads/main)"
head="${head%%[[:space:]]*}"
if [ "$head" = "$SHA" ]; then echo true; else echo false; fi
