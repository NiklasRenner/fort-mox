# Import pipelines

This page covers how data gets into Fort Mox: files the owner drops in (Cardmarket orders, price guides, product lists), what the app downloads itself (price guide, product list, Scryfall cards, Scryfall tags) and the image cache. It also covers the decision to put bought cards in the collection. How listings are matched to printings is in [card linking](04-card-linking.md), how value is calculated in [prices](05-prices-and-collection-value.md), all columns in the [data model](02-data-model.md) and what is backed up in [backup](09-backup-and-restore.md).

A rebuild must not get these wrong:

- Files are recognised by content, never by name, and importing the same thing again must be harmless.
- One file is one transaction. A single bad row rejects the whole file.
- The first price guide of a date wins. The date is the calendar date written in the guide, in the guide's own time offset.
- A price of 0 means "no price" and is stored as `NULL`.
- Importing an order never adds cards to the collection by itself. That is a separate choice.
- Seller names and addresses are read past and never put in the database.

## Overview

| Pipeline | Input | Output tables | Dedupe key | How it starts |
|---|---|---|---|---|
| Orders | Cardmarket order CSV | `source_file`, `purchase_order`, `order_line` | `OrderID` | Upload, folder scan, inbox |
| Price guide | Cardmarket JSON | `source_file`, `price_snapshot`, `price_point`, `price_evidence` | Guide date | Same, plus automatic download |
| Product list | Cardmarket JSON | `source_file`, `cm_product` | `idProduct` (upsert) | Same, plus automatic download |
| Scryfall cards | JSON Lines bulk file | `scryfall_card`, `app_state` | None, the table is replaced | Automatic download, "Refresh card data" |
| Scryfall tags | JSON Lines bulk file | `card_tag`, `app_state` | None, the table is replaced | Automatic download only |
| Images | One URL | File in `data/images` | SHA-256 of the full URL | First time an image is shown |

Only the first three go through file recognition. A Scryfall bulk file dropped on the Import page is reported as skipped.

```mermaid
flowchart TD
  A[Upload / folder scan / inbox / download] --> B[Recognise by content]
  B -->|unknown| S[SKIPPED, nothing stored]
  B --> C[SHA-256 of the file as it is]
  C -->|seen before| D[DUPLICATE, nothing stored]
  C --> E[Transaction: source_file row, importer, summary]
  E -->|error| F[FAILED, everything rolled back]
  E --> G[IMPORTED / PARTLY_DUPLICATE / DUPLICATE]
  G --> H[After the batch: re-link if needed, then current prices if needed]
```

## Recognising a file

`FileSniffer.detect` reads the first 4,096 bytes, after decompression. It decodes them as UTF-8, removes byte order marks and skips leading white space. Then the first rule that fits wins:

| Order | Rule | Kind |
|---|---|---|
| 1 | Starts with exactly `OrderID;` | `ORDER_CSV` |
| 2 | Starts with `{` and contains `"priceGuides"` | `PRICE_GUIDE` |
| 3 | Starts with `{` and contains `"products"` | `PRODUCT_CATALOG` |
| 4 | Anything else | `UNKNOWN` |

Consequences:

- The match is case sensitive. A CSV with a quoted first header (`"OrderID";`), a comma separator or another first column is unknown.
- The JSON key must appear within the first 4,096 bytes.
- The rules do not check which game or product category a file is for. A price guide for another game, or a product list for non-singles, has nothing in it that would stop it if it uses the same keys.
- A byte order mark passes recognition, but the CSV reader does not remove it. The first header is then not called `OrderID` any more, and the import fails.
- An empty file is `SKIPPED`. A damaged gzip file is `FAILED`, already at this step.

**Gzip** is also recognised by content (`Inputs.open`): the two bytes `1f 8b`. The file name and the `.gz` ending do not matter. Only plain gzip is supported, not zip or tar.

## Duplicates: every level

| Situation | Where it is caught | Status | What the user is told |
|---|---|---|---|
| Same bytes as an earlier file | `IngestService`, `source_file.sha256` | `DUPLICATE` | "Identical file already imported on 2026-07-05 (as guide.json)". The day is in UTC. |
| Same guide as `.json` and as `.json.gz` | Different hash, so caught by guide date | `DUPLICATE` | "Prices for 2026-07-05 were already imported from another file" |
| Another guide with the same date, even with other prices | `PriceRepository.snapshotExists` | `DUPLICATE` | Same message as above |
| Order file where every order is known | `OrderRepository.exists` | `DUPLICATE` | "0 new orders (0 articles), 12 already imported" |
| Order file that partly overlaps | Same, per order | `PARTLY_DUPLICATE` | "3 new orders (7 articles), 12 already imported" |
| Same `OrderID` twice in one file | Same, because the first is already inserted in the transaction | Counts as already imported | Same |
| Product list with some new products | Count before and after | `PARTLY_DUPLICATE` | "100000 products (25 new)" |
| Product list with no new products | Same | `DUPLICATE` | "100000 products (0 new)" |

Details that matter:

