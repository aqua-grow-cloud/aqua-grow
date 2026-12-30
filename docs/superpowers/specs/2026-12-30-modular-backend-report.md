# One backend for farm, finance and warehouse: final report

**Status: live since 29 December 2026.** Farm (`api`), finance and warehouse run in one process, and farm calls the
warehouse in Java instead of over REST. The check after a full day is still open, see [Still to check](#still-to-check).

Based on `main` at `2a1cbff` and the live cluster on 30 December 2026, 07:30 UTC.
The plan is `docs/superpowers/plans/2026-12-28-modular-backend.md`; the reasons for this design are in
`docs/superpowers/specs/2026-12-28-modular-backend-assessment.md`.

## Result

| | Before (28 December) | Now |
|---|---|---|
| Backend deployments | 3 | 1 |
| Memory in use | 385 + 369 + 353 = 1,107 MiB | 467 MiB, the highest in its first 10 hours |
| CPU at rest | 2m + 2m + 2m | 3m |
| Memory requested / limit | 768 / 1,536 MiB | 576 / 768 MiB |
| CPU requested / limit | 300m / 1.5 | 100m / 1 |
| Database connections, most / at rest | 30 / 15 | 20 / 4 |
| Images to build | 3 | 1 |
| REST calls between the three | farm to warehouse | none |

Memory use fell by 640 MiB, or 58 %. CPU was only read while the system was nearly idle.

Hosts, paths, response bodies, database schemas and the sign-in rules for people did not change.

## Architecture

Before:

```mermaid
flowchart LR
  H1[api host] --> A[api pod]
  H2[finance-api host] --> F[finance pod]
  H3[warehouse-api host] --> W[warehouse pod]
  A -- "REST, own Keycloak login" --> W
  A --> DB[(PostgreSQL)]
  F --> DB
  W --> DB
```

Now:

```mermaid
flowchart LR
  H1[api host] --> S[Service aqua-grow-backend]
  H2[finance-api host] --> S
  H3[warehouse-api host] --> S
  subgraph P["one pod, one JVM"]
    A["farm :8080"]
    F["finance :8093"]
    W["warehouse :8092"]
    A -- "Java interface" --> W
  end
  S --> A
  S --> F
  S --> W
  A -- "schema public" --> DB[(PostgreSQL)]
  F -- "schema finance" --> DB
  W -- "schema warehouse" --> DB
```

Each module is a Spring application of its own, with its own port, settings, security rules, database user, connection
pool and changelog. So the tenant and token rules of each module stayed as they were. `ModuleLauncher` starts warehouse
and finance before farm, and stops farm first. If one module cannot start, the process ends.

### Modules

Read from the code with Spring Modulith's `Documenter`. It draws only modules with a dependency, so finance is added by
hand: Modulith finds it as the third module, without a dependency in either direction.

```mermaid
flowchart LR
  api -- "depends on warehouse :: contract" --> warehouse
  finance
```

`ModuleBoundariesTest` fails the build if a module uses anything else of another one, if a fourth module appears, or if
a class lies outside the three.

## What moved

| What | From | To |
|---|---|---|
| Finance and warehouse processes | own pods | `api`'s process, switched on by `AQUAGROW_MODULES` |
| Their settings and changelogs | `src/main/resources/` | `src/main/resources/<module>/`; `logicalFilePath` keeps the released identity, so nothing ran again |
| Records that farm may use | `api/warehouse-client` | `warehouse/contract`, with a new interface, `FeedWarehouse` |
| Farm's calls to the warehouse | REST client | `DirectWarehouseClient` in farm, `DirectFeedWarehouse` in the warehouse |

Business logic stayed where it was. Direct calls go through the warehouse's existing controllers, with the same request
keys, refusals and recovery job as before.

**Removed:** farm's REST client and its settings, the finance and warehouse images, Deployments and Services, the
Service `aqua-grow-api`, and the Keycloak client `aqua-grow-api-warehouse` with its secret.
**Kept:** the REST APIs of finance and warehouse, which their web apps use, both database secrets, and all data.

## Changes to the deployment

- One Service, `aqua-grow-backend`, with the ports `farm`, `finance` and `warehouse`. The three ingresses and `mcp` use
  it; hosts stayed. The Deployment and image are still named `aqua-grow-api`.
- `WAREHOUSE_DIRECT=true`. **Never turn it off:** every company would feed from its own stock, without an error.
- Heap limit of 256 MiB for all three together. The process ends when it is full, and Kubernetes starts it again.
- An update starts the new pod first, and the old one keeps answering for 10 s. It has 150 s to stop.
- Smaller connection pools: farm 10, finance 5, warehouse 5. The warehouse gives up a wait for a connection or lock
  after 9 s, before farm's limit of 10 s.

## Releases

Times are UTC, on 29 December 2026 unless stated. They are when the last pull request was merged; it is live a few
minutes later.

| Release | Pull requests | Merged |
|---|---|---|
| 1. One process | aqua-grow#73; config#60 to #64 | 14:05, traffic moved with config#63 at 13:55 |
| 2. Module boundaries | aqua-grow#74; config#65, #66 | 15:11 |
| 3. Direct calls, switched off | aqua-grow#75; config#67 | 18:18 |
| 4. Direct calls on, smaller pools | config#68, #69 | 18:47 and 19:19 |
| 5. Clean-up | aqua-grow#76, #77; config#70 to #73; infrastructure#11 | 19:31 to 21:24, Keycloak on 30 December at 07:30 |

The plan asked for two weeks between releases 4 and 5. The owner chose to go on the same day.

## Tests

| Check | Result |
|---|---|
| `:api:build` at release 5 | 720 tests, 0 failed, 1 skipped (`MigrationUpgradeTest`, which CI runs) |
| Warehouse at release 3 / finance at release 1 | 412 / 291 tests, 0 failed |
| API descriptions | No endpoint changed in any release |
| Two companies in one process | One cannot see or use the other's feed access |
| Process killed in the middle of a feeding | Stock is right again after the restart, and a retry draws nothing twice |
| Feeding saved and undone live, on 29 and 30 December | Records match on both sides, stock is back, nothing pending |
| Moving to one Service and removing the old Deployments | All 117 probes were answered |

Measured with `scripts/measure-backend.sh`: Docker, 768 MiB and 1 CPU for each container, 600 requests in 60 s, none
failed. The first two rows are the middle of three runs, the last is one run.

| | Memory at rest | After the load | p95 |
|---|---|---|---|
| Three services | 960 MiB | 1,075 MiB | 37 ms |
| One process, direct calls (release 3) | 391 MiB | 458 MiB | 30 ms |
| The version that is live now | 390 MiB | 458 MiB | 29 ms |

With the smaller pools and 40 requests a second, 2,400 requests also ran without a failure, on at most 12 connections.

## Still to check

To be filled in after a full day, on the evening of 30 December:

| Check | Expected | Result |
|---|---|---|
| Highest memory | below 650 MiB | open |
| Restarts, errors | none | open |
| Feed draws and returns left pending | none | open |
| Requests that got no database connection in time | none | open |
| Database connections | at most 20, about 4 at rest | open |

## Known limits

- **All three stop together.** An update or a crash of one module now concerns farm, finance and warehouse. They can no
  longer be released one by one.
- **There is no quick way back to three services.** It needs an older image together with the old settings, Deployments,
  Services and Keycloak client, all of it from git history.
- **Keycloak no longer limits farm's calls to the warehouse,** because they use no token. Suspending a company in the
  warehouse still stops its feedings.
- **A feeding is still two database commits,** one on each side. The recovery job settles a crash between them.
- **A full heap ends all three modules,** not only the one that filled it.
- **Farm does not check a token's audience.** Finance and warehouse do. This was so before.
- **Three Spring applications, not one** as the brief describes. Merging them might save another 50 to 100 MB
  (an estimate) but would rewire the tenant and token rules.
- Not tested: higher load on the live system, and the recovery's return of feed and closing of a feed access in the
  combined process. Both are tested on each side separately.

## Follow-ups

1. Stop edits to released finance and warehouse changesets in CI, as for `api`.
2. Recover when a stored feed token no longer works.
3. Remove what nothing uses any more: `warehouse.service-client-id` and the service account rules in the warehouse,
   the roles `wh_read`, `wh_draw`, `wh_return` and `warehouse-system` in Keycloak, and six records in `WarehouseApi`.
   Remove them only if no other system is meant to call the warehouse over REST.
4. Split `CombinedStartTest`, which is long and slow.
