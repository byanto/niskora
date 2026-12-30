# Pricing: read-only SKU pricing check and wider model

How pricing costs, confirmed store listings, marketplace fees, minimum purchases and margins work in niskora. Rule ids start with `PRC`.

Read [README.md](README.md) first. Terms are defined in [`GLOSSARY.md`](../../GLOSSARY.md) and are not redefined here.

> **What v1 builds.** In Step 2, immediately after the first Single SKU import and the Merchant SKU page, v1 builds **only** the read-only SKU pricing check for one Shopee store from a manually supplied, dated [pricing snapshot](../../GLOSSARY.md#pricing) (section 2, `PRC-37` to `PRC-50`), using the shared profit and minimum-buy rules of `PRC-10`, `PRC-15`, `PRC-17`, `PRC-18`, `PRC-24` and `PRC-25` (planned profit only in Step 2). Google Sheets remains the working source, and trying a candidate price saves and publishes nothing ([ADR 0007](../adr/0007-read-only-sku-pricing-starts-from-a-dated-store-snapshot.md)).
>
> **What waits until after real usage.** Sections 3 to 9 (`PRC-1` to `PRC-36`) record the reconciled wider pricing model from the December 2026 product review: [pricing groups](../../GLOSSARY.md#pricing), [real profit](../../GLOSSARY.md#pricing) from [Weighted Average Cost](../../GLOSSARY.md#cost), target and minimum acceptable margins, independent per-marketplace [recommended prices](../../GLOSSARY.md#pricing) with preferred price endings, [wholesale tiers](../../GLOSSARY.md#pricing) and Paket Hemat inheritance, recurring category review, manual-order price lists, internal price approvals and eventual external publication. None of those deferred capabilities is a prerequisite for the Step 2 read-only check.

## 1. Scope

- **PRC-1** Pricing models normal prices only. Promotions, vouchers and flash sales are not modelled. Legacy `Special Price` values on older listings are outside v1 and revisited only if external distribution requires them later.
- **PRC-2** During v1's Step 2 milestone, Google Sheets remains the working source and niskora is strictly read-only for prices: trying a price saves nothing in niskora and publishes nothing externally. In the wider model, approving a price decision inside niskora and publishing it externally are separate tracked actions, manual updates in BigSeller or Seller Center remain supported during transition, and any external distribution or marketplace API integration requires its own later decision and verification of what appeared live.
- **PRC-3** Working out landed cost, storing exchange rates, and recording purchase vouchers or delivery cost are not part of niskora. The owner calculates landed cost outside niskora and sets the padded [pricing cost](../../GLOSSARY.md#cost).

_Sources: [Pricing model](https://github.com/byanto/niskora/issues/13), [Bringing in the Google Sheets and Grist data](https://github.com/byanto/niskora/issues/28), December 2026 product review ([ADR 0007](../adr/0007-read-only-sku-pricing-starts-from-a-dated-store-snapshot.md))._

## 2. v1 Step 2: Read-only SKU pricing check for one Shopee store

- **PRC-37** `pricing` is its own module, owning the `pricing` database schema and depending only on `catalogue` (and shared `common`). In Step 2 it holds one versioned [pricing snapshot](../../GLOSSARY.md#pricing) slot (starting at version `0` when empty) for one Shopee [store](../../GLOSSARY.md#orders), uploaded as a `.xlsx` workbook on the Pricing snapshot screen under Setup and never on BigSeller's Imports screen. Uploading a valid workbook with a matching `If-Match` version (`PRC-50`) increments the version, replaces the active snapshot as a whole in one database transaction and records the store nickname, marketplace (`SHOPEE`), snapshot date, original file name, uploader and upload timestamp. The uploaded `.xlsx` bytes are parsed in memory and are exempted from Object Storage original-file retention ([platform.md](platform.md), PLT-21; [ADR 0007](../adr/0007-read-only-sku-pricing-starts-from-a-dated-store-snapshot.md)), while PostgreSQL retains the validated snapshot rows, upload metadata and source-row provenance. `pricing` also serves a downloadable empty `.xlsx` template with the required sheets and column headers.
- **PRC-38** A pricing snapshot workbook has four sheets, trimmed on read, with exact header names:

  1. `Snapshot` (exactly one data row):
     - `Store Nickname` (required text, such as `SHP - KIRANA`)
     - `Marketplace` (required text; must be `Shopee` in Step 2, case-insensitive)
     - `Snapshot Date` (required ISO business date `YYYY-MM-DD`)
     - `Order Processing Fee` (required non-negative rupiah amount per order, such as `1250`)
     - `Admin Fee Rate` (required percentage rate in `[0, 1)`, or text ending in `%` such as `10.00%`)
     - `Admin Fee Cap` (optional positive rupiah cap per unit; blank means uncapped)
     - `Affiliate Allowance Rate` (required percentage rate in `[0, 1)`)
     - `Advertising Allowance Rate` (required percentage rate in `[0, 1)`)
     - `Other Allowance Rate` (required percentage rate in `[0, 1)`)
     - `Fee Source` (required text naming the fee schedule and allowance provenance, such as `Shopee schedule 2026-12-01; Kirana fee sheet row 2`)
  2. `Category Fees` (zero or more rows, unique by `Marketplace Category`):
     - `Marketplace Category` (required text carrying the observed category ID and path, such as `200410 - Home & Living/Kitchen Utensils/Baking Tools`)
     - `Category Fee Rate` (optional percentage rate in `[0, 1)`; blank means the category's fee rate is unverified)
     - `Category Fee Cap` (optional positive rupiah cap per unit, such as `60000`; allowed only when `Category Fee Rate` is present)
     - `Fee Schedule Source` (required text naming the notice, effective date, size class and group or reason unverified)
  3. `SKU Pricing` (zero or more rows, unique by `Merchant SKU`, for Single SKUs whose working-sheet cost row has been confirmed):
     - `Merchant SKU` (required Single SKU code known to `catalogue`)
     - `Pricing Cost` (required non-negative rupiah amount per unit)
     - `Intended Selling Price` (optional positive rupiah amount per unit from the working sheet)
     - `Intended Minimum Buy` (optional integer `>= 1` from the working sheet)
     - `Source Document` (required text naming the working workbook or tab)
     - `Source Row` (required text naming the confirmed row, such as `Daftar Barang row 84`)
  4. `Listings` (zero or more rows, unique within the store snapshot by `Product ID` and `Variation ID` where empty `Variation ID` counts as one value, so at most one Single SKU maps to each buyable variation while one Single SKU can map to several listings):
     - `Merchant SKU` (required Single SKU code known to `catalogue`)
     - `Product ID` (required text: Shopee's `Kode Produk`)
     - `Listing Title` (required text: Shopee's `Nama Produk`, consistent across all rows sharing `Product ID`)
     - `Variation ID` (optional text: Shopee's `Kode Variasi`)
     - `Variation Name` (optional text: Shopee's `Nama Variasi`)
     - `Variation SKU` (optional text: Shopee's variation `SKU`, kept for traceability because it differs from the Merchant SKU code)
     - `Listing Price` (required positive rupiah amount per unit: Shopee's exported normal `Harga`)
     - `Exported Minimum Buy` (optional integer `>= 0`: Shopee's exported `Min. Jumlah Pembelian` resolved to the listing, consistent across all rows sharing `Product ID`; blank means unverified)
     - `Marketplace Category` (optional text, consistent across all rows sharing `Product ID`; when present, if it matches a row in `Category Fees` it uses that row's rate, cap and source, and if absent from `Category Fees` or blank its category fee rate is unverified)
     - `Mapping Source` (required text naming the mapping file and row, such as `sku_mapping.xlsx row 45`)
     - `Sales Source` (required text naming the sales export file, date and row, including the first-variation row when the listing minimum came from it)
     - `Category Source` (optional text naming the media export file, date and row; required when `Marketplace Category` is present)

- **PRC-39** Validation rejects a faulty workbook as a whole, changing nothing in the database and leaving the active snapshot and its version unchanged. Faults include: not a readable `.xlsx`, missing or renamed sheets or required headers, more or fewer than one row in `Snapshot`, `Marketplace` other than `Shopee`, an unknown Merchant SKU code or a Combination SKU in `SKU Pricing` or `Listings` (checked against `catalogue`, ENG-20), duplicate `Marketplace Category` rows in `Category Fees`, duplicate `Merchant SKU` rows in `SKU Pricing`, duplicate `(Product ID, Variation ID)` mappings in `Listings` (treating blank `Variation ID` as one value), conflicting listing-level facts (`Listing Title`, `Marketplace Category` or `Exported Minimum Buy`) across `Listings` rows that share the same `Product ID` (PRC-10, PRC-17), negative amounts, zero or negative prices, `Intended Minimum Buy` below `1`, `Exported Minimum Buy` below `0` or non-integer, any percentage rate `< 0` or `>= 1` (preventing unformatted `10` from being read as `1000%`), `Category Fee Cap` without `Category Fee Rate`, `Marketplace Category` without `Category Source`, or any listing whose applicable percentage fees plus allowances sum to `>= 1`. A structural failure answers `400`; row business-rule failures answer `422` listing every faulty row and field pointer at once (ENG-82).
- **PRC-40** The pricing snapshot date is not a BigSeller import data set. It never alters the shell's BigSeller freshness chip or the Imports daily checklist (FND-83 to FND-85). Both the Pricing snapshot screen and the Merchant SKU page display the snapshot's `Snapshot Date`, store nickname and upload timestamp separately.
- **PRC-41** On Shopee, a listing's exported `Min. Jumlah Pembelian` value of `0` means no minimum restriction was set and a buyer can order one piece. When `Exported Minimum Buy` is `0`, niskora keeps `0` visible as the exported value and resolves the listing's effective marketplace [minimum buy](../../GLOSSARY.md#pricing) to `1`. When `Exported Minimum Buy` is an integer `m >= 1`, both exported and effective marketplace minimum buy are `m`. When `Exported Minimum Buy` is blank, the listing's marketplace minimum buy remains `unknown`.
- **PRC-42** Given unit selling price `P` (`> 0`), order quantity `Q` (integer `>= 1`), confirmed unit [pricing cost](../../GLOSSARY.md#cost) `C` (`>= 0`), fixed per-order marketplace fee `F_order` (`>= 0`), applicable marketplace percentage fees `(r_i, cap_i)` (here Admin fee and the listing's verified Category fee) and owner percentage [allowances](../../GLOSSARY.md#pricing) `a_j` (Affiliate, Advertising and Other), niskora assumes the buyer orders only this item at `Q` so the order bears `F_order` once, and computes in exact `BigDecimal` arithmetic:
  1. Buyer total (order selling revenue): `buyerTotal = P * Q`.
  2. Each percentage fee per unit: `unitFee_i = min(P * r_i, cap_i)` when `cap_i` is set, otherwise `P * r_i`; order fee: `orderFee_i = unitFee_i * Q`.
  3. Total marketplace fees for the order: `orderMarketplaceFees = sum(orderFee_i) + F_order` (with per-unit marketplace fees `orderMarketplaceFees / Q`).
  4. Each allowance for the order: `orderAllowance_j = (P * a_j) * Q`; total allowances for the order: `orderAllowances = sum(orderAllowance_j)`, kept separate from marketplace fees.
  5. Order pricing cost: `orderCost = C * Q`.
  6. Total order [planned profit](../../GLOSSARY.md#pricing): `orderProfit = buyerTotal - orderMarketplaceFees - orderAllowances - orderCost`.
  7. Unit planned profit: `unitProfit = orderProfit / Q`.
  8. Planned margin: `margin = orderProfit / buyerTotal`.

  Order totals are computed before dividing by `Q`, so non-terminating per-unit fixed-fee shares (such as `Rp 1.250 / 3`) never introduce rounding drift into `orderProfit` or `margin`. API money fields serialize to 2 decimal places (`HALF_UP`, ENG-80) and margin ratios serialize as decimal fractions rounded to 4 decimal places (`HALF_UP`, such as `0.2068` for `20.68%`).
- **PRC-43** Incomplete coverage never guesses zero for a missing cost, fee or minimum. For each confirmed listing variation of a Single SKU:
  - If the Single SKU has no row in `SKU Pricing`, `Pricing Cost` is shown as not confirmed and the listing's planned profit and margin are `unknown` (`PRICING_COST_UNCONFIRMED`).
  - If the listing's `Exported Minimum Buy` is blank, the listing's marketplace minimum buy, planned profit at minimum purchase and margin are `unknown` (`MINIMUM_BUY_UNVERIFIED`).
  - If the listing's `Marketplace Category` is blank or has no verified `Category Fee Rate` in `Category Fees`, the category fee, planned profit and margin are `unknown` (`CATEGORY_FEE_UNVERIFIED`).
  - All known fields of the SKU and listing (exported price, variation identifiers, observed category text, known minimums and source-row provenance) still display in full.
- **PRC-44** When a Single SKU has an `Intended Selling Price` in `SKU Pricing`, the Merchant SKU page shows it alongside each listing's exported `Listing Price` and highlights when they differ. When `Intended Minimum Buy` is present, it is shown and labelled separately as the intended minimum from the working sheet, distinct from each listing's marketplace minimum buy.
- **PRC-45** Every figure on the Merchant SKU pricing view is traceable to its recorded source in the snapshot: the SKU cost and intended price/minimum to `Source Document` and `Source Row`, each listing variation to `Mapping Source`, `Sales Source` and `Category Source`, and the fees and allowances to `Fee Source` and `Fee Schedule Source`.
- **PRC-46** From any confirmed listing variation on the Merchant SKU page whose Single SKU has a confirmed `Pricing Cost` and whose listing has a verified `Category Fee Rate`, a user can simulate another unit selling price and order quantity without saving or publishing anything:
  - The user can prefill the SKU's `Intended Selling Price` in one action when present, or type any positive rupiah unit price.
  - While the observed listing profitability always uses the listing's effective marketplace minimum buy (`PRC-41` to `PRC-43`), starting a price trial preselects the SKU's `Intended Minimum Buy` from the working sheet (clearly labelled) when available, falling back to the listing's verified effective marketplace minimum buy and then to `1`. The quantity selector lets the user switch freely between the labelled working-sheet intended minimum, the listing's marketplace minimum (when verified) and any integer quantity `>= 1`, leaving the observed listing figures unchanged.
  - Simulation is served by a stateless, read-only `GET` endpoint on `pricing` that runs the exact formula of `PRC-42` against the listing's snapshot fee, cap, allowance and cost inputs.
- **PRC-47** Trying a price writes nothing to PostgreSQL, emits no event, changes no other listing on the page, alters no stored snapshot figure and sends nothing to BigSeller or Shopee. Resetting the simulation or reloading the page shows the unchanged snapshot figures, and the view states plainly that Google Sheets remains the working source.
- **PRC-48** When no pricing snapshot has been uploaded yet, the Merchant SKU pricing section shows an empty state linking to the Pricing snapshot screen. When a snapshot is active but holds neither `SKU Pricing` nor `Listings` rows for a Single SKU, the section shows the active snapshot date and states that this Merchant SKU is not covered in the current snapshot. For a Combination SKU (once Combination SKUs are imported), the Step 2 section states that store listing snapshots cover Single SKUs only.
- **PRC-49** Step 2 pricing requires neither `orders` (order history) nor `stock` (`Weighted Average Cost`), and labels every profit and margin figure as an estimated planned figure from the dated snapshot's pricing cost and fee assumptions rather than actual marketplace settlement.
- **PRC-50** Uploading a pricing snapshot carries `@WithoutIdempotencyKey` (ENG-85, because multipart boundaries change on every send) and requires an `If-Match` version precondition (`ENG-87`, `FE-80`, `FE-81`). Reading the snapshot slot returns its current `version` and `ETag` (`"0"` before any upload, incremented by `1` on each accepted upload). `pricing` locks the snapshot-state row during upload and checks `If-Match`: a missing header answers `428`, a malformed header answers `400`, and a stale version answers `412` (`VERSION_MISMATCH` with the active snapshot's `changedAt` and `changedBy`), so a delayed or repeated upload after a lost response cannot overwrite a newer snapshot uploaded in the meantime.

_Sources: December 2026 product review ([ADR 0007](../adr/0007-read-only-sku-pricing-starts-from-a-dated-store-snapshot.md))._

## 3. Cost (wider model)

- **PRC-4** niskora distinguishes two costs. The [pricing cost](../../GLOSSARY.md#cost) is the owner's deliberately padded reference figure (supplied per confirmed Single SKU in Step 2's dated snapshot, and maintained per [pricing group](../../GLOSSARY.md#pricing) in the wider model), so selling prices need not follow ordinary shifts in exchange rates or freight. The [Weighted Average Cost](../../GLOSSARY.md#cost) is BigSeller's figure per physical Single SKU, freight included, brought in by Step 3's [inventory snapshot](../../GLOSSARY.md#stock).
- **PRC-5** Keep Merchant SKU, [SPU](../../GLOSSARY.md#catalogue), [pricing group](../../GLOSSARY.md#pricing) and [listing](../../GLOSSARY.md#catalogue) distinct. BigSeller SPUs are incomplete, so in the wider model a niskora pricing group covers a confirmed set of Single SKUs that share one pricing cost and default pricing settings (typically colours of one size, while different sizes can have separate pricing groups even when their prices happen to match). SKU prefixes and mappings serve only as clues; membership is confirmed before settings inherit, and no matching BigSeller pricing group is required. A [Combination SKU](../../GLOSSARY.md#catalogue)'s pricing cost is the sum of its components'. BigSeller's Reference Cost Price is never imported, and movements in Weighted Average Cost never change the pricing cost automatically.

_Sources: [Pricing model](https://github.com/byanto/niskora/issues/13), [v1 scope corrections from the export findings](https://github.com/byanto/niskora/issues/17), December 2026 product review._

## 4. Selling prices, minimums and overrides (wider model)

- **PRC-6** Each [marketplace](../../GLOSSARY.md#orders) has a current operational role during the BigSeller linkage transition:

  | Transitional role | Marketplaces today | How prices are maintained today |
  | --- | --- | --- |
  | [Anchor](../../GLOSSARY.md#pricing) | Shopee | decided directly |
  | [Linked](../../GLOSSARY.md#pricing) | TikTok, Lazada | linked in BigSeller from Shopee via a [price ratio](../../GLOSSARY.md#pricing) where linkage is configured, while recommended prices are still calculated independently per marketplace (PRC-20) |
  | [Independent](../../GLOSSARY.md#pricing) | Manual, Blibli | decided directly (Blibli currently follows Shopee manually; Manual has its own fee-free direct price list) |

- **PRC-7** Keep suggested ([recommended](../../GLOSSARY.md#pricing)), approved (intended) and last observed marketplace prices separate. Default selling prices in the wider model start per pricing group and marketplace across stores, while observed prices live on each [listing variation](../../GLOSSARY.md#catalogue). Distinguish a price yet to be decided (`unset`) from an item deliberately not offered on a marketplace.
- **PRC-8** Where BigSeller's Information Linkage is active during the transition, the resulting linked price rounds to the whole rupiah as BigSeller does. Actual link membership and rounding are verified before relying on them.
- **PRC-9** Transitional BigSeller price ratios are recorded per pricing group or Merchant SKU per linked marketplace so niskora can preview the consequences for linked listings before an anchor price or ratio changes.
- **PRC-10** Distinguish the owner's intended [minimum buy](../../GLOSSARY.md#pricing) (for a pricing group or Single SKU on a marketplace) from each listing's observed marketplace minimum buy. Two listings selling the same Merchant SKU in one store can have different marketplace minimums. On Shopee, the minimum appears once on a listing's first variation row, blank cells on later variation rows of that listing share it, buyers can combine variations within the listing to meet it, and an exported `0` resolves to an effective minimum of `1` while keeping `0` visible (PRC-41). An unverified minimum remains `unknown`.
- **PRC-11** Deliberate store exceptions and individual listings can override selling price, minimum buy or [wholesale tiers](../../GLOSSARY.md#pricing) independently of one another while retaining the same Single SKU, pricing cost and warehouse stock.
- **PRC-12** Wholesale tiers are quantity-and-unit-price breaks on marketplaces that support them (such as Shopee and the Manual direct-order price list). In the wider model they use reusable templates by product price with per-tier margin targets, show buyer totals and order profit on both sides of each quantity threshold, warn when an extra piece lowers the buyer's total or order profit (showing the recovery quantity), and allow Paket Hemat listings (such as a 10-piece individual-unit minimum) to inherit the matching tier price while comparing identical quantities against the regular listing.
- **PRC-13** A Combination SKU has its own selling price, shown against the sum of its components' prices. It has different inventory semantics from a Paket Hemat listing whose minimum purchase is N individual Single SKU pieces.

_Sources: [Pricing model](https://github.com/byanto/niskora/issues/13), December 2026 product review._

## 5. Fees, categories and allowances (wider model)

- **PRC-14** A [fee schedule](../../GLOSSARY.md#pricing) belongs to a marketplace and records its source notice or table, effective date, applicable store status (such as non-Mall vs Mall), optional programmes (such as Gratis Ongkir XTRA) and size class (all products are regular size for now). A new schedule requires owner approval before becoming active and previews its margin impact first.
- **PRC-15** A [fee](../../GLOSSARY.md#pricing) is either a percentage of selling price, optionally varying by the listing's [marketplace category](../../GLOSSARY.md#pricing) and subject to an optional per-unit cap in rupiah, or a fixed rupiah charge per order. Manual direct orders have no marketplace fees.
- **PRC-16** Stores on a marketplace share a fee schedule when their store status and programme participation match, and can hold separate schedules when those differ.
- **PRC-17** Observed marketplace category belongs to each [listing](../../GLOSSARY.md#catalogue) (keyed by store and marketplace product ID, with category ID and full path), never to an entire SPU. Two listings of the same Merchant SKU in the same store can sit in different observed categories and pay different fees. In the wider model, the last verified observed category governs current margin while a preferred or proposed accurate category is tracked separately as a scenario until verified in a fresh Seller Center export.
- **PRC-18** An [allowance](../../GLOSSARY.md#pricing) is the owner's percentage assumption per marketplace for ads, affiliate commission or other variable selling costs. Allowances are always stored, totalled and shown separately from marketplace fees.

_Sources: [Pricing model](https://github.com/byanto/niskora/issues/13), December 2026 product review._

## 6. Margin, recommendations and profit (wider model)

- **PRC-19** In the wider model, each pricing group has both a [target margin](../../GLOSSARY.md#pricing) and a lower minimum acceptable margin, inherited from business defaults with optional per-group and per-marketplace overrides.
- **PRC-20** [Recommended prices](../../GLOSSARY.md#pricing) are calculated independently for each marketplace from that marketplace's own fees, caps, allowances, minimum buy, pricing cost and target margin. Changing a Shopee fee never alters TikTok's independent recommended price. Both directions of the minimum-buy calculation are supported in the wider model: suggesting a price for a given minimum quantity, and suggesting a minimum quantity for a given price.
- **PRC-21** In the wider model, recommended prices support configurable preferred price endings (such as `490`, `500`, `900` and `990`), showing nearby lower and upper candidates with their margins and recommending the closest preferred ending that meets the target margin while allowing a deliberate override with a warning.
- **PRC-22** During the BigSeller linkage transition, linked marketplaces show the ideal independent recommended price alongside the attainable BigSeller [price ratio](../../GLOSSARY.md#pricing), resulting rounded price and resulting margin.
- **PRC-23** Where listings or variations sharing one BigSeller linkage rule differ in margin, the transitional preview flags the lowest-margin member so a shared ratio or price protects it unless the owner accepts an explicit exception.
- **PRC-24** At unit price `P` and quantity `Q`, order revenue, capped percentage fees, once-per-order fixed fees, separate allowances, order profit, unit profit and margin (`orderProfit / buyerTotal`) follow the exact order-level formula in `PRC-42`.
- **PRC-25** [Planned profit](../../GLOSSARY.md#pricing) uses the pricing cost. [Real profit](../../GLOSSARY.md#pricing) (added once inventory snapshots supply Weighted Average Cost) uses the Single SKU's Weighted Average Cost under the same price and fee assumptions. Actual marketplace settlement can still differ from both estimates.
- **PRC-26** For a wholesale tier or a listing with a multi-piece minimum buy, fixed per-order fees are spread once over that tier's or listing's quantity `Q`.

_Sources: [Pricing model](https://github.com/byanto/niskora/issues/13), December 2026 product review._

## 7. Flags and repricing posture (wider model)

- **PRC-27** Once Weighted Average Cost is available, niskora shows the Weighted Average Cost range across members of a pricing group alongside the group's pricing cost.
- **PRC-28** In the wider model, niskora flags a review when:
  1. the highest Weighted Average Cost in a pricing group exceeds its pricing cost;
  2. either planned margin or real margin drops below the minimum acceptable margin (if margins remain acceptable after a cost or fee rise, keep the price; when fees fall, retain the price by default unless comparable competitor data justifies a lower suggestion; deliberate low margins or losses can be accepted);
  3. an extra piece across a wholesale tier threshold lowers the buyer's total or total order profit, or a regular listing is cheaper than its Paket Hemat counterpart at the same quantity;
  4. shared-price listings sit in categories with different fees, flagging the lowest-margin listing.

_Sources: [Pricing model](https://github.com/byanto/niskora/issues/13), [v1 scope corrections from the export findings](https://github.com/byanto/niskora/issues/17), December 2026 product review._

## 8. History, category verification and listing lifecycle (wider model)

- **PRC-29** Once editable pricing is built, every change to a pricing group, pricing cost, approved price, minimum buy, wholesale tier, price ratio, fee schedule, category decision or allowance records who made it and when.
- **PRC-30** Seller Center verification in the wider model matches sales and media exports by store and marketplace product ID (`Kode Produk`), comparing normal prices, listing minimums and category IDs (resolving blank target IDs only from a unique full path, and flagging parent-only proposals to check the child category).
- **PRC-31** Category review distinguishes proposed, approved, awaiting verification, verified, blocked and dismissed states per listing. If an expected listing is absent from a newer Seller Center export, it is marked [not seen](../../GLOSSARY.md#imports) with its tasks paused until removal is confirmed, leaving the Merchant SKU and its other listings intact. Removing a listing, marking a [Discontinued Merchant SKU](../../GLOSSARY.md#catalogue) (stop buying, sell remaining stock) and retiring a Merchant SKU from BigSeller's catalogue remain distinct states.
- **PRC-32** Prices in order exports are never checked against selling prices, because order exports include promotions and vouchers.

_Sources: [Pricing model](https://github.com/byanto/niskora/issues/13), December 2026 product review._

## 9. Where the figures come from

- **PRC-33** Google Sheets remains the working source in v1. Step 2 brings in a manually supplied, dated [pricing snapshot](../../GLOSSARY.md#pricing) for one Shopee store (`PRC-37`), and v1 does not directly parse raw Google Sheets workbooks or Grist files.
- **PRC-34** Because a working-sheet code often represents a family while different sizes under that code can sit on separate rows with different costs, every Single SKU cost in a pricing snapshot (and later in pricing-group onboarding) requires a confirmed size and source-row match. Unconfirmed Single SKUs leave their pricing cost and margin unknown.
- **PRC-35** Deferred until wider pricing onboarding: reconciling remaining working-sheet codes that lack a BigSeller SPU, resolving cross-source size label discrepancies, and onboarding the other stores and marketplaces.
- **PRC-36** Deriving linked prices through BigSeller's Information Linkage ratio is a transitional arrangement, not a permanent commitment. Reassessing Master Produk, manual-order price lists, multi-store rollouts and authorised marketplace APIs waits until real usage of the Step 2 read-only pricing check and Step 3 inventory snapshots guides the next priority.

_Sources: [Bringing in the Google Sheets and Grist data](https://github.com/byanto/niskora/issues/28), [Pricing model](https://github.com/byanto/niskora/issues/13), [v1 scope corrections from the export findings](https://github.com/byanto/niskora/issues/17), December 2026 product review._
