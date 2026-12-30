# Finance rollout

How to put the finance service into use and move every farm's expenses, employees and pay into it, in order. A person
does this; nothing here runs by itself. **Until step 6 nothing changes for any farm:** the farm app (`frontend`), `api`
and `mcp` keep using the old records.

All farms switch together. Going back is clean only until the first new entry in finance (see [Going back](#going-back)).

Names used below:

| Name | Meaning |
|---|---|
| `https://finance-api.aqua-grow.cloud` | The finance service's public address |
| `https://finance.aqua-grow.cloud` | The finance app's (`finance-ui`) public address |
| `$NS`, `$PGPOD` | The namespace of `api`, and the primary pod of its database |

Other addresses work too; use the same ones in every step.

## 1. Keycloak (realm `aqua-grow`)

Finance refuses a token that does not name it as an audience, or whose user has neither the role `Admin` nor
`Manager`. The farm app and `mcp` pass on their user's own token, so their clients need the audience as well.

Add this as `terraform/stacks/keycloak-base/finance.tf` in `aqua-grow-infrastructure`, then plan and apply. The plan must only add.

```hcl
# Finance: the sign-in for its web app, and finance as an audience of every login whose token reaches it.
# The finance service only checks tokens, so it needs no client of its own.
resource "keycloak_openid_client" "aqua_grow_finance" {
  realm_id  = keycloak_realm.aqua_grow.id
  client_id = "aqua-grow-finance"
  name      = "Aqua Grow Finance"
  enabled   = true

  access_type                  = "PUBLIC"
  standard_flow_enabled        = true
  direct_access_grants_enabled = false
  pkce_code_challenge_method   = "S256"
  valid_redirect_uris = [
    "http://localhost:3002/*",
    "https://finance.aqua-grow.cloud/*"
  ]
  valid_post_logout_redirect_uris = ["+"]
  web_origins                     = ["+"]
}

# Which farm the login belongs to, as for the farm app
resource "keycloak_openid_user_attribute_protocol_mapper" "finance_tenant" {
  for_each = {
    tenantId       = "tenant_id"
    parentTenantId = "parent_tenant_id"
  }

  realm_id  = keycloak_realm.aqua_grow.id
  client_id = keycloak_openid_client.aqua_grow_finance.id
  name      = "${each.key}-mapper"

  user_attribute   = each.key
  claim_name       = each.value
  claim_value_type = "String"

  add_to_id_token     = true
  add_to_access_token = true
  add_to_userinfo     = true
}

# Finance refuses a token that does not name it. The farm app and the MCP server pass on their user's own token.
resource "keycloak_openid_audience_protocol_mapper" "finance_aud_finance" {
  for_each = {
    ui       = keycloak_openid_client.aqua_grow_finance.id
    frontend = keycloak_openid_client.aqua_grow_frontend.id
    mcp      = keycloak_openid_client.aqua_grow_mcp_connector.id
  }

  realm_id  = keycloak_realm.aqua_grow.id
  client_id = each.value
  name      = "aud-aqua-grow-finance"

  included_client_audience = keycloak_openid_client.aqua_grow_finance.client_id
  add_to_id_token          = false
  add_to_access_token      = true
}

# The finance app reads batches and ponds from api
resource "keycloak_openid_audience_protocol_mapper" "finance_aud_api" {
  realm_id  = keycloak_realm.aqua_grow.id
  client_id = keycloak_openid_client.aqua_grow_finance.id
  name      = "aud-aqua-grow-api"

  included_custom_audience = "aqua-grow-api"
  add_to_id_token          = false
  add_to_access_token      = true
}
```

Then check:

- **The farm app's token.** Sign in to the farm app again. In the browser's developer tools, take the `Authorization`
  header of any call to `api` and read its payload on your own machine, not on a website. `aud` must hold
  `aqua-grow-finance`; `tenant_id` must be there.
- **The AI assistant's token.** The same must hold for the client the assistant really signs in with, and that may not
  be `aqua-grow-mcp-connector`: an assistant can register a client of its own, which gets none of the mappers above.
  In the Keycloak console, look at the sessions of a user who has the assistant connected to see the client. If it is
  another one, add an audience mapper for `aqua-grow-finance` to it (Client scopes > the client's dedicated scope > Add
  mapper > Audience, "Add to access token" on), then connect the assistant again and check. An assistant that later
  registers again needs the mapper again. **Do not switch before this is right:** the assistant would answer every
  question about money with "Expenses are unavailable".
- **Roles.** Everyone who should see money needs the realm role `Admin` or `Manager` on their login. The role picked
  in the farm app's menu does not count. Everyone else loses the farm app's money views at the switch.

## 2. The database

Finance shares `api`'s PostgreSQL database, in the schema `finance`, with its own user `aquagrow_finance`. That user may
only read the four old tables the copy needs.

1. Make a password without special characters, so that it fits in a connection address, and store it in the
   deployment's secret for finance. Load it into `$FINANCE_PASSWORD` again in steps 5 and 6.

   ```bash
   FINANCE_PASSWORD="$(openssl rand -hex 24)"
   ```

2. Run the user script **once, before finance first starts**. It creates a role, which `api`'s own database user may not
   be allowed to do ("permission denied to create role"); then run it as the superuser `postgres`:

   ```bash
   kubectl -n "$NS" exec -i "$PGPOD" -c postgres -- \
     psql -U postgres -d aquagrow -v finance_password="$FINANCE_PASSWORD" -f - < scripts/finance-db-user.sql
   ```

   It must end with `COMMIT`. If the password is lost, set a new one as `postgres` with `\password aquagrow_finance`;
   the script cannot run twice.
3. **Keep backups working.** `pg_dump` stops at the first table its user may not read. If a backup job dumps this
   database as `api`'s user, let that user read everything (it still cannot change finance). Run the job once after
   finance has started in step 3, not before, and see it succeed:

   ```sql
   GRANT pg_read_all_data TO aquagrow;
   ```

## 3. Deploy finance and its app

### Images

Finance has no image of its own: it runs inside `api`, whose image holds it. Set the repository variable
**`FINANCE_PUBLIC_URL`** (Settings > Secrets and variables > Actions > Variables) to finance's public address to publish
`aqua-grow-finance-ui`, then run Publish by hand.

**Do not set `FINANCE_APP_URL` yet.** The next farm app built with it reads money from finance (step 6).

New GHCR packages start private: give the cluster's pull secret access to it.

### Manifests (`aqua-grow-cloud/aqua-grow-config`)

Put the finance app's overlay at `apps/finance-ui/overlays/cloudpe`. Until then `scripts/bump-config.sh` skips it with a
notice; from then on a publish bumps it.

- **Finance:** `finance` in `AQUAGROW_MODULES` of `api`. It listens on port **8093** of the `api` pod, which the Service
  `aqua-grow-backend` offers under the same number: `mcp` calls it there.
- **`aqua-grow-finance-ui`:** nginx, container and Service port **80**, no settings.
- An ingress for each, listed in the ingress kustomization. Finance answers browsers' CORS requests itself, so give its
  ingress no CORS annotations.
- An ArgoCD application for each.

Settings of finance, on `api`'s deployment. The `SPRING_DATASOURCE_`, `CORS_` and `SERVER_PORT` ones get `FINANCE_` in
front, such as `FINANCE_SPRING_DATASOURCE_URL`, because `api` has its own under the plain names:

| Name | Required | Value |
|---|---|---|
| `FINANCE_TIME_ZONE` | yes, no default | The farms' time zone, such as `Asia/Kolkata`. It decides what "today" is. The copy needs the same value |
| `SPRING_DATASOURCE_URL` | yes | The same database as `api` |
| `SPRING_DATASOURCE_USERNAME` | yes | `aquagrow_finance` |
| `SPRING_DATASOURCE_PASSWORD` | yes, from a secret | The password of step 2 |
| `CORS_ALLOWED_ORIGINS` | yes in production | The finance app **and** the farm app: `https://finance.aqua-grow.cloud,https://frontend.aqua-grow.cloud` |
| `JWT_ISSUER_URI`, `JWT_JWK_SET_URI`, `FINANCE_JWT_AUDIENCE`, `SERVER_PORT` | default fits | |

### Let the finance app call `api`

The finance app reads batches and ponds from `api`. Allow `https://finance.aqua-grow.cloud`, beside the farm app, in
**both** places:

- `CORS_ALLOWED_ORIGINS` of `api`;
- `nginx.ingress.kubernetes.io/cors-allow-origin` on `api`'s ingress, if it has that annotation. The value may be a
  comma-separated list.

### Update `api`, `mcp` and the farm app

Merge the image update that Publish opened, so that all three run an image built from this release or later. **The switch
depends on it:** an older `api` ignores `FINANCE_OWNS_MONEY`, and farms would go on writing to the old records. Nothing
changes for the farms yet.

### Check

- `api` and `mcp` run the new tag.
- Finance is healthy, and its log shows that its changelog ran.
- Sign in to `https://finance.aqua-grow.cloud` as a Manager. The Overview opens, empty. Starting a new expense offers the
  farm's batches (this proves the CORS change); leave without saving.
- A login without `Admin` or `Manager` sees "You don't have access to finance."

**Nobody enters anything in finance yet,** not even to try it out.

## 4. Get the old records ready

Do this in the farm app some days before the switch, with each farm. After the switch the old records cannot be changed.

- **Last month's pay** is entered for everyone. A worker without it is listed as unpaid in finance.
- **Advances:** each worker's "advance taken" is what they still owe. Editing an employee in the farm app may have
  cleared it.
- **Months of pay.** The old records hold the month a payment was made in, not the month worked. The copy takes a payment
  made up to the 15th as pay for the month before. Correct the exceptions in the database:
  - Pay made up to the 15th **for that same month**: set `salary_payments.date` to the 16th. Setting only the month does
    nothing, because it is the month the old records hold anyway.
  - Pay for **any other month:** set `salary_payments.month` to that month (`YYYY-MM`). A month that is not the one of its
    date is kept.
- **Branches.** Finance shows employees and pay only to main accounts, and each account sees its own. List the accounts
  that have employees and compare them with the users in Keycloak: one whose users have a `parentTenantId` is a branch.
  Its employees would be copied but nobody could open them. Settle with the farm which account should have them, and
  change `tenant_id` of the employees and of their salary payments together, before the copy.

  ```sql
  SELECT tenant_id, count(*) FROM public.employees GROUP BY 1;
  ```

## 5. Rehearse on a copy of the database

Restore a backup of the whole database cluster, users included, into a **new, separate** one, and forward a local port to it (15432 below). Never point
these commands at the live database. It holds real people's pay: keep it, and every output below, off shared
places, and delete it afterwards.

If the backup is older than step 2, run the user script on the restored copy first.

1. Start the services against it, each in its own terminal:

   ```bash
   SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:15432/aquagrow SPRING_DATASOURCE_USERNAME=aquagrow \
     SPRING_DATASOURCE_PASSWORD="$API_PASSWORD" FINANCE_OWNS_MONEY=true ./gradlew :api:bootRun
   ```

   ```bash
   SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:15432/aquagrow SPRING_DATASOURCE_USERNAME=aquagrow_finance \
     SPRING_DATASOURCE_PASSWORD="$FINANCE_PASSWORD" FINANCE_TIME_ZONE=Asia/Kolkata ./gradlew :finance:bootRun
   ```

   ```bash
   cd finance-ui && npm ci && npm run dev
   ```

   ```bash
   cd frontend && npm ci && npm run api:generate && VITE_API_URL=http://localhost:8080 \
     VITE_FINANCE_URL=http://localhost:8093 VITE_FINANCE_APP_URL=http://localhost:3002 npm run dev
   ```

   ```bash
   AQUAGROW_API_URL=http://localhost:8080 FINANCE_URL=http://localhost:8093 ./gradlew :mcp:bootRun
   ```

2. Run the copy (the command of step 6.4, with the restored database's address) and read everything it prints:

   | It says | What to do |
   |---|---|
   | `Nothing was copied. Correct these records first.` | Correct the listed records in the live farm app or database, then rehearse again |
   | `EXPENSES TO REVIEW` | Nothing yet: these are reviewed in finance after the switch |
   | `LAST WORKING DAY made up` | Note the real days, to correct in finance |
   | `PAID EARLY IN A MONTH`, `PAID MORE THAN ONCE` | Check each month; correct a wrong one on the live database before the switch, as in step 4 |
   | `NO SALARY EXPENSE` | Ask the farm: this pay is in no expense, so its cost is missing from the farm's profit |

3. Try it with a real login, none of which has been tried before:
   - the farm app at `http://localhost:3000`: Finances and the dashboard show the same totals as the live farm app;
     entries dated in the future are shown apart, under Upcoming lease. *Since 30 December 2026 income is in finance
     too: Finances opens finance's Income page, and the charts are on finance's Overview and Reports;*
   - the finance app at `http://localhost:3002`: record, pay and correct an expense, enter a lease, run a month's pay;
   - `mcp` at `http://localhost:8090`, for example with the MCP Inspector and the farm app's token as bearer token:
     `get_farm_pnl` and `get_outstanding_payables` answer, and after stopping finance they fail with "Expenses are
     unavailable";
   - a login without a manager role, and one of a branch.
4. Note how long the copy took, then delete the restored cluster.

## 6. Switch

Choose a quiet hour just after last month's pay was entered. Tell the farms: expenses, employees and pay cannot be
changed in the farm app from now on, and are entered in the finance app once you say so.

1. **Get the farm app and `mcp` ready, without deploying them.**
   - Set the repository variable **`FINANCE_APP_URL`** to `https://finance.aqua-grow.cloud`.
   - Run Publish by hand with **all** ticked. A variable alone counts as no change, so without it the farm app is not
     rebuilt. This opens a pull request in the deployment repository. **Leave it open.**
   - **Its image tag must differ from the one the farm app runs now.** A tag is the UTC date and the commit, so a second
     publish of the same commit on the same day reuses the tag, and the cluster may keep the image it already has. If it
     is the same, close the pull request and publish again on the next day (UTC).
   - Prepare a second one that gives `mcp` `FINANCE_URL=http://aqua-grow-backend:8093` (finance's address inside the
     cluster).
   - Until item 5, merge no other image update there, and nothing in this repository: any farm app built from now on
     reads money from finance.
2. **Stop changes to the old records.** Deploy `FINANCE_OWNS_MONEY=true` on `api`, and wait until ArgoCD has applied it.
   Before that, `rollout status` reports the old version as finished. Then see that only new pods are left, since an old
   one still accepts changes, and that they have the setting:

   ```bash
   kubectl -n "$NS" rollout status deploy/aqua-grow-api
   kubectl -n "$NS" get pods -l app=aqua-grow-api
   kubectl -n "$NS" exec deploy/aqua-grow-api -- printenv FINANCE_OWNS_MONEY
   ```

   **Prove it before you go on:** delete an expense that does not exist, with a manager's token from the farm app in
   `$TOKEN`. It must print `409`. With any other answer the old records can still change, and what a farm enters after
   the copy would be missing from finance.

   ```bash
   curl -s -o /dev/null -w '%{http_code}\n' -X DELETE -H "Authorization: Bearer $TOKEN" \
     https://api.aqua-grow.cloud/api/expenditures/no-such-expense
   ```
3. **Take a backup** and see it complete.
4. **Copy.** The totals per farm, batch and month are compared at the end; any difference copies nothing.

   ```bash
   umask 077
   kubectl -n "$NS" exec -i "$PGPOD" -c postgres -- \
     psql "postgresql://aquagrow_finance:$FINANCE_PASSWORD@localhost:5432/aquagrow" \
     -v time_zone=Asia/Kolkata -f - < scripts/finance-copy.sql > ~/finance-copy.log 2>&1
   tail -n 60 ~/finance-copy.log
   ```

   It must say `Old and copied totals are equal` and end with `COMMIT` and `Done.` If not, nothing was copied: correct
   what it names and run it again, or go back. The log names people and their pay; keep it private.
5. **Deploy the farm app and `mcp`:** merge both pull requests of item 1.
6. **Check,** with a farm's manager:
   - Finances in the farm app opens finance's Income page, whose totals are as before in the farm app;
   - the finance app's Expenses and Employees and pay show the copied records;
   - the AI assistant answers a question about this month's profit;
   - finance's Overview and Reports show the spending copied. If they show errors, check finance's
     `CORS_ALLOWED_ORIGINS`.

   A farm app page that was open during the switch still shows the old forms, which are refused: reload it.
7. **Tell the farms** that finance is open. This is the last moment to go back cleanly.

## 7. Afterwards

1. **Review the flagged expenses** with each farm: Expenses, tick Needs review. Choose the type, and pay or cancel those that
   were "Not Paid".
2. **Enter the leases still running:** Leases, new lease, and pick the old record under "Replaces a copied expense". Without
   it the lease counts twice. Its cost then falls on the instalment dates.
3. **Correct** last working days and pay slips from the copy's lists.
4. **Take back finance's right to read the old tables,** once no farm needs another copy, as the same user as in step 2:

   ```sql
   REVOKE SELECT ON public.expenditures, public.employees, public.salary_payments, public.batches
       FROM aquagrow_finance;
   ```

5. Delete `~/finance-copy.log` when the lists are dealt with.

Leave `FINANCE_OWNS_MONEY=true` for good. The old tables stay as they are; removing them and their endpoints is a later
change.

## Going back

First close finance, so that nothing is entered while you go back: remove the ingress of the finance app and that of the
finance service in the deployment repository, and wait until both addresses stop answering. The farm app's money views
say "Expenses are unavailable" until item 1 below is done.

Then see whether anyone has entered something, as `postgres`. No rows means no:

```sql
SELECT what, count(*) FROM (
  SELECT 'expenses' AS what, created_by FROM finance.expenses
  UNION ALL SELECT 'payments', created_by FROM finance.payments
  UNION ALL SELECT 'leases', created_by FROM finance.leases
  UNION ALL SELECT 'employees', created_by FROM finance.employees
  UNION ALL SELECT 'pay arrangements', created_by FROM finance.pay_arrangements
  UNION ALL SELECT 'pay slips', created_by FROM finance.payslips
  UNION ALL SELECT 'advances', created_by FROM finance.advances
  UNION ALL SELECT 'service companies', created_by FROM finance.service_companies
  UNION ALL SELECT 'service bills', created_by FROM finance.service_bills) made
WHERE created_by IS DISTINCT FROM 'Copied from the farm app' GROUP BY what;
```

It does not show edits to copied records, such as a reviewed type. **If there are rows, those entries exist only in
finance:** after going back they must be typed into the farm app by hand. Prefer fixing the problem and staying.

1. Put the farm app back on the image tag it ran before the switch, and remove `FINANCE_URL` from `mcp` in the deployment repository.
2. Remove the repository variable `FINANCE_APP_URL`, or the next farm app that is built reads from finance again.
   Close any open image update made while it was set. Do **not** publish again on the same day: the same commit would get
   the same tag as the switched farm app, and the cluster may bring that one back.
3. Set `FINANCE_OWNS_MONEY=false` on `api`. The farm app's forms work again, on the old records as they were at the switch.

### Before trying again

The old records change again after going back, and a second copy stops when a record that was already copied has changed.
So start with an empty finance. **This deletes everything in finance and cannot be undone.**

1. Take a backup.
2. Stop finance by setting its replicas to 0 in the deployment repository; ArgoCD undoes a change made by hand.
3. Run the query above **again**. Go on only if it gives no rows, or those entries were typed over.
4. As `postgres`:

   ```sql
   DROP SCHEMA finance CASCADE;
   DROP TABLE public.finance_databasechangelog, public.finance_databasechangeloglock;
   GRANT SELECT ON public.expenditures, public.employees, public.salary_payments, public.batches
       TO aquagrow_finance;
   ```

5. Start finance again, which creates its tables, put both ingresses back, and continue from step 4 of this guide. Do not
   run the user script again.