- The hash is taken over the file as it lies on disk, so over the compressed bytes for a gzip file (`Hashing.sha256`). It is stored as lower case hex.
- The status follows from two numbers in `ImportResult.of`: nothing added is `DUPLICATE`, something added with some duplicates is `PARTLY_DUPLICATE`, otherwise `IMPORTED`. An order file with only a header row, or a price guide with no products, is therefore also a `DUPLICATE`.
- A file that is a duplicate by content but not by bytes **does** get a `source_file` row. An identical file does not.
- A known order is skipped completely. It is never updated, not even when Cardmarket's export now shows other amounts or articles.
- A product list marked `DUPLICATE` has still updated names, expansions and dates of known products. A changed name alone does not cause a re-link, because `LinkFingerprint` does not look at names in `cm_product`.

The Import page shows the statuses as "Imported", "Partly new", "Already had it", "Skipped" and "Failed".

`SKIPPED` files are shown in the job result with "Not a Cardmarket order export, price guide or product list". They are not stored, and neither are failures: `source_file` only lists files whose transaction was committed.

## Jobs

`IngestJobs` has one worker thread. All file imports, the Scryfall card import, pinning a printing by hand and restoring a backup run on it, one at a time, because SQLite has one writer. The tag import does not: it uses its own transaction and waits for the write lock (up to 10 minutes, `DatabaseConfig`).

A job holds an id, start time, total, results so far, the current file name and `done`. Jobs live in memory only. They are never cleaned up while the app runs, and they are gone after a restart.

For each batch the worker does this:

1. For each file in order: import it, then delete or move it if the source asks for that, then add its result to the job. A failed import does not stop the next file. An error while deleting or moving is ignored on purpose, because the import itself succeeded.
2. Publish `IngestFinishedEvent` once, even if every file was skipped. The listeners run on the same thread: `CardLinker` first, then `CurrentPrices`. Each does nothing if its inputs did not change. A re-link also rebuilds the search index and the current prices.
3. Set `done` when there are as many results as files.

So `done` means that linking is finished too. The question about the collection depends on this, since it needs to know which products are Magic cards. If linking fails, `done` is still set, the current prices are not refreshed, and the error is not logged or shown, because nothing reads the result of the worker task.

Automatic downloads use the same thread through `runNow` and `exclusive`. They do not appear as jobs.

## Transactions and errors

`IngestService.ingest` runs one transaction per file: insert `source_file`, run the importer, write the summary. Any `RuntimeException` rolls all of it back, logs a warning and gives `FAILED` with the exception's own text. That text is technical, for example a number format error. Because the hash was rolled back too, the same file can be tried again.

Recognition and hashing happen before the transaction.

## Ways in

### Upload

`POST /api/ingest/upload` takes multipart files under the name `files`. Each is copied to `data/tmp/upload-*.bin`, and the copy is deleted after its import, whatever the result. The original name is kept for display.

The browser sends batches of at most 20 files or about 150 MB (`api.uploadAll`). The first answer holds a job id, and later batches pass it as `jobId`, so the user sees one job. An unknown `jobId` gives 404, and the copies already made stay in `data/tmp`. If one batch fails, the rest are not sent, but the batches before it are still imported. Because each batch ends with its own event, `done` can be true for a moment between two batches; the page also checks that it is not still uploading. Server limits are 500 MB per file, 2 GB per request and 500 parts (`application.yml`).

Dropped folders are walked recursively in the browser (`lib/files.ts`), all files are included, and the folder path becomes part of the name. Dropped files are then sorted by name, so guides named by date go in oldest first. Files picked with the file dialog keep the order the browser gives them.

### Folder scan

`POST /api/ingest/scan` with `{"path": "..."}` imports every file under a folder the backend can read, recursively and sorted by path. Without a path it uses the inbox folder. A path that is not a folder gives 400 with "Not a folder: ...". Any path the backend can read is accepted, and there is no login.

Files stay where they are. Unlike the inbox watcher, this scan does not skip `.part` files or the `processed` folder.

### Inbox

`InboxWatcher` looks in `data/inbox` (`VAULT_INBOX_DIR`) at startup and every 10 minutes. It walks subfolders, but skips `inbox/processed` and names ending in `.part`. Files are sorted by path.

- After handling, a file is moved to `inbox/processed`. This includes skipped and duplicate files.
- A `FAILED` file stays, so it is tried again every 10 minutes and at every start.
- Subfolders are flattened in `processed`, and a file with the same name is overwritten.
- A file that is still being copied in is picked up too, unless its name ends in `.part`. Nothing checks that it is complete.
- If nothing is found, no job is made. Inbox jobs are not announced in the interface. Files that were stored appear under "Imported files" as `inbox/<path>`; skipped, failed and identical ones are visible nowhere, except that failures are logged.

## Order CSV

### Format

`OrderCsvParser` reads with Apache Commons CSV.

| Aspect | Rule |
|---|---|
| Encoding | UTF-8. Invalid bytes become replacement characters, without an error. |
| Separator | `;` |
| Quotes | `"`, standard CSV quoting |
| Header | Required. Columns are found by exact name, so order does not matter, except that recognition needs `OrderID` first. |
| White space | Trimmed around values. Empty lines are ignored. |
| Dates | `yyyy-MM-dd HH:mm:ss`, no time zone and not converted. Stored as `LocalDateTime.toString()` gives it: `2026-06-05T22:17:18`, or `2026-06-06T10:00` when the seconds are zero. |
| Amounts | `12,47`, `0,05 EUR`, `1.234,50` |

