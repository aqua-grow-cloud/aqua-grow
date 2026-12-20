# Farms ask to enroll with the feed warehouse

Approved in chat on 2026-12-20.

## Intent

A farm joins the warehouse from inside Aqua Grow, without sending the operator its company id. The operator still
decides who joins.

## Behaviour

- Aqua Grow's dashboard has a **Feed warehouse** card for `Admin` and `Manager` users. It is hidden when the
  api uses no warehouse.
- A company that is not enrolled, or was rejected, can **Request enrollment**. It gives its company name; the form
  is filled in from the login's company name when the login has one. The company id always comes from the login.
- The card then shows: waiting for approval, rejected, enrolled, switched on, or suspended.
- In the warehouse UI, **Companies**, the operator **approves** (the company becomes enrolled) or **rejects** a
  request. Manual enrollment stays.
- One request per company: a parent company and its sub-companies are one.
- Approval does not switch a company on. Batch feed access and switching on work as before.

## Rules

| Status | Ask to enroll | Request batch access, see availability, draw | Operator may |
|---|---|---|---|
| none | yes | no | enroll |
| `REQUESTED` | already asked: the same answer, nothing changes | no | approve, reject, enroll |
| `REJECTED` | yes, back to `REQUESTED` | no | enroll |
| `ENROLLED`, `ACTIVE` | refused | yes, as before | switch on, suspend |
| `SUSPENDED` | refused | no | re-enroll |

- The warehouse enforces the roles and these rules. The api checks the roles as well.
- Repeating a request creates nothing twice, because the company id is the record's key. No idempotency key is
  needed.
- `REQUESTED` and `REJECTED` are not enrolled: feeding stays exactly as it is without a warehouse.

## Approaches

- **Request, then operator approval (chosen).** An enrolled company can have stock reserved and is charged the
  operator's prices, so the operator decides.
- **Instant enrollment.** Less work for the operator, but any farm with a login could join.

## Out of scope

Notifying the operator or the farm, a reason for rejection, and filling company names into Keycloak.
