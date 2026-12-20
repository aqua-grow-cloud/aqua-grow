# Feed warehouse rollout

How to put the feed warehouse into service and move companies onto it, in order. Until step 6 nothing changes for
any farm: with `WAREHOUSE_URL` unset, or a company not switched on, `api` feeds from the company's own stock as today.

Spec: `docs/superpowers/specs/2026-12-19-feed-warehouse-service-design.md`.

## 1. Deployment repository (`aqua-grow-cloud/aqua-grow-config`)

This repository does not change the deployment repository. Someone with access to it makes these changes.

### Images

`publish.yml` pushes `ghcr.io/aqua-grow-cloud/aqua-grow-warehouse` when `warehouse/` (or the shared Gradle and
Docker files) changes, and `ghcr.io/aqua-grow-cloud/aqua-grow-warehouse-ui` when `warehouse-ui/` changes. The first
publish runs after this change merges.

- The UI's address of the warehouse is baked in at build time. Set the repository variable
  **`WAREHOUSE_PUBLIC_URL`** (Settings > Secrets and variables > Actions > Variables) to the warehouse's public URL,
  for example `https://warehouse-api.aqua-grow.cloud`, before the UI can be published. Without it the UI image is
  not built at all, because it would call `http://localhost:8092`. After setting it, publish the UI once by merging
  any change under `warehouse-ui/` (or build it by hand with
  `docker build --build-arg VITE_WAREHOUSE_URL=<url> warehouse-ui`).
- New GHCR packages start private. Give the cluster's pull secret access to both packages, or make them public like
  the existing images.
- `scripts/bump-config.sh` skips `warehouse` and `warehouse-ui` with a notice until a manifest in the deployment
  repository references their image, so their publishing never holds back `api`, `mcp` or `frontend`. Once the
  manifests exist, every publish bumps them like the others. The script then builds these overlays, so put them
  there (or change `overlay_for` in the script to match):
  - `apps/warehouse/overlays/cloudpe`
  - `apps/warehouse-ui/overlays/cloudpe`

### Warehouse service

A Deployment and Service for `aqua-grow-warehouse`, container port **8092**, health probes on
`/actuator/health/liveness` and `/actuator/health/readiness`, and an ingress for its public URL (the value of
`WAREHOUSE_PUBLIC_URL`). One replica is enough; it is safe to run more.

Settings (environment variables):

| Name | Required | Value |
|---|---|---|
| `WAREHOUSE_OPERATOR_TENANT_ID` | yes, no default | The tenant id of the warehouse operator, the tenant whose suppliers, orders and stock are copied in step 3 |
| `WAREHOUSE_TIME_ZONE` | yes, no default | The zone whose calendar decides "today" for daily maximums and access dates, such as `Africa/Johannesburg` |
| `SPRING_DATASOURCE_URL` | yes | The same database as `api`, for example `jdbc:postgresql://<host>:5432/aquagrow` |
| `SPRING_DATASOURCE_USERNAME` | yes | The warehouse's database user (below) |
| `SPRING_DATASOURCE_PASSWORD` | yes, from a secret | Its password |
| `CORS_ALLOWED_ORIGINS` | yes in production | The warehouse UI's origin, for example `https://warehouse.aqua-grow.cloud` (default `*`) |
| `JWT_ISSUER_URI` | default fits | `https://sso.aqua-grow.cloud/realms/aqua-grow` |
| `JWT_JWK_SET_URI` | default fits | `https://sso.aqua-grow.cloud/realms/aqua-grow/protocol/openid-connect/certs` |
| `WAREHOUSE_CLIENT_ID` | default fits | `aqua-grow-warehouse`, the Keycloak client of step 2 |
| `SERVER_PORT` | default fits | `8092` |
| `LOGGING_LEVEL_ROOT`, `LOGGING_LEVEL_COM_AQUAGROW_WAREHOUSE` | optional | `INFO` |

The service refuses to start without `WAREHOUSE_OPERATOR_TENANT_ID` and `WAREHOUSE_TIME_ZONE`.

### Warehouse UI

A Deployment, Service and ingress for `aqua-grow-warehouse-ui` (nginx, container port **80**) at its own host, for
example `https://warehouse.aqua-grow.cloud`. It needs no settings at run time.

### Database user

The warehouse shares `api`'s PostgreSQL database and keeps its tables in the schema `warehouse`. Its Liquibase
bookkeeping is in `public`, as `warehouse_databasechangelog` and `warehouse_databasechangeloglock`. As a database
administrator:

```sql
CREATE ROLE aquagrow_warehouse LOGIN PASSWORD '<from the secret>';
CREATE SCHEMA IF NOT EXISTS warehouse AUTHORIZATION aquagrow_warehouse;
GRANT CREATE ON SCHEMA public TO aquagrow_warehouse;   -- only for its two Liquibase tables
```

It needs nothing of `api`'s tables. The copy in step 3 reads `api`'s tables and writes the warehouse's, so it runs
as a user that can do both (the database owner).

### api

`api` keeps today's behaviour until `WAREHOUSE_URL` is set. Add to its deployment:

| Name | Value |
|---|---|
| `WAREHOUSE_URL` | The warehouse's address as `api` reaches it, for example `http://aqua-grow-warehouse:8092` inside the cluster |
| `WAREHOUSE_SYSTEM_CLIENT_ID` | The `api` service client of step 2 |
| `WAREHOUSE_SYSTEM_CLIENT_SECRET` | Its secret, from a secret |
| `WAREHOUSE_SYSTEM_TOKEN_URI` | Optional; defaults to `${JWT_ISSUER_URI}/protocol/openid-connect/token` |

