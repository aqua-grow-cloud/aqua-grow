# Feed Warehouse service: design

Status: **accepted for planning** (screens confirmed). Nothing has been built.

Items marked **(proposed)** were not decided in discussion. Strike or change any of them.
This replaces an earlier draft of the same day that assumed one organisation with three accounts.

## Intent

A feed warehouse business buys feed from suppliers and issues it to **independent farm businesses** that use
Aqua Grow. The warehouse decides which batches may draw feed, can stop them at any time, can set stock aside for
preferred companies, and sees each company's usage by month.

## Goals

- The warehouse manages suppliers, purchase orders and stock in its own UI.
- A batch asks for access to daily feed; the warehouse approves or rejects it.
- Approved access comes with a token. A draw without a valid token fails.
- The warehouse can revoke a token at any time.
- Repeating a request with the same idempotency key never creates or issues twice.
- Stock can be reserved for chosen companies.
- The warehouse sees feed usage per company per month.

## Non-goals

- Invoicing, payments and credit limits for client companies.
- Showing feed cost in farm profit reports.
- Sending orders to suppliers automatically, or automatic feeding.
- More than one warehouse operator **(proposed)**.
- The reorder forecast from the earlier draft. It can be a later design.

## Who is who

| Term | Meaning |
|---|---|
| Operator | The one business that runs the warehouse. Its users hold the new role `warehouse-admin` **(proposed)** |
| Company | A client business: `parent_tenant_id`, or `tenant_id` when there is no parent |
| Account | The `tenant_id` making a request: the company itself or one of its branches |

The operator may also run farms in Aqua Grow. Its batches use tokens like anyone else's **(proposed)**.

## Approaches considered

**Where the warehouse lives**

| Option | Trade-off |
|---|---|
| Module inside `api` | Issue and feed log succeed or fail together; least to run |
| **Separate service (chosen)** | Own UI, release and access rules; needs handling for failed calls |

**Preferential treatment**

| Option | Trade-off |
|---|---|
| **Reserved kg per company, rest shared (chosen)** | Guarantees supply; the operator tops reservations up |
| Priority queue when stock is short | Nothing to maintain; needs waiting requests, and draws are immediate |
| Separate stock per company | Clear split; idle feed cannot serve anyone else |

## Parts

```
 Aqua Grow UI ─▶ api ──── access / draw / return ────▶ warehouse service ◀── warehouse UI (operator)
 MCP server  ───▶ api
                  └─ PostgreSQL: existing schema          └─ same PostgreSQL, schema "warehouse"
```

- Same repository: `warehouse/` (Spring Boot, Java 21, Liquibase) and `warehouse-ui/` (Vue) **(proposed names)**.
- The warehouse reuses the PostgreSQL database in its own schema with its own changelog. Neither service reads
  the other's tables. It never calls `api`.
- `api` calls the warehouse with the user's login token. Farm browsers never call the warehouse.

## Tenancy and access

- Company records (access requests, tokens, issues, reservations) carry `tenantId` = the company.
- Operator records (suppliers, orders, stock) carry `tenantId` = the operator.
- Every entity has `tenantFilter`, as the project rules require. Only `warehouse-admin` endpoints read across
  companies, and each such path has a test showing that other users are refused.
- A company sees its own requests, usage and the kg available **to it**. It never sees total stock, other
  companies or their reservations.
- A company must be enrolled by the operator before any of its requests is accepted.

## Access and tokens

```
 Pending ──approve──▶ Approved ──revoke──▶ Revoked
    │                     └──valid-to passed──▶ Expired
    └──reject──▶ Rejected            Pending or Approved ──batch closed──▶ Closed
```

- Access is per batch, because feed logs are per batch. The request carries batch id and name, pond names,
  feed types, expected kg per day and a date range.
- Approval fixes the feed types, **maximum kg per feeding date** and validity dates. The operator may lower
  what was asked.
- After approval `api` collects the token. The warehouse stores only its hash; collecting again replaces it.
  `api` keeps the token server-side and never returns it to a browser.
- A token works only for its company, account, batch and feed types. A draw needs both the login and the token.
- Revoked, Rejected, Expired and Closed are final. To feed again, the batch sends a new request **(proposed)**.
- When every fish seed in a batch is `Harvested` or `Completed`, `api` closes the access **(proposed)**. If the
  warehouse is down it retries; closing the batch is not blocked.

## Drawing feed