`Money.parseCents` removes `EUR`. If there is a comma, dots are thousands separators and are removed, and the comma is the decimal point. Without a comma, a dot is the decimal point. Empty is 0. Rounding is half up to whole cents. Another currency code in an amount makes the file fail. The `Currency` column is stored, but nothing converts amounts.

### The two exports

Cardmarket has a "Purchased Orders" and a "Purchased Shipments" export. The app names both, but has one parser and does not record or detect which one it got. The code does not say how they differ. What it requires from either is:

| Column | Required | Stored as |
|---|---|---|
| `OrderID` | Yes | `purchase_order.order_id` (text) |
| `Username` | Yes | `seller_username` |
| `Country` | Yes | `seller_country` |
| `Date of Purchase` | Yes | `purchased_at` |
| `Article Count` | Yes | `article_count` |
| `Merchandise Value` | Yes | `merchandise_cents` |
| `Shipment Costs` | Yes | `shipping_cents` |
| `Trustee service fee` | Yes | `fee_cents` |
| `Total Value` | Yes | `total_cents` |
| `Currency` | Yes | `currency` |
| `Description` | Yes | Split into `order_line` rows |
| `Product ID` | Yes | `order_line.id_product` |
| `Localized Product Name` | No | `order_line.name`, when present |
| `Name`, `Street`, `City` | Not read | Never stored. `OrderCsvParserTest.neverKeepsSellerAddress` checks that `ParsedOrder` has no such fields. |
| `Is Professional`, `VAT Number` | Not read | Never stored |

"Never stored" is about the database and the backup. A CSV imported through the inbox stays, complete, in `inbox/processed`.

The app does not check that the amounts add up, or that `Article Count` equals the sum of the lines.

### Lines and product ids

One CSV row is one order. `Description` holds all articles, separated by ` | ` (with spaces). `Product ID` is split on `|` and each part is trimmed. The first article belongs to the first id, and so on.

- A different number of articles and ids is an error, and the whole file fails.
- `Localized Product Name` is split on ` | `. If the number of names differs from the number of articles, all names of that order are ignored. An empty name is ignored too.
- `line_no` starts at 1. `(order_id, line_no)` is unique.

### Article grammar

`ArticleDescriptionParser` reads one article:

```
<qty>x <name> (<expansion>) - [<number> -] <rarity> - <condition> - <language> [- <modifier>]* - <unit price>
```

```
1x Example Bird (Example Set) - 78 - Rare - NM - English - 0,49 EUR
1x Example Whale (Old Example) - Rare - NM - English - 0,95 EUR          no collector number
4x Swamp (V.1) (Example: Extras) - 321 - Land - EX - German - Foil - 0,45 EUR
2x 100 Example Sleeves (Version 2) - English - 2,89 EUR                  not a card
```

Steps:

1. Split on ` - ` (with spaces) and trim each part. Fewer than two parts is an error.
2. The last part is the price of **one** copy.
3. Look for a condition among all parts except the first and last: `MT`, `NM`, `EX`, `GD`, `LP`, `PL`, `PO`. If several match, the last one counts. The condition is the anchor, because everything before and after it can vary.
4. With a condition the kind is `SINGLE`. The part before it is the rarity. If there are at least two parts before the rarity, the part before the rarity is the collector number. The rest is the head. The part after the condition is the language.
5. Parts between language and price are modifiers: `Foil`, `Signed`, `Altered`, matched exactly. Others, for example `First Edition`, are ignored and survive only in `raw_description`.
6. Without a condition the kind is `OTHER` (sealed products, accessories). The part before the price is the language, if there are at least three parts. Everything before that is the head. Rarity, number and condition are `NULL`, and foil, signed and altered are false.
7. The head must start with `<digits>x `. The **last** pair of parentheses at its end is the expansion, so `Swamp (V.1) (Example: Extras)` is the name `Swamp (V.1)` in `Example: Extras`. Without parentheses at the end there is no expansion.
8. A localized name, if present, replaces the parsed name.

Edge cases:

| Input | Result |
|---|---|
| Name containing ` - `, with a collector number | Correct: the head parts are joined again. |
| Name containing ` - `, without a collector number | The second half of the name, with the expansion, is taken as collector number, and the expansion is lost. |
| A condition but no rarity (`1x Card (Set) - NM - English - 1,00 EUR`) | The head is empty, the article is an error and the file fails. |
| A condition but no language, with a modifier (`... - NM - Foil - 1,00 EUR`) | `Foil` is taken as the language, and the copy is stored as not foil. |
| `OTHER` with parentheses, such as `Sleeves (Version 2)` | `Version 2` is stored as expansion. |
| Expansion with parentheses inside parentheses | No expansion found; the text stays in the name. |
| Cards of other games | They have a condition, so they are `SINGLE`. Linking later marks them as not Magic. |

`raw_description` always keeps the full trimmed text of the article. The rarity is kept as written, for example `Mythic`.

