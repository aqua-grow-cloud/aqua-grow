# Extend or change a batch's feed access: design

Status: **approved in chat on 2026-12-27**, approach B, with bags as the default unit. Nothing has been built.

Items marked **(proposed)** were the author's calls, approved with the design.
This extends `2026-12-19-feed-warehouse-service-design.md`, where an expired access is final.

## Intent

Farm managers collect feed bags from the warehouse every day and store none on the farm. If a batch's access stops
working, its fish are not fed that day. Today that happens in three ways:

- Access ends, and a new request is refused until it has ended. The farm then waits for the operator.
- The daily maximum cannot be raised, although fish eat more as they grow. The operator has to revoke the access and
  the farm has to ask again.
- Feeding from the last valid day cannot be entered the next morning.

## Goals

- A farm can ask for a later end date, a higher daily maximum or more feed types while its access keeps working.
- A declined or unanswered change never takes away what the farm already has.
- Feeding within the approved dates can still be entered for 3 days after access ends.
- The operator still decides every change and can still revoke at once.

## Non-goals

- Reasons for declining, rejecting or revoking (next feature), and notifications (a later one).
- Automatic approval or automatic renewal.
- Reducing an access. The operator revokes it instead, as today.
- Changing the start date, moving access between batches, or changing reservations, prices or stock rules.

## Approaches

| Option | Trade-off |
|---|---|
| A. Queue a second request | Separate record per period; the farm app always feeds from the newest request, so that needs rework, and raising the maximum mid-period stays awkward |
| **B. Change the existing access (chosen)** | Fixes both the end date and the maximum, and feeding is never interrupted; needs a record of changes |
| C. Access until the batch ends | Simplest; the operator loses the regular review and the maximum still cannot be raised |

## What people see

**Farm, on the batch page:**

```
Warehouse feed access
Approved   Starter, Grower   200 kg a day (5 bags)   1 Nov to 2 Jan   Ends in 6 days
Change requested: 280 kg a day (7 bags), to 31 Mar. Waiting for the warehouse.
                                                          [ Extend or change ]
```

- **Extend or change** opens a form filled in with the current values. The farm changes at least one: end date, daily
  maximum (in 40 kg bags by default, or kg) or added feed types. Current feed types cannot be removed.
- "Ends in N days" appears from 7 days before the end **(proposed)**.
- After the end: "Ended 2 Jan. You can enter feeding up to 2 Jan until 5 Jan." The button stays.
- A declined change shows "Change declined on 28 Dec. Your access is unchanged." until the next change is sent.
- Asking again while a change waits replaces the waiting one **(proposed)**. The form says so.

**Operator, on Feed access requests:**

- The **Pending** tab lists changes with new requests, marked **Change**, as before and after:
  `200 → 280 kg`, `2 Jan → 31 Mar`, `+ Finisher`.
- **Approve** opens a form with the asked values. The operator may grant less than asked, but not less than the farm
  already has. **Decline** leaves the access as it is.
- **Revoke** stays available until late entry has ended, and while a change is waiting.

## Rules

**Asking for a change**

1. Only the account that holds the access may ask, with the same user permissions as requesting access today.
2. The access must be approved and either not past its late-entry days or have a change waiting.
3. The company must be enrolled and not suspended, and the batch must not be finished.
4. The asked end date is not earlier than the current one, nor before today. The asked maximum is not lower than the
   current one. The asked feed types include all current ones. At least one differs.
5. One change waits per access. A new one marks the old one replaced. Asking for exactly what is already waiting
   returns the waiting change.

**Deciding**

6. Approval replaces the access's end date, daily maximum and feed types together. The access and its token stay the
   same, so feeding continues without any step by the farm.
7. Granted values lie between the current and the asked ones, and at least one differs from the current ones. The
   granted end date is not before today.
8. A change that is no longer waiting cannot be decided. An operator looking at a replaced change is told so.
9. A change sent in time can be approved after late entry has ended. The access then works again, and because its
   dates have no gap, days missed while waiting can be entered.
10. Revoking or closing the access cancels a waiting change.

**Drawing**

11. A draw is accepted until 3 days after the end date, in the warehouse's time zone. The feeding date must still lie
    within the approved dates. With an end date of 2 January, the last day to enter feeding is 5 January.
