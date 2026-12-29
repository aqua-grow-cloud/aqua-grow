# Feed warehouse rollout

How to put the feed warehouse into service and move companies onto it, in order. Until step 6 nothing changes for
any farm: with `WAREHOUSE_URL` unset and `WAREHOUSE_DIRECT` off, or a company not switched on, `api` feeds from the
company's own stock as today.

Spec: `docs/superpowers/specs/2026-12-19-feed-warehouse-service-design.md`, and for how `api` signs in
`docs/superpowers/specs/2026-12-23-warehouse-service-account-design.md`.

## Upgrading a running warehouse to the service account

`api` now makes every warehouse call with its service account, and the warehouse accepts company calls from nothing
else. In this order:

1. **Keycloak first.** Apply `keycloak-base`, then `keycloak-tenants`, in `aqua-grow-infrastructure`. This adds the
   `wh_read`, `wh_draw` and `wh_return` client roles to the service account, the `aqua-grow-warehouse` audience to
   both warehouse clients, and the `wh-operator` role. The running versions are not affected.
2. Check a token of the service client: `aud` holds `aqua-grow-warehouse`, `azp` is the client's id, and
   `resource_access.aqua-grow-warehouse.roles` holds the three roles.
3. **Release `api` and the warehouse together.** While only one of them is updated, draws and other company calls
   are refused; the same request can be sent again afterwards. Operators signed in to the warehouse UI may have to
   sign in again to get a token with the new audience.

No deployment settings change: the defaults match the Terraform, and the client secret stays in the same Secret.

## 1. Deployment repository (`aqua-grow-cloud/aqua-grow-config`)

This repository does not change the deployment repository. Someone with access to it makes these changes.

### Images

Every run of `publish.yml` pushes `ghcr.io/aqua-grow-cloud/aqua-grow-warehouse` with the other services, and
`ghcr.io/aqua-grow-cloud/aqua-grow-warehouse-ui` once `WAREHOUSE_PUBLIC_URL` is set (below). The first publish runs
after this change merges.

- The UI's address of the warehouse is baked in at build time. Set the repository variable
  **`WAREHOUSE_PUBLIC_URL`** (Settings > Secrets and variables > Actions > Variables) to the warehouse's public URL,
  for example `https://warehouse-api.aqua-grow.cloud`, before the UI can be published. Without it the UI image is
  not built at all, because it would call `http://localhost:8092`. After setting it, run Publish by hand (Actions > Publish > Run workflow) or merge
  anything (or build it with `docker build --build-arg VITE_WAREHOUSE_URL=<url> warehouse-ui`).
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
| `WAREHOUSE_JWT_AUDIENCE` | default fits | `aqua-grow-warehouse`; tokens without it are refused |
| `WAREHOUSE_SERVICE_CLIENT_ID` | default fits | `aqua-grow-api-warehouse`, the only client that may act for a company |
| `WAREHOUSE_ALLOWED_CLIENTS` | default fits | The two clients above; tokens issued to any other are refused |
| `SERVER_PORT` | default fits | `8092` |
| `LOGGING_LEVEL_ROOT`, `LOGGING_LEVEL_COM_AQUAGROW_WAREHOUSE` | optional | `INFO` |

The service refuses to start without `WAREHOUSE_OPERATOR_TENANT_ID` and `WAREHOUSE_TIME_ZONE`.

### Warehouse UI

A Deployment, Service and ingress for `aqua-grow-warehouse-ui` (nginx, container port **80**) at its own host, for
example `https://warehouse.aqua-grow.cloud`. It needs no settings at run time.

### Database user

The warehouse shares `api`'s PostgreSQL database and keeps its tables in the schema `warehouse`, which its own user
owns. Its Liquibase bookkeeping is in `public`, as `warehouse_databasechangelog` and `warehouse_databasechangeloglock`.

Before the warehouse first starts, run `scripts/warehouse-db-user.sql` as `api`'s database user (the owner of the
database and of `api`'s tables, with `CREATEROLE`; a superuser works too). `$API_DATABASE_URL` is a libpq
connection URI for that user, for example `postgresql://<api user>:<password>@<host>:5432/<database>`:

```bash
psql "$API_DATABASE_URL" -v warehouse_password=<from the secret> -f scripts/warehouse-db-user.sql
```

It runs, in one transaction:

```sql
CREATE ROLE aquagrow_warehouse LOGIN PASSWORD '<warehouse_password>';
GRANT aquagrow_warehouse TO CURRENT_USER;          -- PostgreSQL 15: only a member may give a role a schema
CREATE SCHEMA warehouse AUTHORIZATION aquagrow_warehouse;
GRANT CREATE ON DATABASE <this database> TO aquagrow_warehouse;  -- its changelog's CREATE SCHEMA IF NOT EXISTS needs it
GRANT USAGE, CREATE ON SCHEMA public TO aquagrow_warehouse;      -- only for its two Liquibase tables
GRANT SELECT ON public.suppliers, public.supplier_feed_types, public.feed_orders, public.feed_stock
    TO aquagrow_warehouse;                                       -- only for the copy in step 3
```

