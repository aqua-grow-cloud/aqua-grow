# Income and the money dashboard in finance: design

Status: **approved in chat on 2026-12-30**, after a clickable mockup. Releases 1 and 3 are live since 30 December
2026 and release 2 is built.

Items marked **(proposed)** were the author's calls, approved with the design.

## Intent

Expenses moved to finance on 30 December 2026, but income stayed in the farm app. Managers now need two apps to see
whether a batch made money. Some buyers also pay later or in parts, and no app records that: the farm app's "Amount
Received" is the value of the harvest, paid or not.

## Goals

- Finance shows income next to expenses, with the money dashboard.
- A manager records what a buyer paid for a harvest, in full or in parts, and sees who still owes what.
- The farm app is only about running the farm.
- Amounts are the same before and after the move.

## Non-goals

- Payments per buyer, advances from buyers, a buyer list, invoices and reminders.
- Changing how a harvest's value is worked out.
- Income that does not come from a harvest.
- A new AI tool for money owed by buyers. The existing profit reports keep working as they are.
- Deleting the farm app's old expense pages, which only show when finance is off. That is a later clean-up.

What would make this a failure: a sale counted twice or lost, or a payment left behind by a deleted harvest.

## Approaches

| Question | Option | Trade-off |
|---|---|---|
| What a payment belongs to | Buyer | One entry for a transfer covering many harvests, and advances work; needs a clean buyer list |
| | **Harvest (chosen by the user)** | Works like expenses and needs no buyer list; one transfer for many harvests is many payments, and advances have no place |
| Where the sale is kept | **Farm keeps the harvest, finance reads it** | One amount that cannot drift; finance needs the farm to answer |
| | Copy each harvest to finance | Finance stands alone; the two amounts can differ after a correction |
| How finance reads it | **A contract in Java, as farm uses for the warehouse** | Follows the module rule and needs no network call; the farm has to be handed to finance after both start |
| | Read the farm's table | Least code; ties finance to the farm's tables and gives its database user more rights |
| | Finance's web app asks the farm | No backend work; the server could not check a payment against what is due |

## What people see

### Finance: Income (new)

```
Income                                              [ From ] [ To ] [ Batch ] [ Buyer ] [ Status ]
Sold 9,00,000        Paid 6,00,000        Owed 3,00,000

[ ] Date     Buyer         Batch     Weight      Sold        Paid        Owed      Status
[ ] 12 Dec   Buyer A       Batch 7   1,200 kg    3,00,000    3,00,000    0         Paid
[ ] 12 Dec   Buyer A       Batch 9   1,600 kg    4,00,000    3,00,000    1,00,000  Part-paid
[ ] 20 Dec   No buyer name Batch 9   800 kg      2,00,000    0           2,00,000  Unpaid
```

- Opening a row shows the harvest, its payments with their history, **Record payment**, and **Correct in the farm
  app**, which opens that harvest there.
- **Record payment** asks for date, method (cash, PhonePe / UPI, bank transfer, other) and amount. The amount starts
  as what is owed and cannot be more.
- A mistake is reversed with a reason, never deleted. Both stay in the history.
- **Mark as paid in full (proposed):** tick several harvests and record one payment for each, for all that is owed, with
  one method and either one date or each harvest's own date. This makes a transfer for many harvests one action.
  The request carries the sum the person confirmed (`expectedTotal`); if what is owed has changed, nothing is recorded.
- The buyer filter searches the name as typed. Names are not merged.
- The three amounts at the top cover the harvests in the list, all pages.

### Finance: Overview

- The month's cards become Sold, Spent, Received and Owed by buyers. Received goes by payment date; Owed by buyers covers
  every month. The expense amounts there now (Settled, Due, Upcoming lease) stay below them.
- To do gains "3 harvests are not fully paid", leading to the filtered Income page.
- Two charts come over from the farm dashboard: sold, spent and net by month (3, 6, 12 or 24 months), and sold, spent
  and profit of each finished batch.

### Finance: Reports

- **Balance per batch** comes over: spent, sold and net for each batch, with one row for what has no batch.
  A finished batch also shows its return (ROI): net as a share of what was spent, as in the farm dashboard.
- The farm app's expenditure pivot has its replacement here already.

### Farm app

- **Finances** in the menu opens finance's Income page. Old bookmarks of `/finance` lead there too.
- **Payroll** leaves the menu, because Pay is in finance's own menu. Old bookmarks of `/payroll` still lead to finance's Pay page.
- The two money charts leave the dashboard. Ponds, biomass, feed, growth, survival, water and the timeline stay.
- The Harvest page's edit form gains **Date** and **Batch**. Today only the Finances page can change those, so without
  this the ability would be lost. Batch is fixed while the harvest is marked final **(proposed)**.