12. Late entry applies only to approved access. Revoked and closed access stop at once, as today.
13. A raised maximum applies to every valid feeding date entered from then on, including past ones **(proposed)**.
    This keeps one maximum per access. The stock and price checks are unchanged.

**New requests**

14. While an access can still be changed (rule 2), a new request for its batch is refused with "Extend the current
    access instead". The farm app feeds from the newest request, so a new one would otherwise block late entries.
15. Once late entry has ended with no change waiting, the farm sends a new request, as today.

## Data

A new table, `feed_access_changes`, in a new changeset file `08-access-changes.xml`, registered in the warehouse's
`db.changelog-master.xml`. No existing changeset is edited.

| Column | Meaning |
|---|---|
| `id`, `version`, `tenant_id`, `account_id`, `access_id` | As in `feed_access`; `tenant_id` is the company |
| `previous_feed_types`, `previous_max_kg_per_day`, `previous_valid_to` | The access when the change was decided; empty until then |
| `asked_feed_types`, `asked_max_kg_per_day`, `asked_valid_to` | What the farm asked |
| `granted_feed_types`, `granted_max_kg_per_day`, `granted_valid_to` | What was approved; empty otherwise |
| `status` | `PENDING`, `APPROVED`, `DECLINED`, `REPLACED`, `CANCELLED` |
| `created_at`, `decided_at` | |

- A partial unique index allows one `PENDING` row per access.
- The entity has the tenant filter and guard, like every other. Rows are kept as history.
- `feed_access` keeps its columns. Its approved values are the current ones.

## Services

**Warehouse**

| Endpoint | Use |
|---|---|
| `POST /api/access-requests/{id}/changes` | Farm asks. Needs an `Idempotency-Key`; the account is part of the request |
| `GET /api/operator/access-changes?status=` | Operator's list, with company, batch and current values |
| `POST /api/operator/access-changes/{id}/approve` | With the granted values |
| `POST /api/operator/access-changes/{id}/decline` | |

- The farm endpoint is added to the farm API service login's allowed paths in `SecurityConfig`. The operator
  endpoints are covered by the existing `warehouse-admin` rule.
- Asking, deciding, drawing, revoking and closing all take the access's row lock first, as draws do today. A draw
  therefore sees either the old terms or the new ones, never a mix.
- Access responses gain `lateEntryUntil`, `drawable` (feeding can be entered now, late entry included), `changeable`
  and `latestChange`. `expired` keeps its meaning: past the end date.
- The late-entry length is a setting, `warehouse.late-entry-days`, with a default of 3.

**Farm API**

- `POST /api/feed-access/{accessId}/changes` checks that the batch is not finished or closing, then passes the change
  and its key to the warehouse.
- It stores nothing. If the answer is lost, the next load of the batch page shows the change from the warehouse, and
  sending it again has no further effect (rule 5).
- Its access view passes on the four new fields.

**MCP server:** it treats an expired access as unusable (`FeedAccessOverview.Access`). It must accept one
that is `drawable`, so that late feeding can also be entered through the AI tools.

**Screens:** `FeedAccessCard.vue` in `frontend/` and `AccessPage.vue` in `warehouse-ui/`.

## Failures

- Warehouse unreachable: the form stays open with its values and says so. Sending again uses the same key.
- Every refusal says why, in the words the farm or operator sees on screen.
- The new fields may be missing while services are being deployed. The farm app then hides the button, and the farm
  API and MCP server behave as they do today.

## Testing

- Warehouse, on real PostgreSQL: every rule above; a draw during an approval; two changes sent at once; approval
  racing with replacement, revocation and closing; the first and last late-entry day; another company's or account's
  access is refused.
- Upgrade: existing accesses work unchanged after the new changeset.
- Farm API: finished batch, lost answer, warehouse down, refusal text passed on.
- MCP server: an access in its late-entry days is usable; one past them is not.
- Screens: the card's states, bags and kg, before-and-after values, granting less.

## Delivery

One branch, `feature/extend-feed-access` from `origin/main`, and one pull request. The PR description names the new
endpoints and fields. No workflow, Docker or deployment configuration changes are needed.

## Left to the builder

Class names, payload field names beyond those above, form layout and exact wording.