An unrecognised article never falls back to `OTHER`. Only the absence of a condition gives `OTHER`; other problems stop the file.

## From order to collection

An order is not proof that you still own the card, so the app asks.

`order_line.collection_status` is `NULL` (not decided), `ADDED` or `DECLINED`. A line is waiting when all of these hold (`CollectionRepository.PENDING_WHERE`):

- its kind is `SINGLE`,
- its status is `NULL`,
- its order is not marked refunded or not received,
- its product is a Magic card (`product.is_mtg = 1`) and is not hidden.

After an import, the page asks about files from that job that brought new orders (`source_file` id). On a page with no job it asks about everything undecided. After a job with no new orders it asks nothing, even if older lines wait. The panel shows the number of cards and the first 12 lines. With 13 to 60 lines it also shows the total price; above 60 it cannot, because the server's preview stops there.

The answer is for all lines at once. There is no choice per card. In the API, no file ids or an empty list means **all** waiting lines, so a client must not send an empty list when it means none.

| Action | Effect |
|---|---|
| Add to collection | One `collection_item` per order line, with the line's quantity. The line becomes `ADDED`. |
| Don't add these | The lines become `DECLINED`. Nothing in the interface undoes this. The cards can still be added by hand. |

The new item gets:

| Field | Value |
|---|---|
| Product, quantity, foil, language | From the line |
| Condition | From the line, or `EX` if missing |
| Date acquired | The date part of the purchase date |
| Price paid | Unit price of the line, without a share of shipping or fees |
| Source | `source_order_line`, which is unique, so a line can be added only once |

Signed and altered stay on the order line and are not copied. For copies added by hand or by scanning, the defaults are condition `EX` and today's date (`CollectionRepository.NewItem`). The price stays empty if it was not given.

The condition default must be in the `INSERT` itself: `INSERT OR IGNORE` would silently drop a line without a condition.

If an added card is later deleted, its line stays `ADDED`. The order page then says "removed later", and it is not offered again.

### Refunded and never received orders

An order can be marked `REFUNDED` or `NOT_RECEIVED`, with an optional note (blank becomes empty) and the time of marking. Nothing is deleted. The view `owned_item` leaves out items that came from a marked order, and all collection figures read that view. Undoing the mark clears status, note and time, and the cards are back as they were.

- Waiting lines of a marked order are not offered.
- The Orders page leaves `REFUNDED` orders out of the total spent, because they cost nothing in the end. `NOT_RECEIVED` orders still count.
- The mark is for the whole order. A partly refunded order cannot be recorded.

### Pages

**Orders** lists all orders, newest first, with date, seller, articles, card value, shipping plus fee, total and source file. Marked orders are struck through. **Order** shows the lines in two groups, cards and other items, and per card: "in collection", "set aside" (marked order), "not added", "removed later" or "not decided". It has the buttons to mark and undo, but not a button to add cards.

## Price guide

### Format

A JSON object with `createdAt` and then an array `priceGuides`, one entry per product. `PriceGuideReader` streams it, because it has about 130,000 products and 25 MB.

```json
{"version":1,"createdAt":"2026-07-01T02:44:17+0200","priceGuides":[
 {"idProduct":5001,"idCategory":1,"avg":0.50,"low":0.10,"trend":1.00,"avg1":0.5,"avg7":0.5,"avg30":0.5,
  "avg-foil":null,"low-foil":2.00,"trend-foil":4.00,"avg1-foil":null,"avg7-foil":null,"avg30-foil":null}]}
```

| JSON field | Column in `price_point` |
|---|---|
| `idProduct` | `id_product` |
| `low`, `trend`, `avg`, `avg1`, `avg7`, `avg30` | Same names |
| `low-foil`, `trend-foil`, `avg-foil`, `avg1-foil`, `avg7-foil`, `avg30-foil` | `low_foil`, `trend_foil`, `avg_foil`, `avg1_foil`, `avg7_foil`, `avg30_foil` |
| `idCategory`, `version` and others | Ignored |

Prices are decimal euros. They become cents with `round(value * 100)`. Anything that is not a JSON number is `NULL`. A result of 0 is also `NULL`, because Cardmarket writes 0 when it has no price. Migration V2 repaired older rows that had 0.

### Date

`createdAt` is parsed as `yyyy-MM-dd'T'HH:mm:ssXX`, so with an offset such as `+0200` or `Z`. An offset with a colon is not accepted. The guide date is the calendar date **as written**, without converting to UTC or to the PC's zone. For example, `2026-07-01T00:30:00+0200` belongs to 1 July, although it is still 30 June in UTC. The file name and download time are not used.

`createdAt` must come before `priceGuides`. A missing one makes the import fail.

### Steps

1. Read the header. If `price_snapshot` has the date, stop at once.
2. Insert `price_point` rows in batches of 5,000 (`INSERT OR IGNORE`, so a product listed twice keeps its first row).
3. With each batch, update `price_evidence`: whether a product ever had a non-foil trend and ever had a foil trend. The flags only turn on. Linking uses this small table, so that normal price changes do not cause a re-link.
4. Insert the `price_snapshot` row with date, original `createdAt`, source file and product count.