`WarehouseDatabaseUserTest` checks this on PostgreSQL 15 with a database owner that is not a superuser: after the
script, the warehouse's changelog and the copy both run as `aquagrow_warehouse`. The warehouse never changes `api`'s tables; it may only read the four the copy needs. After the copy you may
take that back:

```sql
REVOKE SELECT ON public.suppliers, public.supplier_feed_types, public.feed_orders, public.feed_stock
    FROM aquagrow_warehouse;
```

### api

`api` keeps today's behaviour until `WAREHOUSE_URL` is set or `WAREHOUSE_DIRECT` is `true`. Add to its deployment:

| Name | Value |
|---|---|
| `WAREHOUSE_URL` | The warehouse's address as `api` reaches it, for example `http://aqua-grow-warehouse:8092` inside the cluster |
| `WAREHOUSE_SYSTEM_CLIENT_ID` | The `api` service client of step 2 |
| `WAREHOUSE_SYSTEM_CLIENT_SECRET` | Its secret, from a secret |
| `WAREHOUSE_SYSTEM_TOKEN_URI` | Optional; defaults to `${JWT_ISSUER_URI}/protocol/openid-connect/token` |
| `WAREHOUSE_CONNECT_TIMEOUT`, `WAREHOUSE_READ_TIMEOUT` | Optional; `3s`, `10s` |
| `WAREHOUSE_TOKEN_REFRESH_MARGIN` | Optional; `30s` before expiry |
| `WAREHOUSE_MAX_ATTEMPTS` | Optional; `2` tries of a call that is safe to repeat |
| `WAREHOUSE_DIRECT` | Optional; `false`. `true`: `api` calls the warehouse in its own process instead of over REST. Needs `warehouse` in `AQUAGROW_MODULES`, otherwise `api` does not start. The URL and the service client are then not used; keep them set as the way back (below) |

`warehouse.status-cache-ttl` (default 60 seconds) is how long `api` trusts the warehouse's last answer on whether a
company is switched on, so a switch on or suspend takes effect within that time.

**Going back from direct calls.** First check that `WAREHOUSE_URL`, `WAREHOUSE_SYSTEM_CLIENT_ID` and
`WAREHOUSE_SYSTEM_CLIENT_SECRET` are still set. Then set `WAREHOUSE_DIRECT=false` and restart `api`. Pending draws
carry on under the same keys. Without the URL `api` still starts, but every company silently goes back to its own
stock, the recovery of unfinished draws and returns stops, and editing or deleting a log drawn from the warehouse
changes the company's own stock instead. Without the service login every warehouse call fails.

**Keycloak does not limit direct calls.** They use no token, so removing `wh_draw`, `wh_return` or `wh_read` from the
service client, or disabling that client, does not stop them. Turning `WAREHOUSE_DIRECT` off does: calls then go over
REST, where Keycloak applies again. To stop one company from drawing, suspend it in the warehouse.

## 2. Keycloak (realm `aqua-grow`)

Terraform in `aqua-grow-infrastructure` (`keycloak-base/warehouse.tf`) creates all of this:

1. **Roles.** Realm roles `warehouse-admin` (every operator screen) and `wh-operator` (orders feed only). Client roles
   `wh_read`, `wh_draw` and `wh_return` on `aqua-grow-warehouse`. Roles of the same names on any other client do not
   count.
2. **Client `aqua-grow-warehouse`** for the warehouse UI: public client, standard flow, PKCE `S256`, with an audience
   mapper for itself.
3. **`api`'s service client** `aqua-grow-api-warehouse`: confidential, service accounts only, with an audience mapper
   for `aqua-grow-warehouse` and the three client roles on its service account. Its secret goes in
   `WAREHOUSE_SYSTEM_CLIENT_SECRET`. **One account serves every company, and `api` says which: keep the secret as
   carefully as every company's data.**
4. **Operator users** (`keycloak-tenants/warehouse-operators.tf`, variable `warehouse_operators`): `wh-operator`,
   with no company, so the farm api refuses them. Set a temporary password for each in the Keycloak console. A
   `warehouse-admin` who also farms keeps `tenant_id` = `WAREHOUSE_OPERATOR_TENANT_ID`.

Deploy the warehouse, the UI and the `api` settings now. Check that the operator can sign in to the warehouse UI.

## 3. Copy the operator's records

`scripts/warehouse-copy.sql` copies the operator tenant's suppliers, feed orders and feed stock from `api` into the
warehouse.

