# Prices and what the collection is worth

This page covers how stored Cardmarket prices become a card's value, how the app compares two days, and how the collection, the market page and the card page use those numbers. It also covers the life of a collection item.

A rebuild must not get these wrong:

- A value exists only when there is a trend. It is the higher of trend and low, but a low above 10 times the trend is ignored.
- One formula (the `product_price` view) and one finish fallback (`Valuation.copyValue`) feed every screen.
- The value-over-time chart prices today's copies back in time. It does not know when a copy was bought.
- Gain only counts copies with both a purchase price and a value today.
- Copies from refunded or never received orders stay stored but are not owned.

All money is whole euro cents (integers) in the database and in JSON.

## The raw prices

A price guide is stored as one row in `price_snapshot` (the date) and one row per listing in `price_point`. A row has six fields per finish: low, trend, avg, avg1, avg7 and avg30, and the same six with `_foil`.

- The guide date is the calendar date in the file's `createdAt`, in the time offset written there (`PriceGuideReader.header`).
- A second file for the same date is ignored, even if its content differs (`PriceGuideImporter.importFile`). The first one stays.
- Prices are read as euros and rounded to cents. A price of 0 is stored as NULL, because Cardmarket writes 0 when it has no price. Migration V2 repaired older rows.
- A listing is a Cardmarket product (`id_product`). All prices belong to a listing, not to a card or a Scryfall printing.

`price_point` stays as imported. Screens read the `product_price` view instead. Card linking reads only `price_evidence`: per listing, whether any guide ever had a trend in non-foil and in foil. Those two flags only ever turn on ([Card linking](04-card-linking.md)).

## The value of one finish

The current definition of the view is in migration V26. V6, V7 and V18 are earlier versions of the same view. V17 is an earlier home of the value rule.

```text
if the listing is foil only:   low, trend, avg, avg1, avg7, avg30 = NULL   (foil fields untouched)

value      = NULL                      if the listing is foil only
           = NULL                      if trend is NULL
           = trend                     if low > 10 * trend
           = max(trend, low or trend)  otherwise

value_foil = the same three last rules, using trend_foil and low_foil
```

The limit is strict: a low of exactly 10 times the trend still counts.

| Made-up case | Trend | Low | Value | Why |
|---|---|---|---|---|
| Normal card | 3.00 | 2.00 | 3.00 | Trend is higher. |
| Price spike | 3.00 | 5.00 | 5.00 | Low is higher and below the limit. |
| No low | 3.00 | none | 3.00 | A missing low counts as the trend. |
| No trend | none | 5.00 | none | A lone low is no value. |
| Exactly 10 times | 3.00 | 30.00 | 30.00 | Not above the limit. |
| Silly listing | 3.00 | 30.01 | 3.00 | Above the limit, so the low is ignored. |

Reasons, from the migrations:

- Trend lags behind a spike. Low alone includes foreign-language and badly played copies.
- A low without a trend can be a placeholder. A card before release was once listed at 100,000 euro.
- A low far above the trend is almost always one seller with the only copies. When a card was unbanned, a real spike went to about 2 to 5 times the trend.

### Foil-only listings

`product.foil_only` is 1 when `product.finishes` is known and does not contain `nonfoil` (`Finishes.setFlags`). `finishes` is set when the listing is known to be that exact printing (`LinkMethod.finishesKnown`), or when a linking rule found that the listing sells one finish. An uncertain link does not hide prices.

The view hides the non-foil numbers of these listings, because Cardmarket's guide gives non-foil numbers even for printings that exist only in foil.

Example: a foil-only listing has trend 21.00, trend_foil 8.00 and low_foil 9.00. The view gives trend none, value none and value_foil 9.00.

`foil_only` is a plain column because V6 worked it out inside the view, and SQLite then repeated that for every row. Searches took seconds to minutes (V7).

The view is an inner join with `product`. A price for a listing without a `product` row does not appear at all. Because the flag is read live, a new card link changes past values too, not only today's.

## Which finish a copy uses

A collection item has only `foil` yes or no. An etched copy is a foil copy here. `Valuation.copyValue` gives:

```text
foil copy:      value_foil, else value
non-foil copy:  value, else value_foil
neither:        no value (NULL, not 0)
```

| Value | Value foil | Non-foil copy | Foil copy |
|---|---|---|---|
| 1.00 | 5.00 | 1.00 | 5.00 |
| none | 5.00 | 5.00 | 5.00 |
| 1.00 | none | 1.00 | 1.00 |
| none | none | none | none |

