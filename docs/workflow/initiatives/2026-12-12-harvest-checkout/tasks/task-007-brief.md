> **Correction, 2026-12-13.** The harvester restriction described here did not work, although its tests passed.
> The rest of actuator and several API paths were also open without sign-in. Fixed in
> [#26](https://github.com/aqua-grow-cloud/aqua-grow/pull/26): a harvester-only account now gets an allow-list
> (harvest logs; read ponds, batches, fish types). `SecurityConfig` is the source of truth.

# Task Brief — STORY-007: `harvester` role authorization (Option B)

- **Story/requirement:** STORY-007, traces to FRS-007, ADR-001.
- **Scope:** `SecurityConfig` gains a `notHarvesterOnly` authorization
  rule applied to `/api/feed-stock/**`, `/api/employees/**`,
  `/api/salary-payments/**`, `/api/suppliers/**` — denies only when a
  request's recognized business roles (`ROLE_`-prefixed authorities) are
  exactly `{ROLE_harvester}`; unaffected otherwise. Harvest-log and
  pond/batch/fish-type read endpoints are untouched (no new allow rule
  needed — they already accept any authenticated user).
- **Tests to write first:** harvester-only denied; harvester+another role
  allowed; no-harvester-role allowed; unauthenticated denied; a non-role
  "scope" authority doesn't count as "another role" (security-relevant
  edge case — getting this wrong would fail open).
- **Definition of done:** new tests pass; full `api` suite green.