**Until the copy has run, nobody uses Stock or Orders in the warehouse UI** (no orders received, no stock
adjusted, no feed types created). The copy adds stock only for feed types the warehouse does not have yet, so stock
entered there first is not merged with what it copies. From the copy on, the operator keeps their stock, suppliers
and orders only in the warehouse, and no longer in Aqua Grow.

1. **Confirm which account holds the operator's records.** In Aqua Grow the operator's stock, suppliers and orders
   belong to one account's `tenant_id`, which may be a sub-account rather than the company. Look before copying:

   ```sql
   SELECT tenant_id, count(*) FROM feed_stock GROUP BY tenant_id;
   SELECT tenant_id, count(*) FROM suppliers GROUP BY tenant_id;
   SELECT tenant_id, count(*) FROM feed_orders GROUP BY tenant_id;
   ```

   The account with the operator's records is the one to pass as `operator`. It should be the same value as
   `WAREHOUSE_OPERATOR_TENANT_ID`, which the warehouse stamps on everything it creates; if not, settle that first.
2. Run the copy, after the warehouse has started once (its changelog creates the tables), as `aquagrow_warehouse`.
   `$WAREHOUSE_DATABASE_URL` is a libpq connection URI for that user, the same database and password as the
   warehouse's `SPRING_DATASOURCE_*` settings, for example
   `postgresql://aquagrow_warehouse:<password>@<host>:5432/<database>`:

   ```bash
   psql "$WAREHOUSE_DATABASE_URL" -v operator=<tenant id> -f scripts/warehouse-copy.sql
   ```

- `api` stores its times without a zone, in the JVM's zone. The api image sets no `TZ`, so the script reads them as
  UTC. If `api`'s deployment sets `TZ` or `-Duser.timezone`, pass that zone: `-v source_tz=Africa/Johannesburg`.
- It runs in one transaction and copies all or nothing. It stops if any of the operator's stock rows is in a unit
  other than kg, or a feed type's stock adds up to less than zero: correct those rows in Aqua Grow and run it again.
- Feed types that differ only in case or surrounding spaces (`Grower 3mm`, `grower 3mm `) become one stock item with
  their stock added up and the larger threshold.
- It only adds what the warehouse does not have yet, so it is safe to run again: a second run adds suppliers,
  orders and feed types that are new in `api` and leaves every row already in the warehouse as it is, including
  those the operator has changed. It does not carry over later changes to rows it already copied, and it brings
  back any supplier or order the operator has deleted in the warehouse since.
- Copied orders keep their status. Their stock is already in the copied stock, so a received order is not added
  twice; a pending or confirmed order adds its stock when the operator receives it in the warehouse.
- **STOCK NOT COPIED.** If the warehouse already had a stock item for a feed type, the script copies none of that
  feed type's stock and does not add it to the item. It lists each such feed type at the end, with its kg in Aqua
  Grow (`api_kg`) and in the warehouse (`warehouse_kg`). For each one, count what is really on the shelf and correct
  the warehouse with a stock adjustment (Stock, adjust, with a reason such as "Stock from Aqua Grow"). On a first run
  this list should be empty; a second run lists every feed type the first one copied, which needs nothing.

It prints the counts, including how many stock items have no selling price.

**Set a selling price on every stock item** in the warehouse UI (Stock). An item without one cannot be drawn: a
switched-on company's feed log for it is refused. Prices per company are optional and override it.

### The operator's own farm

This applies when the operator is also a company that farms, and `operator` above is its company id (step 4). Until it
is switched on, its feedings still come off the stock in Aqua Grow that was just copied, not off the warehouse's, so
the warehouse shows more than is on the shelf. Once the prices are set:

1. Take this company through steps 4 to 6 first, before any other, without waiting between the copy and the switch.
2. A minute after switching it on (`warehouse.status-cache-ttl`), list what its stock in Aqua Grow has changed by since
   the copy, as `aquagrow_warehouse` (before revoking its grants on `api`'s tables):

   ```sql
   SELECT i.feed_type, a.kg - coalesce(m.delta_kg, 0) AS adjust_kg
   FROM (SELECT lower(btrim(feed_type, E' \t\r\n')) AS feed_key, sum(round(current_stock::numeric, 3)) AS kg
         FROM public.feed_stock WHERE tenant_id = '<operator tenant id>' GROUP BY 1) a
   JOIN warehouse.stock_items i ON i.feed_key = a.feed_key
   LEFT JOIN warehouse.stock_movements m
          ON m.stock_item_id = i.id AND m.reference = 'Opening stock copied from Aqua Grow'
   WHERE a.kg <> coalesce(m.delta_kg, 0);
   ```

3. Enter each `adjust_kg` (negative for feed used) as a stock adjustment in the warehouse UI (Stock, adjust). For a
   feed type listed under STOCK NOT COPIED, count the shelf instead, as above.

## 4. Enrol each company

A company's Admin or Manager can ask from the dashboard in Aqua Grow (**Feed warehouse**); approve or reject it in the
warehouse UI under Companies. Or enrol it yourself:

In the warehouse UI, Companies: enter the company's tenant id and name. The company id is the account's
`parent_tenant_id`, or its `tenant_id` when it has no parent. Once enrolled, the company still feeds from its own
stock, and its batches can now ask the warehouse for feed in Aqua Grow.

## 5. Approve the running batches

Each of the company's running batches requests feed access in Aqua Grow (the batch's feed access). In the warehouse
UI, Access, approve each request with its feed types, daily maximum in kg and validity dates. Check that every
running batch has approved access before the next step, or that batch cannot log feed once the company is switched
on (see Running it).