The fallback goes both ways. It works within one listing only: it never looks at another listing of the same printing.

`Valuation.copyValueSql` is the same rule as SQL, and `frontend/src/lib/value.ts` mirrors it for the interface. The interface never works out a value from trend and low.

Condition, language, signed and altered do not change a value. There is no discount for a played copy.

## Which two days are compared

`PriceDates.compare` picks the dates for every change in the app.

| Window | Days back | Used for |
|---|---|---|
| `RECENT` | 30 | Collection change, card tiles, "Rising this month" |
| `MOVERS` | 7 | Market page |

1. `latest` is the newest date in `price_snapshot`. It is not today's date.
2. `previous` is the newest guide on or before `latest` minus the window.
3. If there is no guide that old, `previous` is the oldest guide there is.
4. With no guides, both are empty strings. With one guide, both are the same date.

Missing days therefore make the real distance longer, never shorter, except when the history itself is shorter than the window.

Example: guides exist for 20 Nov, 23 Nov, 15 Dec and 22 Dec. `RECENT` wants 22 Nov, so it compares with 20 Nov (32 days). `MOVERS` wants 15 Dec and finds it. If the oldest guide were 10 Dec, `RECENT` would compare with 10 Dec.

Changes use real guides only. Interpolated prices are never used for them. Missing days are common in the owner's data: 105 guides over 155 days in December 2026, mostly single missing days and at most 4 days between two guides.

## current_price: the ready-made copy

`current_price` has one row per listing with prices on the latest and the `RECENT` comparison date. It exists so lists and search read a plain row (`CurrentPrices`).

| Columns | Content |
|---|---|
| `trend`, `low`, `avg7` and `_foil` | On the latest guide |
| `trend_prev`, `trend_foil_prev` | On the comparison guide |
| `value`, `value_foil` | On the latest guide |
| `value_prev`, `value_foil_prev` | On the comparison guide |
| `price` | Value of a non-foil copy with fallback; used for `p:` searches and price sorting |

Everything is copied from `product_price`, so the foil-only rule is already applied. A listing with prices on neither date has no row. A listing missing from the latest guide has no value today, even if it was priced the day before.

### When it is refreshed

| Event | What happens |
|---|---|
| Card links were rebuilt (`ProductsRebuiltEvent`) | Always refreshed |
| Start of the app | Refreshed if the stamp differs |
| An import job finished | Refreshed if the stamp differs, after the linker had its turn (`@Order` 0, then 10) |

The stamp is stored in `app_state` under `current_price.stamp`:

```text
product_price.value(V26);days=30;<latest>;<previous>
```

Anyone who changes how the table is computed must change `CurrentPrices.FORMULA`, or existing databases keep the old numbers. A change to the prices of a date that is already covered does not change the stamp.

A refresh deletes all rows, inserts them from one pass over the two guides, and writes the stamp, all in one transaction. A failure leaves the old table.

## Collection totals

`CollectionService.entries` groups owned items by listing and `foil`. Each group is one row in the owned list. Copies in different conditions share a row. The rows are sorted by total value, highest first, with unpriced rows as 0.

`CollectionService.summary` adds the rows up:

| Field | Rule |
|---|---|
| `cards` | All owned copies, priced or not |
| `uniquePrintings` | Number of rows (listing plus finish, so not strictly Scryfall printings) |
| `valueCents` | Unit value times copies, for rows with a value |
| `paidCents` | Paid for copies with a known purchase price, only in rows that have a value today |
| `pricedValueCents` | Today's value of those same copies |
| `valuePrevCents` | Unit value on the comparison date times today's copies |

- Gain is `pricedValueCents - paidCents`. Opened or traded cards have no purchase price, so they add to the value but do not look like pure profit.
- A purchase price of 0 is a known price. A missing price is not.
- "Paid" on Home is therefore not everything ever spent. Shipping, fees, unpriced cards and cards without a purchase price are not in it.
- Change is `valueCents - valuePrevCents`. Both use today's copies, so buying cards does not show as a rise.
- A row with a value today but none on the comparison date counts today's value on both sides, so it shows no change.
- The reverse is not handled the same way. A row that had a value then and has none today counts as a full loss.

Example with four rows:

| Row | Copies | Paid each | Value then | Value now |
|---|---|---|---|---|
| A | 2 | 1.00 | 2.00 | 3.00 |
| B | 1 | unknown | 5.00 | 6.00 |
| C | 1 | 4.00 | none | none |
| D | 1 | 2.00 | none | 1.00 |

