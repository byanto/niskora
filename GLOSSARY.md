# niskora

The business brain that sits beside BigSeller for a multi-store Indonesian e-commerce seller. It turns BigSeller exports into a trusted catalogue, order history and stock history, and builds restock advice, purchase orders and analysis on top.

Where BigSeller has a name for a thing, niskora uses that name. niskora coins a term only for things BigSeller has no word for.

## Language

### Imports

**Export**:
A file, or a zip of files, produced by BigSeller for one data set and one filter.
_Avoid_: Dump, report, download

**Export time**:
The moment BigSeller made an export, read from the 17 digits at the end of the file's name. A renamed file has none.
_Avoid_: File date, upload time

**Import**:
One upload of one export, accepted or rejected as a whole, with a report of what it changed.
_Avoid_: Sync, load, ingestion

**History load**:
The one-off import of all past orders and stock movements that BigSeller still holds, done at go-live.
_Avoid_: Backfill, migration

**Held package**:
A package kept out of the order history because one of its lines names a Merchant SKU the catalogue does not know yet. Only a package that is not in a final status is held, and only until a Merchant SKU list newer than its export has been imported; a line still unknown then becomes an unmapped line.
_Avoid_: Failed row, quarantined order, rejected package

**Not seen**:
The state of a package or Merchant SKU that a later export should have contained but did not. It is reported and never treated as a deletion.
_Avoid_: Missing, deleted, dropped

**Stale**:
A data set whose last successful import is older than its allowed age.
_Avoid_: Outdated, expired

**Business day**:
Midnight to midnight in Jakarta time (WIB).
_Avoid_: Day, calendar day

### Catalogue

**Catalogue**:
All the Merchant SKUs niskora knows, retired ones included.
_Avoid_: Product list, supplier catalogue, inventory

**Merchant SKU**:
A sellable item identified by its Merchant SKU code, which is the key that joins every export. It is either a Single SKU or a Combination SKU.
_Avoid_: SKU, product, item, variant

**Single SKU**:
A Merchant SKU that is one physical item and holds stock.
_Avoid_: Simple SKU, base SKU

**Combination SKU**:
A Merchant SKU that is sold as one item and stands for fixed quantities of Single SKUs. It holds no stock of its own.
_Avoid_: Bundle, kit, multi-pack

**Component**:
A Single SKU in its role as part of a Combination SKU.
_Avoid_: Child SKU, bundle item

**Retired Merchant SKU**:
A Merchant SKU that is no longer in BigSeller's Merchant SKU list but is kept with all its history.
_Avoid_: Deleted SKU, inactive SKU, archived SKU

**Discontinued Merchant SKU**:
A Merchant SKU the business has decided not to buy again. It is still sold until its stock runs out and never gets restock advice. A whole SPU can be discontinued at once.
_Avoid_: Retired, inactive, dead stock, do-not-restock

**SPU**:
The Merchant SKUs that share the part of their code before the first `-`. A Merchant SKU whose code breaks that rule is an SPU of one, and a Combination SKU belongs to no SPU by its code. Every SPU belongs to exactly one company.
_Avoid_: Product, product family, parent SKU, variant group

**Company**:
One of the three businesses under the same owner (Kirana, Senja, Lumio), each owning its SPUs and its stores. Stock, demand and the warehouse are shared across all three.
_Avoid_: Brand, store, business unit, label

**Listing**:
A product page in a store, identified by the store and the marketplace's product ID, that offers one or more listing variations. One Merchant SKU can be sold on several listings, even within one store.
_Avoid_: Product, store SKU, marketplace product

**Listing variation**:
One buyable choice on a listing, with its own marketplace variation ID, variation code and price, mapped to a Merchant SKU.
_Avoid_: Variant, SKU, store SKU

### Orders

**Marketplace**:
The selling platform a store belongs to, as the order export names it: Shopee, Lazada, TikTok, Blibli or Manual. Every store is on exactly one.
_Avoid_: Platform, channel, Other