A second guide with the same date is never compared or merged. The first one stays, even if the second is newer or more complete. There is no way in the interface to replace or delete a day.

Prices are stored as imported. Rules for foil-only cards and value are applied later, in the view `product_price`.

A guide with an empty `priceGuides` array still creates a snapshot with 0 products, and so occupies its date. If it is the newest date, there are no current prices until the next guide.

### Gaps in price history

The app always downloads from one fixed address and can only store the guide it finds there. There is no code to fetch older days. A date is missing when:

- the backend was not running at any moment when that day's guide was available,
- downloads or imports kept failing until the next guide appeared,
- automatic download was off and no file was dropped in,
- Cardmarket published no guide with that date.

Missing days are common: a check in December 2026 found 105 guide days in 155 calendar days, with mostly single days missing and stored days up to 4 days apart.

A guide for a missed day can be imported later, in any order. The guides the app downloaded itself are kept (see below), so they can be imported again with a folder scan. Guides dropped in by hand are not kept.

A single product can also have a gap: it is not in that day's guide, or a field was 0 or `null`.

Gaps are not repaired in the database. `GapFiller` draws a straight line per field between the nearest known days when history is read, and marks those days as estimated. It fills nothing before the first or after the last known day. If a value is missing on either side of the gap, the filled days have none either. A day that has a guide row but an empty field is not filled.

## Product list

A JSON object with an array `products`. `ProductCatalogImporter` streams it.

| JSON field | Column in `cm_product` |
|---|---|
| `idProduct` | `id_product` |
| `name` | `name` |
| `idExpansion` | `id_expansion` |
| `idMetacard` | `id_metacard` |
| `dateAdded` | `date_added` (text as given) |
| `idCategory`, `categoryName`, `createdAt` | Ignored |

Rows are upserted in batches of 5,000, and existing rows get the new values. A product that disappears from the list is kept. Every entry is imported; the category is not checked. An entry without a name makes the file fail.

The list has expansion numbers but no expansion names. Names come from the orders, which is why the Card data page shows some expansions as "Unnamed ... (named once you buy from it)".

## Automatic downloads

`BackgroundSync` runs at startup and at 15 minutes past every fourth hour (00:15, 04:15 and so on, PC time), when `vault.auto-download` is true. Settings are in `application.yml`.

| Step | Runs when | Does |
|---|---|---|
| Price guide | The latest stored guide date is before today on the PC | Download, gzip, import |
| Catalog | Scryfall data is stale | Product list, then Scryfall cards |
| Tags | Tags are stale | Download and import tags |

Each step is tried separately, so one failure does not stop the others. A failure is logged, stored as the status message (a later step may overwrite it) and tried again at the next run or start.

**Price guide.** Saved as `data/downloads/price-guides/cardmarket_guide_<yyyy-MM-dd_HH-mm-ss>.json.gz` and kept as the original source. If the import says `DUPLICATE`, the file is deleted. After midnight the check is true until the new guide is out, so an unchanged guide is normally downloaded once or more and thrown away. This must not cause a re-link.

**Product list.** Saved as `data/downloads/products_singles_1.json`, overwritten each time. It has no staleness check of its own: it follows Scryfall's. If it fails, a warning is logged and Scryfall continues. It is then not tried again until Scryfall is stale, and the final message still says that the product list was refreshed.

`Http` waits 20 seconds for a connection and 10 minutes for an answer, follows redirects and accepts only status 200. It sends `User-Agent: FortMox/<version> (Magic card collection app)` and an `Accept` header, which Scryfall asks for. Downloads go to `<name>.part` and are then moved, so half a file never counts. There are no conditional requests and no checksums.

The buttons on the Import page start "Download today's prices" and "Refresh card data" (product list and Scryfall, not tags) without the staleness checks, also when automatic download is off. They answer at once. An error in a manual download is not shown or logged (a failed product list is logged), and the status message can stay at, for example, "Downloading Scryfall card data". An unknown name after `/api/sync/` also answers 200.

## Scryfall cards

### Download

`ScryfallSync` asks `https://api.scryfall.com/bulk-data/default-cards` for the file's address, takes `jsonl_download_uri` or else `download_uri`, and saves it as `data/downloads/scryfall-default-cards.jsonl.gz`, about 55 MB. The reader accepts one JSON object per line, gzipped or not. It also tolerates a JSON array with one object per line: lines `[` and `]` are skipped and a trailing comma is removed.

### Which entries are kept

**All of them.** Digital cards, tokens, art series, oversized cards and foreign-only printings are all stored. Filtering happens later, in linking and search. The language (`lang`) is not stored, and neither are Scryfall's prices.

### Field mapping

`ScryfallCardMapper.toRow` produces 38 columns in a fixed order. "Front" means the first entry of `card_faces`, or the card itself if there are no faces. A top-level field wins when it is present, even if it is `null`, except where noted.