There are 5 cards. The value is 6 + 6 + 0 + 1 = 13.00. Paid is 2 + 2 = 4.00. The priced value is 6 + 1 = 7.00, so the gain is 3.00. The earlier value is 4 + 5 + 1 = 10.00, so the change is 3.00.

### What counts as owned

`owned_item` is a view (V4): every `collection_item`, except those whose order line belongs to an order with a status. The two statuses are `REFUNDED` and `NOT_RECEIVED`. Reading goes through `owned_item`; writing goes to `collection_item`.

Clearing the status brings the copies back exactly as they were, including edits. Nothing is deleted.

Two groups of stored copies that are not from a marked order still do not show in the entries or totals:

- Copies of a listing without a `product` row.
- Copies of a hidden listing (`CatalogRepository.summaries` leaves these out). Art Series cards are always hidden, also when owned. Tokens, oversized cards, things that are not cards and unmatched listings are hidden unless owned or bought. That is only worked out when the links are rebuilt, and adding a copy does not start a rebuild.

## Value over time

`CollectionRepository.valueHistory` answers one number per guide date:

1. Add up the owned copies per listing and finish, as they are now.
2. For every guide date with a price row for such a listing, multiply copies by `copyValue` from `product_price` on that date.
3. A listing without a value on that date counts as 0.
4. Add up per date, then fill the missing days with `GapFiller`.

Consequences:

- `acquired_on` is not used. The chart shows what today's collection would have been worth then. It is not a history of what was owned.
- Adding, removing or refunding a copy changes the whole line, not only the end.
- A card that enters the price guide makes the line jump up on that day, and a card with a hole in its prices makes it dip.
- A date on which none of the owned listings has a price row is not a known point, so it is filled like a missing day.
- Hidden listings are not filtered out here, so the last point can be higher than the total on Home.
- Home shows the chart only when there are at least two days.

The query is written with `CROSS JOIN` from the owned cards to the prices. In SQLite this fixes the join order, so it looks prices up per listing by primary key. Left to itself, SQLite walked every price row of every day through the date index: 13 million rows and about 35 seconds on real data, according to the comment in the code.

## Filling gaps

`GapFiller.fill` is a pure function over known points, sorted oldest first. Each field is handled alone.

1. With fewer than two points, return them unchanged.
2. For each neighbouring pair `a` and `b`, let `gap` be the days between them.
3. For each day `d` from 1 to `gap - 1`, the value is `round(a + (b - a) * d / gap)` in whole cents, halves rounded up.
4. If the field is missing in `a` or in `b`, the filled days have no value for it. It does not look further for the next known value.
5. Filled points get `estimated = true`. Real points are never changed.
6. Nothing is added before the first or after the last known point.

Example: 1.00 on the 1st and 2.00 on the 4th give 1.33 on the 2nd and 1.67 on the 3rd.

A guide that exists but has no trend for the card is a known point without a value. It breaks the line, also for the estimated days next to it.

In `PriceChart` real parts are solid and estimated parts are dashed. The dashed line includes the real point on each side so the two connect. Dots are drawn only with 40 real points or fewer. The axis is widened to include the "You paid" line.

## Market movers

`MarketMovers.movers` compares `product_price` on the two `MOVERS` dates.

A listing takes part when:

- it has a value in the chosen finish on both dates (no fallback to the other finish),
- that value is at least the minimum on both dates,
- it is a Magic product and not hidden,
- it fits the chosen era.

Risers are sorted by `new value / old value` from high to low, fallers from low to high. Ties go to the lower listing id. The change shown is `100 * (new - old) / old`.

The two lists are the two ends of one ranking. Nothing checks that a riser rose. With few matches the same card can be in both lists, and a card that fell can stand under "Rising" (`MarketTest` shows this).

| Setting | API default | Page default | Options on the page |
|---|---|---|---|
| Minimum value | 1.00 | 1.00 | 1, 5, 20, 50 euro |
| Era | `ALL` | `MODERN` | Modern era, Pre-modern, All |
| Finish | Non-foil | Non-foil | Non-foil, Foil |
| Number per list | 24 | 24 | None |

Modern means released on or after 28 July 2003 (8th Edition), pre-modern before it (`Era`). The date is that of the printing. A printing without a date shows only under All. These settings are not remembered and are not in the page address.

With fewer than two guides on different days both lists are empty. The page then says two guides are needed. It says the same when the filters simply match nothing.

## Prices on the card page