**Store**:
One sales channel account, identified by its BigSeller Store Nickname: a marketplace shop, or a built-in channel such as Manual Orders. Every store in an order export counts. A store belongs to at most one company and may sell any company's Merchant SKUs.
_Avoid_: Shop, channel, account, brand

**Order**:
The marketplace's own grouping of one or more packages under one Order No. It holds nothing of its own in niskora.
_Avoid_: Sale, transaction

**Package**:
One parcel of an order, identified by its Package No. It is the unit an order export is imported by and the unit demand and destinations are counted in.
_Avoid_: Shipment, parcel, order

**Package line**:
One Merchant SKU and its quantity in one package.
_Avoid_: Order line, order item, row

**Component line**:
A package line created for one component of a Combination SKU that the package contains. It sits beside the Combination SKU's own package line.
_Avoid_: Expanded line, child line

**Unmapped line**:
A package line with no Merchant SKU, because BigSeller no longer knows the Merchant SKU or never knew it. It keeps the code and title as exported, belongs to no SPU and is never demand.
_Avoid_: Deleted SKU line, unknown line, orphan line

**Hub package**:
A package that sends one unit ahead to a Shopee hub before any buyer has ordered it. Shopee later matches it to a buyer's order, and the buyer's own package is the customer order. A hub package is never a customer order and never demand.
_Avoid_: Matched package, FBS order, hub order

**Final status**:
A package status in which its lines no longer change: Completed, Canceled, or Return & Refund. Other details can still be updated, and a Return & Refund package can go back to Completed.
_Avoid_: Closed, done, terminal status

**Abandoned package**:
A package that is not in a final status, never left the warehouse, and was ordered more than 90 days before the newest order export. It is never demand and is left out of location analysis.
_Avoid_: Stuck package, expired order, dead order

**Demand**:
The units of a Single SKU that buyers ordered, counted from the package lines and component lines of every package that is neither Canceled nor abandoned, on the business day of its Order Time. A returned package still counts, and so does a package that shipped and never reached a final status. A Combination SKU's own line, an unmapped line, a hub package and a stock movement are never demand.
_Avoid_: Sales, units sold, consumption

**Buyer**:
The person a package was sold to, known only through the fields on that package. niskora keeps no record of a buyer across packages.
_Avoid_: Customer, client, recipient

**Destination**:
The place a package is shipped to, in the marketplace's own words and as far as it reveals them: province, city and district. A package whose destination is masked or empty has an unknown destination.
_Avoid_: Address, location, region

### Locations

**Place**:
An official province, city or district from the government's list. A city is either a kota or a kabupaten, and every district lies in one city and every city in one province.
_Avoid_: Region, area, location, regency

**Place alias**:
A spelling a marketplace uses for a place, mapped to that place automatically or by a user.
_Avoid_: Mapping, synonym, correction

**Unmatched destination**:
A destination with a spelling that maps to no place yet. Its package counts as unknown below the last level that did match.
_Avoid_: Unknown location, bad address, unmapped destination

### Stock

**Warehouse**:
The single place stock is counted for. The second building is shelves inside it, not a warehouse of its own.
_Avoid_: Location, building, gudang

**On hand**:
The units of a Single SKU physically in the warehouse. "Stock" with no other word means on hand.
_Avoid_: Physical stock, total stock, quantity

**Allocated**:
The on-hand units already promised to packages that have not left the warehouse.
_Avoid_: Reserved, locked, committed

**Available**:
On hand minus allocated.
_Avoid_: Free stock, sellable stock

**On the way**:
The units ordered from a supplier and not yet received, as BigSeller reports them.
_Avoid_: In transit, incoming, on order

**Inventory snapshot**:
BigSeller's Inventory List as exported on one business day: the stock figures and Weighted Average Cost of every Merchant SKU.
_Avoid_: Stock snapshot, stock level, balance

**Stock movement**:
One recorded change to a Single SKU's on-hand stock, with the stock before and after, its type and the document that caused it. A move between shelves changes no total and is not a stock movement.
_Avoid_: Stock transaction, stock in/out record, inventory log

