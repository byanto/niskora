# Read-only SKU pricing starts in Step 2 from a dated store snapshot

niskora introduces a small `pricing` module in Step 2, immediately after the first Single SKU import and the Merchant SKU page, to give a read-only SKU pricing check for one Shopee store while Google Sheets stays the working source. `pricing` depends only on `catalogue` and loads a manually supplied, dated `.xlsx` pricing snapshot through its own Setup screen rather than through BigSeller's `imports` pipeline. We chose this over waiting until after Step 9, and over parsing raw Google Sheets and Shopee Seller Center workbooks directly, because Shopee variation SKUs do not match BigSeller Merchant SKU codes, one working-sheet parent code can cover different sizes at different costs that require human confirmation, and two listings of the same Merchant SKU in one store can carry different marketplace categories, prices and minimum-buy rules.

Price trials run through a read-only `GET` calculation endpoint on the backend domain model so fee caps, fixed-fee amortisation and margin rounding live in one place and trying a price cannot save or publish anything. Any Single SKU or listing lacking a confirmed pricing cost, verified minimum buy or verified category fee rate keeps its planned profit and margin unknown rather than assuming zero.

The uploaded `.xlsx` snapshot workbook is parsed in memory and exempted from Object Storage original-file retention (`PLT-21`), keeping `PLT-11`'s three bucket prefixes untouched while PostgreSQL retains the validated snapshot rows, upload metadata, version counter and source-row provenance. Snapshot replacements require an `If-Match` version precondition (`ENG-87`, starting from `"0"` before the first upload) rather than auto-retrying without a precondition, so a delayed retry cannot silently overwrite a newer snapshot.

## Considered options

- Wait until after Step 9 and build the full editable pricing module at once, after orders, stock history, Weighted Average Cost and the agent exist. Rejected because order history adds nothing to checking planned margin on a listing, and postponing the first useful price check delays real feedback from daily decisions.
- Parse raw Google Sheets workbooks, BigSeller SKU mapping exports and Shopee Seller Center sales and media exports directly inside `imports`. Rejected for v1 because working-sheet column layouts vary across stores, parent codes with multiple sizes cannot be joined safely to Single SKUs without human confirmation, and `imports` and Object Storage lifecycle prefixes are reserved for BigSeller's four operational data sets.
- Compute simulated prices in the browser in TypeScript. Rejected because duplicating capped percentage fees, per-order fixed fees and `BigDecimal` rounding rules across Java and TypeScript invites drift when fee rules evolve.

## Consequences

- `pricing` owns its own `pricing` PostgreSQL schema, depends on no `ObjectStorage` area, and refers to `catalogue` by Merchant SKU code and to stores by Store Nickname ([ADR 0003](0003-one-database-schema-per-module.md)), needing neither `orders` nor `stock` in Step 2.
- The pricing snapshot date is shown on the pricing view and on the Pricing snapshot screen, separate from `imports`' BigSeller freshness chip and daily checklist.
- When Step 3 brings inventory snapshots and Weighted Average Cost, real profit can be added beside planned profit without reworking the listing model or provenance fields.
- Direct Seller Center export verification, pricing groups, target and minimum margins, independent multi-marketplace price recommendations, wholesale tier management, approvals and external publication wait until real usage of this read-only slice justifies them.