| Place | Number |
|---|---|
| Price box: Trend, Low, 7-day average | Cardmarket's own numbers of the latest guide, for the chosen finish (non-foil numbers of a foil-only listing stay hidden) |
| Price box: 30-day average | From the last point of the loaded history, because `current_price` does not hold it |
| Short "Price" lines beside the card text | The value (`copyValue`), with the finish fallback |
| Printings row | The non-foil copy's value, with the fallback |
| Change per copy under "Your copies" | The copy's value now minus the price paid |

So "Normal" beside the text and "Trend" in the box can differ. That is on purpose: the box shows the source.

- When Cardmarket sells the printing as separate listings per finish, the box and chart use the listing that sells the chosen finish (`listingFor` in `lib/listings.ts`): this listing if it sells it, else a plain one, else a special foil or etched one. The change per copy uses the page's own listing.
- The finish starts on foil when the printing has no non-foil, when all your copies of this listing are foil, or when only foil has a trend.
- The chart starts with Trend over all history. Ranges are 30 days, 90 days, 1 year and all, counted back from the latest guide, not from today.
- The percentage above the chart goes from the first to the last point with a price in the drawn range and field.
- "You paid" is the average paid per copy, weighted by quantity, for your copies of this listing in the chosen finish that have a price. It is not drawn without one.

`GET /api/cards/{id}/history` takes `days` (0 or less means all) and `fill` (default true). It fills between points inside the range only. The first point in the range is the first guide in it.

## Life of a collection item

### Fields

| Field | Rule |
|---|---|
| `id_product` | The Cardmarket listing |
| `quantity` | At least 1 (checked by the API and the database) |
| `foil` | Yes or no; etched and special foils are "yes" |
| `condition` | Never empty; default `EX` |
| `language` | Copied from an order; empty for copies added by hand or by scanning |
| `unit_price_cents` | Paid per copy; empty means unknown |
| `acquired_on` | `yyyy-MM-dd`, never empty; default today on the backend's clock |
| `source_order_line` | The order line it came from; unique, so a line is added at most once |
| `note` | Free text; scans get "Scanned" |
| `added_at` | The moment it was stored |

The interface offers the conditions MT, NM, EX, GD, LP, PL and PO, best first. The order parser knows the same seven. The API does not check the condition, the date, the language or whether the listing exists. It stores what it gets. The interface neither shows nor asks for the language of a copy; only the order page shows it, per order line.

### Adding by hand

The add row on the card page (a sheet on phones) starts with 1 copy, EX, today, and normal unless the printing has no non-foil. A date in the future cannot be picked. The price is optional, and an unreadable one is saved as unknown. A new item is always made. It is never merged with an existing one. After adding, the number goes back to 1 and the price is cleared; finish, condition and date stay for the next copy.

### Adding from orders

An order line waits for a decision when it is a single, its listing is a visible Magic product, its order has no status, and its `collection_status` is empty. The import page asks about them all at once: after an import, the lines of the order files in that import that brought new orders; otherwise every waiting line. The page names the first 12, newest order first.

- Accept copies listing, quantity, finish, condition (else EX), language, unit price and the order date. The line becomes `ADDED`. Repeating it adds nothing, because of the unique order line.
- The default condition is set in the SQL itself. `INSERT OR IGNORE` would silently drop a line without one.
- Decline marks the lines `DECLINED`.
- One line gives one item with the line's whole quantity.
- There is no way back in the interface. A declined line, or one whose copy was removed, is not offered again. The card page lists it under "Bought, but not in your collection" with the reason: Refunded, Never received, Not added, Removed or Not decided.

### Adding from scans

Each scan becomes its own item of 1 copy, with EX, today, no price and the note "Scanned" (`ScanImport.accept`).

### Changing and removing

- The API can change only quantity, condition and note (`CollectionRepository.update`). A blank condition keeps the old one. A missing note clears the note, because the update always writes it.
- The desktop card page changes only the quantity, saved when you leave the field. A number below 1 is ignored. The phone layout can only remove. Condition, finish, date and price cannot be edited; the copy must be removed and added again, which loses its link to the order.
- Remove deletes the row at once, without asking. The order line stays `ADDED`.
- There is no split. An item of 3 copies has one condition, one price and one date.
- Changing the quantity of a copy from an order does not change the order.

### Backup

`collection.jsonl` holds every `collection_item`, also those of refunded orders. An item from an order names it by order id and line number, not by database id. A restore replaces the whole collection. In an old backup a missing condition becomes EX, and a missing date becomes the day the item was added, else today (`UserDataSnapshot`).

## Working with rows in the interface