**Purchase Stock-In**:
A stock movement that records goods received from a supplier, carrying BigSeller's own purchase document number.
_Avoid_: Receipt, goods received, delivery

**Stock history gap**:
A break in a Single SKU's chain of stock movements, where one movement's stock after does not match the next one's stock before.
_Avoid_: Missing movement, hole

### Cost

**Weighted Average Cost**:
What a Single SKU's stock really cost per piece, freight included, averaged over the purchases still in stock. It is BigSeller's figure, taken as is.
_Avoid_: Actual cost, COGS, cost price

**Pricing cost**:
The deliberately padded cost per piece the owner sets selling prices against, so prices need not follow every change in exchange rate or freight. Single SKUs in the same pricing group share one pricing cost, and a Combination SKU's is the sum of its components'.
_Avoid_: COGS, reference cost price, reference COGS, standard cost

### Pricing

**Pricing group**:
A confirmed set of Single SKUs that share one pricing cost and default pricing settings, such as the colours of one size. Different sizes of the same product can sit in different pricing groups.
_Avoid_: SPU, price group, BigSeller pricing group

**Pricing snapshot**:
A manually supplied, dated record of confirmed listing variations, observed marketplace categories, pricing costs and fee assumptions for a store, taken from the working spreadsheets and exports on a stated date.
_Avoid_: Import, sync, live feed

**Selling price**:
The normal price of one piece without any promotion: either the owner's intended or approved price, or the price last observed on a listing variation. An unset price is distinct from choosing not to offer an item on a marketplace.
_Avoid_: Retail price, harga ecer, list price, channel price

**Anchor marketplace**:
The one marketplace whose selling prices the linked marketplaces follow in BigSeller's Information Linkage. It is Shopee.
_Avoid_: Base marketplace, main marketplace, reference platform

**Linked marketplace**:
A marketplace whose selling prices BigSeller derives from the anchor marketplace's through a price ratio during the linkage transition.
_Avoid_: Synced marketplace, follower

**Independent marketplace**:
A marketplace whose selling prices are set with no tie to the anchor marketplace, such as Manual and Blibli.
_Avoid_: Unlinked marketplace, standalone

**Price ratio**:
The number the anchor marketplace's selling price is multiplied by in BigSeller's Information Linkage to give a linked marketplace's price during the transition. niskora records the ratio a user has set in BigSeller.
_Avoid_: Markup, linkage rule

**Marketplace category**:
The marketplace's own category assigned to a listing, identified by its category ID and path. It decides which category fee rate applies to sales on that listing.
_Avoid_: Product category, kategori

**Minimum buy**:
The fewest pieces a buyer must order at once: either the observed minimum on a listing (where a Shopee export value of zero means no minimum was set, so one piece is enough) or the owner's intended minimum for pricing calculations. An unverified listing minimum stays unknown.
_Avoid_: Minimum order quantity, MOQ

**Wholesale tier**:
A lower price per piece that applies from a stated quantity upward. A selling price or listing can have several, on marketplaces that allow them.
_Avoid_: Grosir, bulk price, quantity discount

**Fee**:
An amount a marketplace charges on a sale: either a percentage of the price, which may have a per-unit cap and may vary by the listing's marketplace category, or a fixed amount per order.
_Avoid_: Commission, admin cost, charge

**Fee schedule**:
All the fees of one marketplace as they apply from a stated date for a given store status, programme and size class.
_Avoid_: Fee table, rate card, marketplace fee

**Allowance**:
A percentage of the price the owner sets aside per marketplace for a cost the marketplace does not charge on every sale, such as ads or affiliates.
_Avoid_: Fee, budget, misc

**Target margin**:
The share of selling revenue the owner aims to keep as profit after fees, allowances and cost, paired in the full pricing model with a lower minimum acceptable margin that triggers review.
_Avoid_: Markup, multiplier, desired profit