## 6. Switch the company on

In the warehouse UI, Companies, switch the company on. Within `warehouse.status-cache-ttl` (60 seconds) `api` draws
the company's new feed logs from the warehouse and no longer uses its own stock. Its own stock, suppliers and orders
stay in Aqua Grow, unused. Feed logs from before the switch can still be edited or deleted without a token and do
not move warehouse stock.

Check by logging a small feeding for one batch and seeing the issue in the warehouse UI's usage and stock movements.

## Running it

A switched-on company logs feed only through access the operator approved. Without it, its feed logs are refused,
so keep these up:

- **Before switching a company on,** check for each of its running batches that its approved access is valid today
  (validity is checked against each feeding's date) and covers every feed type the farm actually logs for it, and
  that each of those feed types has stock in the warehouse and a selling price.
- **New batches.** A batch stocked after switch-on has no access. A farm user requests it in Aqua Grow (the batch's
  feed access) and the operator approves it in the warehouse UI before the batch's first feeding.
- **Renewals and changes.** A batch can have only one open access: while its approved access is unexpired, the
  warehouse refuses a new request ("This batch already has an open request for feed") and Aqua Grow does not offer
  the button. As soon as a new request is made, `api` draws for the batch only through it, so the batch cannot log
  feed again until the operator approves it, and only for dates the new access covers. There are two ways:
  - *After it ends.* The day after the last valid date (in `WAREHOUSE_TIME_ZONE`) the access counts as expired and
    the farm can request again. Log every feeding up to the last valid date first. The operator approves the new
    request before that day's feeding is logged; until then the farm's feed logs are refused.
  - *Before it ends, or to add a feed type or raise the daily maximum.* An approved access cannot be changed. The
    operator revokes it in the warehouse UI (Access), the farm requests access again with what it needs, and the
    operator approves. The batch cannot draw between the revoke and the approval, so do it when no feeding is
    being logged, with all feedings up to then already logged.

  Watch the validity dates in the warehouse UI, Access, and plan each renewal with the farm.
- **Stock.** A feed type that runs out, or has no selling price, cannot be drawn. Keep thresholds set so low stock
  shows in time, and price every new feed type before farms use it.
- **Warehouse outage.** While the warehouse is down, switched-on companies cannot log feed. For a short outage, let
  the farms log the missed feedings afterwards with their real dates. A past date is accepted only when it lies
  within the validity of the batch's latest access request, approved and still unexpired on the day of logging (its
  last valid date is that day or later). If the access that covered those dates has since expired or been replaced,
  the farm requests a new one with its first date (From) set to the first missed date, and the operator approves it
  with that first date, as under **Renewals and changes** (a replacement that starts later is first rejected or, if
  approved, revoked). The missed feedings can then be logged. For a longer one, suspend the switched-on companies so
  they can keep logging: a suspend reaches `api` only through the warehouse, so do it before planned maintenance, or
  as soon as the warehouse is back from an unexpected stop; it takes effect within 60 seconds. While suspended, their
  new logs come off their own stock in Aqua Grow, not the warehouse's, so afterwards settle that feed between the
  warehouse and the company (a stock adjustment in the warehouse, a correction of the company's own stock) and switch
  them on again. Unset `WAREHOUSE_URL` and turn `WAREHOUSE_DIRECT` off only as the last resort described at the end.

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

Leave `WAREHOUSE_URL` set (or `WAREHOUSE_DIRECT` on) while any company has feed logs drawn from the warehouse. With
neither, every company is back on its own stock at once, but `api` then no longer knows which logs drew from the
warehouse: editing or deleting one would change the company's own stock instead of giving the feed back, and unfinished
draws and returns are no longer recovered. Suspend companies instead; unset `WAREHOUSE_URL` and turn
`WAREHOUSE_DIRECT` off only as a last resort.