The owned list is filtered in the browser (`lib/collectionFilter.ts`).

- "Bought between" is inclusive on both ends. It narrows a row to the copies in the range and works out quantity, value and paid again.
- "Gained" and "Lost" leave out rows without a purchase price or a value, and rows with exactly no gain.
- `totals` uses the same rule as the backend's summary: paid and gain need both a price and a value.
- "One per card" (`groupByCard` in `lib/cardsView.ts`) adds up quantity, value, paid and gain. The unit value is the average over copies that have one. The month change is left out when any valued part has no earlier value.

Home shows up to 6 cards in each of two rows:

- "Recently added" goes by the newest `acquired_on` in a row, then the higher item id. An old order imported today is not recent.
- "Rising this month" needs a unit value of at least 1.00 and a rise above zero. It is sorted by percentage.

## Showing numbers

`lib/format.ts` uses Danish number format: 1247 cents is `12,47 €`. An unknown amount is an en dash, never zero. The short form drops the cents from 100 euro. Percentages have one decimal with a point (none on the Market page), and a change that rounds to zero has no sign. A change below 0.05 (percent or cents) is neutral. Gains and losses always have a sign and an arrow as well as a colour.

## Endpoints

| Request | Answer |
|---|---|
| `GET /api/collection` | Rows per listing and finish, with their copies |
| `GET /api/collection/summary` | The totals |
| `GET /api/collection/value-history` | Value per day |
| `GET /api/collection/pending?sourceFileIds=` | Waiting order lines: counts and the first 60 |
| `POST /api/collection/pending/accept` and `/decline` | Decide on them; no files means all |
| `POST /api/collection/items` | Add; answers 201 with the id |
| `PUT`, `DELETE /api/collection/items/{id}` | Change (200) or remove (204); 404 when unknown |
| `GET /api/cards/{id}/history` | Cardmarket's prices per day, from `product_price` |
| `GET /api/market/movers` | `minCents`, `era`, `foil`, `limit` |

## Where it is in the code

- `V26__ignore_outlier_low.sql`: the current `product_price` view.
- `V4__order_status.sql`: the `owned_item` view.
- `V33__condition_and_date_required.sql`: condition and date became required.
- `prices/Valuation`: which finish a copy uses.
- `prices/PriceDates`: the windows and dates.
- `prices/CurrentPrices`: `current_price` and its stamp.
- `prices/GapFiller`, `prices/PriceHistoryService`: filling and the card's history.
- `prices/MarketMovers`, `prices/Era`: the market page.
- `prices/PriceRepository`: stored prices and dates.
- `collection/CollectionRepository`: items, order decisions, value history SQL.
- `collection/CollectionService`: rows and totals.
- `web/CollectionController`, `web/CardController`: endpoints.
- `frontend/src/lib/value.ts`, `format.ts`, `collectionFilter.ts`, `cardsView.ts`: the interface's side.
- `frontend/src/pages/HomePage.tsx`, `MarketPage.tsx`: the pages.
- `frontend/src/components/card/PricesPanel.tsx`, `CopiesPanel.tsx`, `components/PriceChart.tsx`: the card page's panels.

## Tests that pin this behaviour

- `ValuationTest`: both tests, the fallback in Java and in SQL.
- `GapFillerTest`: all four tests.
- `MarketTest.datesPricesAndMovers`: dates, eras, minimum, hidden cards, ranking, refresh by stamp.
- `EndToEndTest`: `cardValueIsTheHigherOfTrendAndLow`, `foilOnlyPrintingsShowNoNonFoilPrice`, `finishSplitListingsGetOneFinishEach`, `historyFillsGapsAndMarksEstimates`, `collectionIsValuedWithFoilPrices`, `gainOnlyCountsCopiesWithAPurchasePrice`, `addsOrderCardsToCollectionOnlyOnce`, `manualItemsCanBeAddedEditedAndRemoved`, `refundedOrdersLeaveTheCollectionUntilUnmarked`, `moversCompareLatestWithAWeekBefore`, `moversUseTheCardValue`, `backupSnapshotRestoresExactly`.
- `ApiAnswersTest.collectionItems`: defaults and refused input.
- `value.test.ts`, `format.test.ts`, `collectionFilter.test.ts`, `cardsView.test.ts`.
- `cards.test.tsx` and `other.test.tsx`: the card, Home and Market pages.

`cardValueIsTheHigherOfTrendAndLow` also checks that the total and the last chart point drop when a card loses its trend. No test covers the monthly change in that case, or a value history with copies bought on different dates.