| # | Scryfall field | Column | Used for |
|---|---|---|---|
| 1 | `id` | `id` | Identity of a printing |
| 2 | `oracle_id`, else front | `oracle_id` | Same card across printings, tags |
| 3 | `cardmarket_id` | `cardmarket_id` | Exact link to a listing |
| 4 | `name` | `name` | Display, name matching |
| 5, 6 | `set`, `set_name` | `set_code`, `set_name` | Display, linking, search |
| 7 | `collector_number` | `collector_number` | Linking, deck text, scanner |
| 8 | `rarity` | `rarity` | Display, search |
| 9 | `released_at` | `released_at` | Sorting, year and era filters |
| 10 | `mana_cost`, else front | `mana_cost` | Display |
| 11 | `type_line`, see below | `type_line` | Display, search, token detection |
| 12 | `oracle_text`, see below | `oracle_text` | Display, search |
| 13, 14 | `flavor_text`, `artist`, else front | Same names | Card page |
| 15 to 17 | `image_uris.grid`, `.display`, `.art`, else front | `image_normal`, `image_large`, `image_art_crop` | Pictures |
| 18 | Second face's `image_uris.grid` | `image_back` | Flipping a card |
| 19 | `finishes` | `finishes` | Comma list; which finishes exist |
| 20 | `frame_effects` | `frame_effects` | Comma list |
| 21, 22 | `promo`, `full_art` | Same names | 0 or 1, missing is 0 |
| 23 | `scryfall_uri` | `scryfall_uri` | Link |
| 24 | `purchase_uris.cardmarket` | `cardmarket_uri` | Link |
| 25 | `layout` | `layout` | Art series, tokens |
| 26 | `digital` | `digital` | Excluded in linking |
| 27 | `border_color` | `border_color` | Regular art, printing picker |
| 28 | `promo_types` | `promo_types` | Comma list; special foils |
| 29 | `card_back_id` | `card_back_id` | Back of a single-faced card |
| 30 | `cmc`, else front | `cmc` | Mana value search, curve |
| 31 | `colors`, else all faces together | `colors` | `WUBRG` order; empty is colourless, `NULL` is unknown |
| 32 | `game_changer` | `game_changer` | 0 or 1 |
| 33 | `legalities` | `legalities` | Compact JSON, only the formats search knows |
| 34 | `color_identity` | `color_identity` | `WUBRG` order, as `colors` |
| 35 | `flavor_name`, else the faces' joined with ` // ` | `flavor_name` | Search and scanner for crossover names |
| 36 | Power, toughness, loyalty, defense | `stats` | Number in the bottom right corner |
| 37, 38 | `image_uris.jpeg`, of the front and the second face | `image_jpeg`, `image_back_jpeg` | Scanner index and picture check |

The table also has `match_name`, `kind` and `foil_treatment`. The import leaves them empty and `Products.storeNames` fills them during a re-link. If the import skips the re-link because nothing relevant changed, they stay empty, and "Pick the right printing" finds nothing for any card until the next re-link. This happens when the same bulk file is imported twice, for example after a schema change. A rebuild must fill them with the import.

### Cards with faces

- **Picture names.** Scryfall drops `large` and `art_crop` after 1 January 2027 and renames `normal` to `jpeg`. The mapper reads the new names and falls back to the old ones, for a file from before that.
- **Pictures.** A top-level `image_uris` wins. Otherwise the front's are used. The back picture exists only if the second face has its own.
- **Type line.** If missing at the top, the faces' types are joined with ` // `.
- **Rules text.** If missing at the top, each face gives `<name>: <text>`, with a line holding only `—` between them.
- **Stats.** `power/toughness`, else loyalty, else defense. With faces there is one per face, joined with ` // `, and an empty side stays empty: ` // 9/7`. If no face has any, the top level is used.
- **Reversible cards** (`layout` is `reversible_card`) have no type, text or mana value at the top. If both faces have the same `oracle_id`, it is the same card twice: type, text and stats come from the front only. If they differ, they are joined like other faces. Mana value and `oracle_id` always come from the front.

### Legalities

Kept formats are `standard`, `pioneer`, `modern`, `legacy`, `vintage`, `commander`, `duel` and `pauper`. One correction is made: `duel` becomes `not_legal` if Scryfall says `legal` there but `not_legal` in both Vintage and Commander. Scryfall calls a few digital-only and acorn cards legal in Duel Commander only.

### Import and re-import

In one transaction: delete all of `scryfall_card`, insert in batches of 2,000, then write three `app_state` values. A bad line or a missing name, set or collector number rolls everything back, so the old cards stay. A file with no cards at all is accepted and empties the table.

| Key | Meaning |
|---|---|
| `scryfall.syncedAt` | Time of the **import**, not Scryfall's file date |
| `scryfall.schema` | Version of the mapping, now `10` |
| `scryfall.contentHash` | Checksum of what linking reads, plus `/` and the card count |

The content hash covers the first 29 columns (`LINK_COLUMNS`). Each row is hashed with SHA-256, the first 8 bytes are read as a number, and all numbers are added. The order of cards therefore does not matter. Search fields, columns 30 to 36, are left out so that changes there do not cause a re-link.

After the transaction, links are rebuilt only if their inputs changed. The search index is rebuilt after every import, because it depends on `syncedAt`.