A draw is issued only if the token is valid and not revoked, the feed type is covered, the feeding date is inside
the validity range and not in the future, the daily maximum is not exceeded (all draws for that date together)
and enough stock is available to the company. Otherwise it is refused with the reason.

- Several feedings a day are allowed, up to the daily maximum. A bulk entry is one all-or-nothing draw.
- The check and the stock reduction happen in one transaction, so two draws cannot take the same feed.
- Stock is held in kg. The feeding form keeps its 40 kg bags.
- Each issue records company, account, batch, pond names, feeding date, feed type, kg and price per kg.

### Idempotency

- Every warehouse request that creates or moves something needs an `Idempotency-Key` header.
- Same company, key and body: the first result is returned. Same key with a different body: refused.
- Two concurrent requests with one key produce one effect. Refused requests are not remembered. Keys are kept
  90 days **(proposed)**.
- The Aqua Grow UI and MCP server send a key to `api`, which passes it on, so a retried click stays one issue.

### Feed logs in Aqua Grow

- `api` draws first, then saves the feed log with a reference to the issue.
- No issue may stay without a feed log: if saving fails, or `api` stops midway, it retries or returns the feed.
- Deleting a log returns its feed. Editing draws or returns the difference. A larger amount is a draw and needs
  a valid token; returns do not, and never exceed what was issued.
- If the warehouse is down, enrolled companies cannot log feeding, and the screen says so.

## Reservations

- Per company and feed type: reserved kg.
- Available to a company = its reservation + unreserved stock. Unreserved = stock minus all reservations.
- A draw uses the company's reservation first, then unreserved stock. A return goes back where it came from.
- Total reservations cannot exceed stock. A stock correction that would break this is refused until the
  operator lowers reservations.

## Procurement

Suppliers and purchase orders keep today's steps (pending, confirmed, received, payment status, WhatsApp message).

- Each order records a price per kg.
- Each issue records a selling price per kg, set by the operator per feed type, with an optional company
  price **(proposed)**. This is for billing outside the system.
- Receiving a feed type with no stock entry creates one. Today the delivery is silently not added.
- A received order cannot be cancelled. Today it can, which lets it be received twice.
- Every stock change is kept as history. Corrections are adjustments with a reason.

## Screens

**Warehouse UI (operator):**

- **Usage:** companies down, months across, net kg by feeding date; filter by feed type; open a company to see
  its batches.
- **Requests and tokens:** pending, approved, revoked.
- **Stock and reservations**, **orders**, **suppliers**, **companies** (enrolment), history.

**Aqua Grow:** once switched on, a company's batch shows its access state and "Request feed access". The feeding form
shows refusal reasons. Its Feed Stock, Feed Orders and Suppliers pages are hidden.

**MCP server:** feeding goes through `api` as today. Stock reads show what is available to the company.

## Moving over **(proposed)**

- Companies that are not enrolled keep today's behaviour, including their own stock and suppliers.
- The operator's suppliers, orders and stock are copied into the warehouse.
- A company is switched in two steps. Once **enrolled** it can request access while still feeding as before. The
  operator then **switches it on**, after its running batches have tokens, so feeding does not stop.
- From switch-on the company no longer uses its own stock. Its old records stay, unused.
- Feed logs from before switch-on can be edited or deleted without a token and do not move warehouse stock.
- No existing changeset is modified.

## Needs explicit approval

The project rules protect these, and the new service needs changes to them: `.github/workflows/`, `docker/`,
possibly `build-logic/`, and the deployment repository `aqua-grow-cloud/aqua-grow-config`. It also needs a
Keycloak client and the `warehouse-admin` role. `settings.gradle` gains the module.

## Testing

- Real PostgreSQL: concurrent draws, daily maximum, reservations, repeated and concurrent idempotency keys,
  returns.
- Every access state change; revoked, expired, wrong-batch and missing tokens are refused.
- Companies cannot see or use each other's data.
- `api`: warehouse down, failed log save, retried close.
- UI: Vitest for the usage pivot, access list and feeding refusals.

## Delivery order

One branch and pull request each:

1. Warehouse service: companies, stock, suppliers, orders.
2. Access, tokens, draws, returns, reservations, idempotency.
3. Warehouse UI.
4. Aqua Grow integration and MCP.
5. Data move, deployment and enrolment.

## Left to the builder

API paths and payloads, table layout, retry mechanism, screen layout, and local development setup.
