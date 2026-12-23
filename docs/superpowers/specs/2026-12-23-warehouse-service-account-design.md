# Warehouse calls under api's service account: design

Status: **approved** (2026-12-23). Changes one part of `2026-12-19-feed-warehouse-service-design.md`.

## Intent

Users with a feeding role draw feed from the warehouse for a pond batch. The farm app decides who may draw,
and the warehouse is called with the farm app's own service account, not with the user's login token.

## Goals

- `api` makes every company-side warehouse call with its client-credentials login.
- Only `Admin`, `Manager`, `manager`, `pond-manager` and `feeder` can log, edit or delete warehouse feed.
- Drawing stays part of logging a feeding (kg or 40 kg bags).

## Non-goals

- A separate "draw bags to the farm" step, or stock held at the farm.
- Changes to batch approval, feed tokens, daily limits, reservations or idempotency.
- Changes to the operator's screens and `/api/operator/**`.
- Changes to feeding for a company that is not switched on to the warehouse.

## Approaches

| Option | Trade-off |
|---|---|
| **Service account held by `api` (chosen)** | The secret stays on the server and `api` already has this login; the warehouse trusts `api` about who is calling |
| Service account in the browser | Every user could read the secret and act as any company |
| Keep forwarding the user's token | No change to trust, but the warehouse keeps depending on the user's login |

## Design

### Who is calling

`api` signs in with its existing service client (`warehouse.system.*`, role `warehouse-system`) and names the
caller in three headers:

| Header | Value |
|---|---|
| `X-Company-Id` | `parent_tenant_id`, or `tenant_id` when there is none |
| `X-Account-Id` | `tenant_id` |
| `X-Company-Name` | The company's name from the login, percent-encoded UTF-8; left out when the login has none |

The values come from the verified login in `api`, never from the request the browser sends.

### Warehouse

- The company endpoints (`/api/me`, `/api/enrolment`, `/api/availability`, `/api/access-requests/**`,
  `/api/draws/**`, `/api/usage/**`) accept only the service login. A user's token is refused with 403.
- The headers are read **only** from the service login. From anyone else they have no effect.
- A call to a company endpoint without both ids is refused with 403.
- With the headers, the request is bound to that company and account, so tenant filtering, ownership checks,
  feed tokens and idempotency work as before. It never gets operator or system rights.
- `/api/system/**` and `/api/operator/**` keep their present rules.
- The Admin or Manager check on enrolment is now made by `api` alone, which already makes it.

### api

- `WarehouseClient` sends the service token and the headers. It no longer reads the user's token.
- Logging, editing and deleting a feed log of a warehouse company needs one of the five roles; otherwise 403
  with a message the feeding form can show. Recovery jobs have no user and are not affected.
- The `Operator` role and harvester-only accounts cannot do these.

### Frontend and MCP

No change. The browser still calls only `api`; the MCP server feeds through `api` with the user's login, so the
role rule applies to it too.

## Risk accepted

A leaked service secret would now reach every company's warehouse records, where a user's token reaches only
that user's company. A draw still needs the batch's feed token, but the same login can collect a new one.

## Rollout

No new secret, role or deployment setting: the service client is already configured. `api` and `warehouse`
must be released together. While only one of them is updated, warehouse calls are refused and nothing is lost:
feedings are not saved and can be logged again.
