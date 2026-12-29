# One backend for farm, finance and warehouse: assessment

Phase 1 of the modular monolith brief: what exists, what clashes, and how to combine it.
**Status: approach B chosen on 28 December 2026. No code has been moved.** The plan is
`docs/superpowers/plans/2026-12-28-modular-backend.md`.

Based on `main` at `d69eb54` and the live cluster on 28 December 2026.
"Farm" is the module that is called `api` in the code.

## Summary

- The three services use the same Java, Spring Boot and libraries, and the same database server. Nothing has to be upgraded.
- They clash in 12 places if they share one Spring context. Two of those could show one company another's data.
- Running them in one process has been measured at **474 MB against 1,151 MB** (in `2026-12-28-combined-api.md`, see
  Sources). That needs no shared Spring context.
- **Recommended:** one process with three Spring contexts, Modulith boundary tests, and direct Java calls instead of
  REST between farm and warehouse.

## Today

| | Farm (`api`) | Finance | Warehouse |
|---|---|---|---|
| Java files (main) | 127 + 8 in `warehouse-client` | 124 | 109 |
| Endpoints | 120 | 38 | 48 |
| Tables mapped | 21 | 14 | 11 |
| Tests | 595 | 210 | 286 |
| Port | 8080 | 8093 | 8092 |
| Public address | `api.aqua-grow.cloud` | `finance-api.aqua-grow.cloud` | `warehouse-api.aqua-grow.cloud` |
| Memory now | 385 MiB | 369 MiB | 353 MiB |
| CPU now | 2m | 2m | 2m |
| Database user | `aquagrow` | `aquagrow_finance` | `aquagrow_warehouse` |
| Schema | `public` | `finance` | `warehouse` |
| Pool (max / idle) | 10 / 5 | 10 / 5 | 10 / 5 |
| Token audience checked | none | `aqua-grow-finance` | `aqua-grow-warehouse`, and the client (`azp`) |
| Who may call | any app role; harvesters only some paths | `Admin`, `Manager` | operator roles, or farm's service account |
| Company taken from | `tenant_id` | `tenant_id` | the parent company, or headers from farm |
| Scheduled jobs | feed draw recovery, access closing | purge of old request keys | purge of old request keys |

Endpoints, tables and tests were counted by script from annotations, so treat them as close, not exact.

- **Shared stack:** Spring Boot 4.2.0, Java 21, Liquibase, Log4j2, springdoc. Spring Modulith 2.2.0 is built on Boot 4.2.0.
- **Build:** Gradle, not Maven. The `pom.xml` in the brief becomes a Gradle module.
- **Database:** one PostgreSQL 15 database, three schemas, three users. No transaction crosses services, and no service
  reads another's tables while running. The one-time copy scripts do.
- **Calls between services:** only farm to warehouse, over REST, with farm's own Keycloak client. Browsers call finance
  directly. `mcp` calls farm by its Kubernetes name.
- **Events:** farm publishes some, for itself only. Nothing is published between services.
- **Kubernetes:** one replica each, no autoscaler or network policy, `maxSurge: 1`. Each API already has its own ingress,
  which routes the whole host. CORS is set on farm's ingress as well as in all three applications.

## What clashes in one Spring context

| # | Clash | If missed |
|---|---|---|
| 1 | `TenantSessionInitializer` in finance and warehouse each sets the tenant filter on **every** entity manager factory | The last one wins: **a module can run without its tenant filter** |
| 2 | Warehouse's `OperatorScope` takes the first open database session on the thread | It can switch the filter off or on for **another module's session** |
| 3 | `TenantFilter` and two `CallerFilter`s run on every request | Farm's refuses warehouse operators whose token has no `tenant_id` |
| 4 | Three security setups with different audiences, roles and clients | A token for one module is accepted by another |
| 5 | Same paths: `/api/employees` (farm, finance) and `/api/me` (finance, warehouse) | The application does not start |
| 6 | About 30 class names repeat, 12 of them Spring beans (`EmployeeController`, `IdempotencyService`, ...) | Bean name conflicts |
| 7 | Entities named `Employee`, `Supplier` and `IdempotencyRecord` repeat, each in its own schema | Mapping errors, so each module needs its own entity manager factory |
| 8 | Finance and warehouse both have `db/changelog/changesets/01-schema.xml`; all three have the same master path | The wrong changelog runs, or **released changes run again**, because the path is part of a change's identity |
| 9 | Three `GlobalExceptionHandler`s that apply to all controllers | Error responses change |
| 10 | Two `Clock` beans, from `FINANCE_TIME_ZONE` and `WAREHOUSE_TIME_ZONE` | Wrong "today" if the zones ever differ |
| 11 | Global settings: page size up to 10,000, SQL logging, open sessions, CORS origins, actuator exposure | Farm's settings leak into the others |
| 12 | One `application.properties` and one `log4j2-spring.xml` path | Only one is found |