If the stored schema differs from the code's and there are cards, the app re-reads the bulk file it already has at startup, also when automatic download is off. If the file is gone, the data counts as stale and is downloaded, if automatic download is on. If the re-read fails, nothing is logged and that start does no downloads; the scheduled runs still do. A re-read of the old file sets `syncedAt` to now, so the next download is up to 7 days away although the content is older.

Data is stale when it was never imported, or `syncedAt` is more than 7 days ago (`vault.scryfall-max-age-days`), or the schema is old and the file is gone.

## Scryfall tags

Tags say what a card does, such as removal or ramp. They feed the `otag:` search and the card page. Scryfall's bulk file is used because paging their search for tags got the app blocked.

### File

`ScryfallTags.refresh` asks `https://api.scryfall.com/bulk-data/oracle-tags` (fixed in code) for `jsonl_download_uri` and saves `data/downloads/scryfall-oracle-tags.jsonl.gz`, about 6 MB. Each line is one tag:

```json
{"object":"tag","id":"r","slug":"removal","label":"removal","type":"oracle","aliases":[],
 "child_ids":["rc"],"taggings":[{"oracle_id":"...","weight":"strong"}]}
```

Only `type` = `oracle` is used; art tags are skipped. `weight` is ignored.

### Resolving

1. Names (slug, label and aliases) are normalised: trimmed, lower case, and spaces or underscores become `-`.
2. A name in `card-tags.txt` is looked up among all of these, because Scryfall says slugs may change. A slug wins over another tag's label or alias. Between two labels or aliases, the first in the file wins.
3. A tag brings its own cards and those of all its descendants through `child_ids`. Loops and unknown children are ignored.
4. A label gets the cards of all its tags together. A tag that Scryfall does not have is logged as a warning, and the label may end up empty.

`card_tag` (`tag` holds our label, plus `oracle_id`) is replaced in one transaction, and `scryfall.tags.syncedAt` is set. If the download or reading fails, last time's tags stay. A file without tags is accepted and empties the table.

Tags are stale after 7 days (the same setting as the cards), or when the parsed label list changed. The latter is a hash (`scryfall.tags.list`, first 16 hex digits), so changing only comments does nothing.

### The labels

`card-tags.txt` has one label per line: `label = tag tag ...`. `#` starts a comment, also at the end of a line. Labels and tags are lower case. A line without both sides stops the app at startup. The file's order is the order shown on screen.

There are 60 labels. Most have one tag with the same name:

`removal`, `spot-removal`, `sweeper`, `bounce`, `edict`, `tapper`, `counterspell`, `discard`, `burn`, `mill`, `graveyard-hate`, `tax`, `mass-land-denial`, `draw`, `card-advantage`, `cantrip`, `loot`, `rummage`, `wheel`, `impulse-draw`, `tutor`, `ramp`, `mana-dork`, `mana-rock`, `land-ramp`, `ritual`, `cost-reducer`, `untapper`, `anthem`, `overrun`, `combat-trick`, `protection`, `fog`, `evasion`, `gives-evasion`, `lifegain`, `recursion`, `reanimate`, `self-mill`, `sacrifice-outlet`, `blink`, `clone`, `copy-spell`, `extra-turn`, `extra-combat`.

The others have another Scryfall tag behind them:

| Label | Scryfall tags |
|---|---|
| `creature-removal` | `removal-creature` |
| `artifact-removal` | `removal-artifact` |
| `enchantment-removal` | `removal-enchantment` |
| `planeswalker-removal` | `removal-planeswalker` |
| `land-removal` | `removal-land` |
| `steal` | `theft` |
| `drain` | `drain-life` |
| `draw-engine` | `repeatable-draw` |
| `token-maker` | `repeatable-token-generator`, `army-in-a-can` |
| `hexproof` | `gives-hexproof` |
| `indestructible` | `gives-indestructible` |
| `wipe-protection` | `protects-all` |
| `haste` | `gives-haste` |
| `alt-win` | `alternate-win-condition` |
| `finisher` | `alternate-win-condition`, `overrun` |

## Image cache

The frontend sends pictures on Scryfall's hosts through `GET /api/image?url=...` (`lib/images.ts`). Other addresses are used directly. `ImageCache.get` works like this:

1. Accept only `https`, no port, and exactly the hosts `cards.scryfall.io`, `svgs.scryfall.io` and `backs.scryfall.io`. Otherwise 400. This keeps the endpoint from fetching anything else.
2. The key is the SHA-256 of the full URL, **including the query**. Scryfall puts a version number there, so a new number means a new picture.
3. The file is `data/images/<host>/<first 2 characters>/<key><extension>`. The extension is `.png`, `.svg` or `.webp` if the path ends so, otherwise `.jpg`. The content type follows from it, not from Scryfall's answer. Whether the answer is really an image is not checked.
4. If the file exists, serve it. If not, download it first. Two requests for one URL wait for one download.
5. If an address in one of the old sizes (`normal`, `large`, `art_crop`) fails, the size that replaced it is tried. The printed card backs still use `large`: Scryfall gives no link for them, and had no WebP version in December 2026.

The browser may keep an image for a year. Failure to download gives 502 and nothing is stored, so the next request tries again. The interface has no direct fallback to Scryfall.

There is no size limit, no expiry and no clean-up. The folder may be deleted at any time and is not in the backup.

