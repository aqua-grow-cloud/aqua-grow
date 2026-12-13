# Harvest checkout: count default and review breakdown

Initiative `2026-12-13-harvest-checkout-defaults` | Status: built. The owner answered the draft on 2026-12-13 with the fish/shrimp rule; taken as go-ahead

Condensed form of phases 01-09 for a small change to an existing screen. Condensing is the owner's decision
(`troubleshooting.md`, "This workflow doesn't fit our project's situation").

## Why (Product Owner)

Operators usually harvest everything that is left, and they need to see what is taken off before they submit.

## Requirements (Business Analyst, Requirements Engineer)

| ID | Requirement | Acceptance |
|---|---|---|
| R1 | Choosing a fish type fills Count with the number available | 50 available: Count shows 50 and can be lowered. Changing fish type or pond resets it |
| R2 | Review shows the discount | Fish: "Discount (5%)" in kg, and the weight after it |
| R3 | Review shows the commission | The percentage entered and the amount in rupees |
| R4 | Review matches what is saved for shrimp | No discount, no rate adjustment, no commission |

R2 and R3 are already required by FRS-004 of the harvest checkout initiative; the screen never showed them.

R4 is a fault found while reading the code. The checkout does not tell the preview which kind of fish it is, so a
shrimp review takes 5% off although the saved record does not. It also sends the 0.2% commission for shrimp, so
shrimp harvests recorded through the checkout are saved with a commission; the harvest form sends 0.

## Design (Software Architect)

Owner's rule: the 5% discount and the commission apply to fish only. Shrimp has neither.

- API (`HarvestService`): commission is set to 0 for shrimp on create and edit, whatever the client sends. Added
  after the first draft, which was frontend only.
- `HarvestCheckoutDialog.vue`: Count filled on choosing a fish type; discount, weight after it and commission on the
  review; for shrimp none of these and no commission field.
- `HarvestPage.vue` and `HarvestEditDialog.vue`: no commission field for shrimp; the page also hides the discount line.
- A fish type with no cultivation type, or `OTHER`, is treated as fish, as before.
- Saved shrimp harvests are not changed. Editing one recalculates it without commission.

## Decisions

- Proposed, not yet confirmed by the owner: harvester-only users see the commission on the fish review, as it is worked
  out from figures they typed. Pull request #28 hides commission on saved records, so its review should know this.
- Code review: Next stays disabled until the fish type has loaded, so a shrimp review never shows fish deductions.

## Left as they are

- Count is set when the fish type is chosen; it does not follow a later change in available stock.
- A rejected submit still closes the checkout and loses what was typed (unchanged behaviour).