With three contexts in one process, 1, 3 to 7 and 9 to 11 do not arise. Points 8 and 12 need their own resource folders
either way. Point 2 needs a test as soon as farm calls the warehouse directly.

## What must stay as it is

**The feed draw protocol.** Farm stores a pending draw, asks the warehouse, then saves the feeding. A job undoes draws
that got no answer. In one process the network failure goes away, but a crash between two database commits does not. So
the direct call keeps the request keys, the stored request and the recovery job. Merging both into one transaction would
be a redesign and is not part of this.

**Three database users.** They stop code in one module from writing another's tables. One shared pool would remove that
for at most 10 fewer idle connections. Keep three pools and make them smaller, for example 5 / 1 each, after checking under load.

**Paths.** The brief's `/api/finance/**` style would break every client. Hosts already tell the APIs apart.

## Approaches

| | A. One process, three contexts | B. A plus module boundaries and direct calls | C. One Spring context |
|---|---|---|---|
| Memory | 474 MB measured | About the same | Perhaps 50-100 MB less (estimate, not measured) |
| Tenant and token rules | Untouched | Untouched | Rewired: clashes 1 to 4 |
| REST between modules | Stays, on localhost | Gone | Gone |
| Modulith verification | No | Yes | Yes |
| Spring events between modules | No | Needs a small bridge; nothing uses one today | Yes |
| Splitting a module out again | Easy | Easy | Harder |
| Work | Small | Medium | Large |

**Chosen: B, with A as its first release.** A frees the memory soonest and every part of it is needed for B anyway.
C carries the brief's risk to tenant isolation for a small further gain. Measure after B, and do C only if that gain matters.

B differs from the brief in one point: it is one Spring Boot process and one deployment, but three Spring contexts.

### Target

```
api.aqua-grow.cloud ───────────▶ 8080 ┐
finance-api.aqua-grow.cloud ───▶ 8093 ├─ one Service, one pod, one JVM
warehouse-api.aqua-grow.cloud ─▶ 8092 ┘
                                   farm ──(Java interface)──▶ warehouse
                                   finance ── no dependency on either
                                   each: own context, security, pool, schema, changelog
```

- Allowed module dependencies: farm to warehouse's public interface. Nothing else.
- One Kubernetes Service with three named ports. The old Service names stay until every caller has moved.
- The three ingresses keep their hosts, TLS and annotations. Only the backend changes.
- The three web apps do not change.

## Steps

| Step | Result | Going back |
|---|---|---|
| 0. Rollout fix in the config repo: stop the old copy first, reserve real memory | No more two copies on a full node | Revert |
| 1. Own resource folder per module; test that released changes do not run again | Services still separate | Revert |
| 2. Start finance and warehouse inside `api`, switched off by default | Same behaviour | Leave the switch off |
| 3. Switch on, compare with the old pods, then move traffic | Memory freed | Point the Services back |
| 4. Modulith verification test in CI | Boundaries enforced | Remove the test |
| 5. Direct calls from farm to warehouse behind the existing client's interface | No internal REST | Setting to use REST again |
| 6. Remove old Deployments, images and farm's Keycloak client | Clean-up | Not simple, so last |

Steps 0 to 3 are planned in detail in `2026-12-28-combined-api.md`, steps 4 to 6 and corrections to the first ones in
`2026-12-28-modular-backend.md`.

**Before the finance switch:** do steps 1 to 3 while finance is empty, then rehearse the switch on the new setup.

## Tests that decide each release

- The existing tests of each module pass unchanged.
- Each port serves only its own endpoints; its OpenAPI document equals the one from before.
- A token for one module is refused by another as today. Farm checks no audience today, and that stays.
- Company A cannot read or change company B's records, in each module, including a warehouse call made while serving farm.
- On a database made by the separate services, no changelog runs again.
- Feeding from the warehouse, undoing it, and stopping the process halfway end with matching records.
- Memory at rest and under the same load, before and after; restart time; one failed module stops the process.

## Risks

| Risk | Handling |
|---|---|
| All three fail and restart together | Accepted with this brief. The warehouse also serves outside companies, so agree on it knowingly |
| One pod holds three database passwords | Accepted, or keep the warehouse separate |
| Old and new running side by side fills `node-0` again | Do step 0 first and switch outside working hours |
| The 474 MB comes from Docker with light requests | Allow 500-600 MB; check for a day before moving traffic |
| The warehouse was made a separate service on 19 December for its own releases and access rules, and finance on 27 December for its own API | Access rules stay; separate releases are lost |

## Not checked

- Load beyond today's traffic, and the combined process in production.
- The saving of approach C.

## Sources

- `docs/superpowers/plans/2026-12-28-combined-api.md`, an uncommitted plan in the `combined-api` worktree, for the
  combined measurement. It was not repeated here.
- Clashes: read from the code. Memory and connections: read from the live cluster.
