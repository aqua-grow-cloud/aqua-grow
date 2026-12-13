#!/usr/bin/env bash
# Applies the merge gates to main. Needs `gh` signed in with admin rights on the repository.
# What each rule is for: docs/ci-gates.md
set -euo pipefail

REPO="${1:-aqua-grow-cloud/aqua-grow}"

gh api -X PUT "repos/${REPO}/branches/main/protection" --input - <<'JSON'
{
  "required_status_checks": { "strict": false, "contexts": ["ci"] },
  "enforce_admins": true,
  "required_pull_request_reviews": { "required_approving_review_count": 0 },
  "required_conversation_resolution": true,
  "restrictions": null,
  "allow_force_pushes": false,
  "allow_deletions": false
}
JSON