**Recommended price**:
A price calculated independently for a marketplace from its own pricing cost, fees, allowances, minimum buy and target margin. It is advice and never becomes an approved or published price by itself.
_Avoid_: Suggested price, calculated price

**Recommended ratio**:
The transitional BigSeller price ratio previewed alongside a linked marketplace's independent recommended price.
_Avoid_: Suggested multiplier

**Planned profit**:
Estimated profit after marketplace fees and allowances, measured against the pricing cost for one unit and for the order at a stated quantity.
_Avoid_: Net profit, margin, settled profit

**Real profit**:
The same estimated profit measured against BigSeller's Weighted Average Cost.
_Avoid_: Actual profit, true margin, settled profit

### Purchasing

**Supplier**:
A party the business buys Merchant SKUs from. niskora keeps the list. A party the business buys from in two ways is still one supplier.
_Avoid_: Vendor, seller, factory

**Buying channel**:
The way the business contacts a supplier and buys from it: Shopee (the supplier's Shopee store), WhatsApp, 1688 or Other. The same supplier can be bought from through more than one, at different prices. A supplier's usual buying channel is the one assumed when none is stated.
_Avoid_: Supplier source, supplier type, purchase channel

**Supply source**:
The record that one supplier can supply one Merchant SKU through one buying channel, with the goods price of that channel. A Merchant SKU can have several, even from the same supplier, and niskora keeps them.
_Avoid_: Supplier link, supplier catalogue, supplier item

**Supply source sheet**:
The spreadsheet niskora hands out and takes back to add or update many supply sources at once. A row names an SPU, meaning every Single SKU of it, or one Merchant SKU.
_Avoid_: Supplier import, supplier catalogue file, price list

**Purchase order**:
niskora's document asking one supplier, through one buying channel, for stated quantities of Single SKUs, which may belong to different companies. It is a Draft until it is Placed with the supplier, Completed when every line is closed, or Cancelled. BigSeller's own purchase document, created when goods arrive, is not a purchase order.
_Avoid_: PO request, purchase plan, order

**Purchase order line**:
One Single SKU with its ordered quantity and goods price on a purchase order. Lines are shown grouped by SPU. A line is open from the moment the purchase order is placed until it is closed.
_Avoid_: PO item, PO row

**Placed**:
Said of a purchase order the supplier has been asked to fulfil. Only the open lines of placed purchase orders count as on order.
_Avoid_: Sent, submitted, confirmed, approved

**Goods price**:
What the supplier charges for one piece, in the supplier's own currency and without freight.
_Avoid_: Unit cost, purchase price, stock-in price

**Received quantity**:
The units of a purchase order line that were counted on arrival. niskora reads it from the Purchase Stock-In movements matched to the purchase order and it is never typed into niskora.
_Avoid_: Delivered quantity, counted quantity

**Closed line**:
A purchase order line that expects no more goods. A line closes on its first Purchase Stock-In whatever the count, unless a user marks that the rest is still coming, or when a user closes it by hand.
_Avoid_: Fulfilled line, done line

**Shortfall**:
The units by which a closed line's received quantity falls below its ordered quantity. Each shortfall ends as Refunded, as a Loss or as To be resent, and is Unresolved until then.
_Avoid_: Short delivery, missing goods, shortage

**To be resent**:
Said of a shortfall the supplier has agreed to make good with a later delivery. Its units are owed by the supplier and do not count as on order until they are put on a purchase order as a resend line.
_Avoid_: Backorder, pending resend

**Resend line**:
A purchase order line that asks the supplier for units owed from a shortfall on an earlier purchase order. It has no goods price and counts as on order like any other line.
_Avoid_: Replacement line, free line, backorder line

**Overage**:
The units by which a line's received quantity exceeds its ordered quantity.
_Avoid_: Surplus, extra goods

**Unmatched stock-in**:
A Purchase Stock-In that belongs to no niskora purchase order, either because a user has not yet confirmed its match or because the goods were bought outside niskora.
_Avoid_: Unmatched receipt, orphan receipt

**Expected arrival**:
The date a placed purchase order's goods should be in the warehouse: the day it was placed plus the lead time, unless a user sets another date. A purchase order with open lines past this date is Overdue.
_Avoid_: ETA, due date, delivery date

**Forwarder**:
The freight company that carries goods bought in China to the warehouse. The business uses several.
_Avoid_: Shipper, cargo agent, expedition

**Marking code**:
The code a forwarder gives the business to mark its goods. There is one per forwarder, the same at all of that forwarder's warehouses.
_Avoid_: Shipping mark, customer code

**Forwarder warehouse**:
A forwarder's receiving address in China, such as Yiwu or Guangzhou, where a Chinese supplier delivers the goods of a purchase order.
_Avoid_: China warehouse, drop-off point

**Forwarder invoice**:
The Chinese-language document niskora produces from a purchase order for the forwarder, headed by the marking code and listing each item with its quantity and goods price in yuan. The forwarder uses it for customs.
_Avoid_: Packing list, commercial invoice

**Daftar Pesanan**:
The Bahasa Indonesia document niskora prints from a purchase order's current lines, showing quantities and never prices. It is given to a local supplier when the purchase order is placed and printed again for the unloading team when the goods arrive.
_Avoid_: Purchase order PDF, unloading sheet, receiving sheet

**Trading name**:
The one neutral name printed as the purchasing party on the Daftar Pesanan. No company or store name ever appears on a purchase order document.
_Avoid_: Buyer name, company name

**Carton**:
The supplier's shipping box for one SPU, with a fixed number of units and fixed outer dimensions. It may mix that SPU's Merchant SKUs.
_Avoid_: Box, case, koli

**Preferred supply source**:
The one supply source of a Merchant SKU that restock advice uses by default. Another can be chosen when a purchase order is made.
_Avoid_: Main supplier, default supplier, primary source

**On order**:
The units on niskora's purchase orders that have been placed with a supplier and not yet received. It is niskora's own figure and replaces BigSeller's on the way in restock advice.
_Avoid_: On the way, incoming, in transit

**Lead time**:
The days from placing a purchase order with a supplier to the goods being in the warehouse. A supplier has one, and a supply source can have its own. A Single SKU with no supply source is given the default lead time.
_Avoid_: Delivery time, shipping time

**Order cycle**:
The days the business normally lets pass between two purchase orders to the same supplier.
_Avoid_: Review period, order frequency

**Safety days**:
The extra days of demand kept in stock as a cushion against late deliveries and busier days.
_Avoid_: Safety stock, buffer

### Restock

**Restock advice**:
For one Single SKU, whether to reorder now and how many units, worked out from its demand, its stock and its supplier's lead time.
_Avoid_: Purchase suggestion, recommendation, alert

**Stockout day**:
A business day that a Single SKU began with no on-hand stock, so buyers could not order it.
_Avoid_: Out-of-stock day, empty day

**Countable day**:
A business day that is neither a stockout day for the Single SKU nor a campaign day. Only countable days are used to measure its sales rate.
_Avoid_: Valid day, in-stock day, selling day

**Sales rate**:
A Single SKU's demand per day over its most recent 90 countable days.
_Avoid_: Velocity, average daily outbound, run rate

**Campaign day**:
A business day a user has marked as a sales event, such as 11.11. It is left out when the normal pace of demand is measured.
_Avoid_: Promo day, spike, event

### Agent

**Agent**:
The part of niskora that answers a user's questions in plain language from niskora's own data. It reads and never changes anything.
_Avoid_: Assistant, chatbot, AI, copilot

**Conversation**:
One user's saved series of questions and the agent's answers, private to that user.
_Avoid_: Chat, thread, session

**Tool**:
One fixed, read-only query the agent can run to get figures for an answer. Every figure in an answer comes from a tool.
_Avoid_: Function, query, skill

### People

**User**:
Anyone who logs in to niskora. Every user can do everything.
_Avoid_: Account, operator, staff, admin