- A harvest with payments cannot be deleted: "This harvest has payments in finance. Reverse them there first."
- The delete question says that the fish go back into the pond's stock.

## Rules

1. **Value.** A harvest is worth its `revenue`, after commission, rounded half up to paise. It counts on the harvest
   date, whenever the money comes. Profit never depends on payments.
2. **Status** is worked out, never stored: unpaid, part-paid, paid, or overpaid.
3. **Correcting a harvest** is always allowed. What is owed follows. If less is now due than was paid, it shows as
   overpaid, and money given back is recorded as a negative payment, as finance does for expenses. What was overpaid on
   one harvest never lowers what is owed on others.
4. **Payment dates** cannot be after today. They may be before the harvest date.
5. **No double payment.** Payments for one harvest are taken one at a time, and each write carries an idempotency key.
   Marking many as paid saves all of them or none, at most 100 at once.
6. **Harvest gone anyway.** If a payment's harvest no longer exists, for example because both were changed at the same
   moment, To do says so and the payment can still be reversed. It counts in no total except Received.
7. **Who.** Admin and Manager, as for all of finance. Each login sees only its own company or branch. Someone who may
   only harvest sees no new amounts.
8. **When the farm does not answer**, Income and the charts say so and offer to try again. Expenses keep working.
   Finance never shows income as zero because it could not be read.

## Old harvests

After release 2 every harvest starts as unpaid, because nobody recorded payments before. The manager filters to the
harvests that were paid, uses **Mark as paid in full** with each harvest's own date, and leaves out those still owed.
Part payments on the rest are entered by hand. No data is changed by script.

## How it is built

- **Contract.** A new library `finance/contract`, like `warehouse/contract`, with two interfaces in plain Java:
  - `HarvestSales`, provided by farm: the harvests of one company, and one harvest by id. Each has id, date, buyer,
    batch, pond, weight and value. The company is always a parameter and the query filters by it, because
    farm's own company filter is not set on finance's threads.
  - `HarvestPayments`, provided by finance: whether a harvest of a company has payments that were not reversed.
- **Start order.** Modules start before farm. `ModuleLauncher` gives farm `HarvestPayments` as it does `FeedWarehouse`,
  and gives finance `HarvestSales` once farm is up. Until then finance answers 503 for income only. If finance is not
  among the modules, farm deletes harvests as today.
- **Module rule.** `ModuleBoundariesTest` and the `AGENTS.md` line change to: farm may use `warehouse :: contract` and
  `finance :: contract`. Finance still uses no farm code.
- **Database.** One new table in finance's schema, `sale_payments`, shaped like `payments` with the harvest's id in
  place of the expense's. No foreign key, as the harvest is in another schema. No farm table changes, no new rights.
- **API.** New endpoints under finance's `/api/sales`: list with filters and totals, one sale, pay, pay many, reverse,
  and entries for the charts. No existing endpoint changes shape. Farm's delete gains one refusal.
- **Web.** The charts use the chart library the farm app already uses, loaded only on the Overview page.
- **Build setting.** Finance's web app needs the farm app's address for the correction link. That is one line in
  `.github/workflows/publish.yml` and one in `finance-ui/Dockerfile`; approving this design approves those two lines.

## Releases

| Release | Contents | Done when |
|---|---|---|
| 1. Show | Contract, Income page without payments, charts, balance per batch, date and batch in the harvest form | Totals per batch and month equal the farm app's, for every company |
| 2. Pay | Payments, marking many as paid, To do, refusal to delete a paid harvest | A part payment, a reversal and a refused deletion work live; old harvests are marked |
| 3. Remove | Farm menu and bookmark, dashboard charts | The farm app has no money pages |

In release 1 the Income page and the Overview show Sold only, with no received or owed amounts, so nothing looks unpaid
by mistake.
Each release can be undone by going back to the previous version. Payments recorded in release 2 stay in the database.

## Tests

- Finance: status and rounding; paying more than is due; two payments at once and marking many, on PostgreSQL;
  reversal; another company's harvest is not found; 503 while farm is missing.
- Farm: deletion refused with payments and allowed after their reversal; `HarvestSales` returns one company only when
  no company is bound to the thread.
- Together: `CombinedStartTest` reads a harvest through finance.
- Web: the Income page and its dialogs, the charts' numbers, the menu link, and the harvest form's new fields.

## Left to the builder

The exact names, how payments for one harvest are held one at a time, page sizes, and the look of the charts.