## The Card data page

This page only reads. It shows how listings were matched per method, how each Cardmarket expansion is tied to a Scryfall set, and the owner's cards without a certain match. Expansions can be filtered on "You own cards from", "Not fully exact" and "All", start with 60 rows and grow by 200. Its lists of cards stop at 1,000. Corrections are made on the card page and run on the import thread.

The Import page is where downloads start and where data status is shown: price guide days, cards known, orders, collection, last Scryfall and tag import, and the last background message. It refreshes status every 5 seconds and a running job every 0.7 seconds. It lists the 100 newest imported files.

## Failure behaviour in short

| Pipeline | On failure |
|---|---|
| Uploaded file | `FAILED` with the error text. The database is unchanged and the copy is deleted. |
| Inbox file | Same, but the file stays and is tried again. |
| Price guide download | Old prices stay. Tried again within 4 hours. If the download worked but the import failed or skipped the file, the file is kept, and each new try saves another. |
| Product list | Logged; the Scryfall step continues. |
| Scryfall cards | Rolled back. The previous cards stay, but the bulk file on disk is already the new one. |
| Tags | The previous tags stay. |
| Image | 502, nothing stored. |

## Where it is in the code

Backend, under `backend/src/main/java/dk/renner/vault`:

- `ingest/FileSniffer`, `ingest/FileKind`: recognising files
- `ingest/IngestService`: hash, transaction, result of one file
- `ingest/IngestJobs`: worker thread, jobs, moving and deleting files
- `ingest/InboxWatcher`: the inbox folder
- `ingest/ImportResult`, `ingest/SourceFileRepository`: statuses, `source_file`
- `ingest/FileImporter`: what each file type implements
- `web/IngestController`: upload, folder scan, job status
- `orders/OrderCsvParser`, `orders/ArticleDescriptionParser`: reading the CSV
- `orders/OrderCsvImporter`, `orders/OrderRepository`: storing orders, marking them
- `collection/CollectionRepository`: waiting lines, adding, declining, defaults
- `prices/PriceGuideReader`, `prices/PriceGuideImporter`, `prices/PriceRepository`: price guides
- `prices/GapFiller`: filling gaps when reading
- `catalog/ProductCatalogImporter`: product list
- `catalog/BackgroundSync`: scheduled and manual downloads
- `catalog/ScryfallSync`, `catalog/ScryfallCardMapper`: Scryfall cards
- `catalog/ScryfallTags`: tags
- `images/ImageCache`, `web/ImageController`: images
- `shared/Hashing`, `shared/Inputs`, `shared/Gzip`, `shared/Money`, `shared/Http`: helpers
- `web/OrderController`, `web/CollectionController`, `web/StatusController`, `web/CardDataController`: the remaining endpoints

Resources, under `backend/src/main/resources`: `application.yml`, `card-tags.txt`, and in `db/migration` V1 (tables), V2 (zero prices), V4 (order status), V19 (price evidence), V22 (tags) and V33 (condition and date required).

Frontend, under `frontend/src`: `pages/ImportPage.tsx`, `pages/OrdersPage.tsx`, `pages/OrderPage.tsx`, `pages/CardDataPage.tsx`, `api/client.ts` (batches), `lib/files.ts` (dropped folders), `lib/images.ts` (image addresses).

## Tests that pin this behaviour

- `FileSnifferTest.detectsByContent`
- `IngestApiTest`: `uploadsAreImportedInOneJobEvenWhenSentInParts`, `importsAFolderAndLeavesItsFilesWhereTheyAre`, `inboxFilesAreImportedAndMovedAside`
- `EndToEndTest`: `importsOrdersAndDeduplicates`, `importsPriceGuidesOncePerDay`, `importsCatalogAndScryfallAndLinks`, `unknownFilesAreSkipped`, `addsOrderCardsToCollectionOnlyOnce`, `refundedOrdersLeaveTheCollectionUntilUnmarked`, `onlyNewCardDataMakesTheLinksStale`
- `OrderCsvParserTest`: `parsesOrdersAndLines`, `neverKeepsSellerAddress`
- `ArticleDescriptionParserTest`: all six tests
- `MoneyTest.parsesCardmarketAmounts`
- `PriceGuideReaderTest`: `readsHeaderAndRowsInCents`, `stopsWhenHeaderIsRejected`
- `GapFillerTest`: all four tests
- `ScryfallCardMapperTest`: all six tests
- `ScryfallTagsTest`: `readsLabelLines`, `shippedListIsValidAndHasNoDuplicateLabels`, `readsTheBulkFileWithChildTagsAndAliases`
- `ImageCacheTest.onlyFetchesFromScryfallImageHosts`, `ApiAnswersTest.images`
- `ApiAnswersTest`: `ordersAndTheirLines`, `collectionItems`
- Frontend `pages/other.test.tsx`, groups "Orders" and "Import"; `lib/images.test.ts`

Not covered by a test: gzip input, orders without seconds, the inbox keeping a failed file, zero prices becoming `NULL`, a guide date near midnight, a failing file rolling back, `BackgroundSync`, real downloads, schema re-import, and a byte order mark in the CSV reader.