`warehouse.status-cache-ttl` (default 60 seconds) is how long `api` trusts the warehouse's last answer on whether a
company is switched on, so a switch on or suspend takes effect within that time.

## 2. Keycloak (realm `aqua-grow`)

1. **Roles.** Create the realm roles `warehouse-admin` (the operator's people) and `warehouse-system` (`api`'s own
   login). They may instead be client roles of `aqua-grow-warehouse`; roles of the same names on any other client
   do not count.
2. **Client `aqua-grow-warehouse`** for the warehouse UI: OpenID Connect, public client, standard flow, PKCE `S256`.
   Valid redirect URIs `https://<warehouse UI host>/*`, web origins `https://<warehouse UI host>`. Give it the same
   mappers or client scopes as the Aqua Grow frontend's client, so its tokens carry `tenant_id`, `tenant_name`,
   `parent_tenant_id` and `parent_tenant_name`.
3. **`api`'s service client**, for example `aqua-grow-api-warehouse`: confidential, client authentication on,
   service accounts on, standard flow off. Assign `warehouse-system` to its service account. Put its id and secret in
   `WAREHOUSE_SYSTEM_CLIENT_ID` and `WAREHOUSE_SYSTEM_CLIENT_SECRET`. It can only give feed back and close access,
   never draw.
4. **Operator users.** Give `warehouse-admin` to the operator's people. Their tokens must carry
   `tenant_id` = `WAREHOUSE_OPERATOR_TENANT_ID` (or that tenant as `parent_tenant_id`).

Deploy the warehouse, the UI and the `api` settings now. Check that the operator can sign in to the warehouse UI.

## 3. Copy the operator's records

`scripts/warehouse-copy.sql` copies the operator tenant's suppliers, feed orders and feed stock from `api` into the
warehouse. Run it after the warehouse has started once (its changelog creates the tables), at a quiet time, and
tell the operator to keep their stock, suppliers and orders only in the warehouse from then on.

```bash
psql "$DATABASE_URL" -v operator=<WAREHOUSE_OPERATOR_TENANT_ID> -f scripts/warehouse-copy.sql
```

- `api` stores its times without a zone, in the JVM's zone. The api image sets no `TZ`, so the script reads them as
  UTC. If `api`'s deployment sets `TZ` or `-Duser.timezone`, pass that zone: `-v source_tz=Africa/Johannesburg`.
- It runs in one transaction and copies all or nothing. It stops if any of the operator's stock rows is in a unit
  other than kg, or a feed type's stock adds up to less than zero: correct those rows in Aqua Grow and run it again.
- Feed types that differ only in case or surrounding spaces (`Grower 3mm`, `grower 3mm `) become one stock item with
  their stock added up and the larger threshold.
- It only adds what the warehouse does not have yet, so it is safe to run again: a second run adds suppliers,
  orders and feed types that are new in `api` and leaves every row already in the warehouse as it is, including
  those the operator has changed. It does not carry over later changes to rows it already copied.
- Copied orders keep their status. Their stock is already in the copied stock, so a received order is not added
  twice; a pending or confirmed order adds its stock when the operator receives it in the warehouse.

It prints the counts, including how many stock items have no selling price.

**Set a selling price on every stock item** in the warehouse UI (Stock). An item without one cannot be drawn: a
switched-on company's feed log for it is refused. Prices per company are optional and override it.

## 4. Enrol each company

In the warehouse UI, Companies: enter the company's tenant id and name. The company id is the account's
`parent_tenant_id`, or its `tenant_id` when it has no parent. Once enrolled, the company still feeds from its own
stock, and its batches can now ask the warehouse for feed in Aqua Grow.

## 5. Approve the running batches

Each of the company's running batches requests feed access in Aqua Grow (the batch's feed access). In the warehouse
UI, Access, approve each request with its feed types, daily maximum in kg and validity dates. Check that every running batch has approved
access before the next step, or that batch cannot log feed once the company is switched on.

## 6. Switch the company on

In the warehouse UI, Companies, switch the company on. Within `warehouse.status-cache-ttl` (60 seconds) `api` draws
the company's new feed logs from the warehouse and no longer uses its own stock. Its own stock, suppliers and orders
stay in Aqua Grow, unused. Feed logs from before the switch can still be edited or deleted without a token and do
not move warehouse stock.

Check by logging a small feeding for one batch and seeing the issue in the warehouse UI's usage and stock movements.

## Switching a company back

In the warehouse UI, Companies, **suspend** the company. `api` reads `SUSPENDED` as not switched on (within 60
seconds) and the company feeds from its own stock again, **as it was last recorded before switch-on**: the feed
drawn from the warehouse meanwhile was never taken from it. Correct its stock in Aqua Grow if needed.

While suspended:

- Its batches cannot request access or draw from the warehouse.
- Editing or deleting a feed log that drew from the warehouse gives that feed back to the warehouse and does not
  touch the company's own stock. New logs, and logs from its own stock, follow its own stock again.

To bring it back: check its batches' access and switch it on again (or enrol it again first, which returns it to
enrolled under the name given).

Leave `WAREHOUSE_URL` set while any company has feed logs drawn from the warehouse. Unsetting it puts every company
back on its own stock at once, but `api` then no longer knows which logs drew from the warehouse: editing or
deleting one would change the company's own stock instead of giving the feed back, and unfinished draws and returns
are no longer recovered. Suspend companies instead; unset `WAREHOUSE_URL` only as a last resort.
