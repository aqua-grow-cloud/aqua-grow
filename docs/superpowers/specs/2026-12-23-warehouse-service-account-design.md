# Farm API to Warehouse API under one shared service account

Approved 2026-12-23. Replaces the earlier draft of this file.

## Intent
Users with a feeding role draw warehouse feed for their company's pond batches. `api` calls the warehouse with its own
Keycloak service account (`aqua-grow-api-warehouse`), not with the user's token. One account serves every company.

## Who is checked where
| Check | Where |
|---|---|
| The caller is `api` (signature, issuer, audience `aqua-grow-warehouse`, expiry, `azp`) | warehouse |
| The operation is allowed: `wh_read`, `wh_draw`, `wh_return` (client roles of `aqua-grow-warehouse`) | warehouse |
| The named company exists, is enrolled and not suspended; records belong to it | warehouse |
| The user may act for that company (company from the user's token; feeding role) | `api` |

The company travels in `X-Company-Id`, `X-Account-Id`, `X-Company-Name` (percent-encoded), with `X-User-Id` for the
log only. The warehouse reads them from the service account alone and ignores them from anyone else.

**Accepted risk:** the warehouse cannot tell whether `api` named the right company. A leaked client secret, or a bug
in `api`, reaches every company. No per-company clients or accounts.

## Roles per operation
- `wh_read`: me, availability, own access requests, own usage.
- `wh_draw`: draw, enrolment, access request, feed token, closing an access, undoing a draw.
- `wh_return`: returns, by a company request or `api`'s recovery.
- `warehouse-admin`: every operator operation.
- `wh-operator` (realm role): create, read, message, confirm and cancel purchase orders, and read suppliers and stock.
  Not receiving, payment, or anything else.

Feeding through the warehouse needs `Admin`, `Manager`, `manager`, `pond-manager` or `feeder` in `api`.

## Parts
- `api/warehouse-client`: the client, its token cache, timeouts, retries and errors.
- Retries: one more attempt after no answer or a 5xx, only for reads and for writes that are safe to repeat
  (Idempotency-Key, or naturally repeatable). Collecting a feed token is never retried.
- The per-batch feed token is unchanged.
- Operator accounts: Terraform sets no password; an administrator sets a temporary one in Keycloak.

## Rollout
Keycloak (roles, audiences) first, then `api` and `warehouse` together, then config. Draws made while only one of the
two is updated are refused and can be sent again under the same Idempotency-Key.
