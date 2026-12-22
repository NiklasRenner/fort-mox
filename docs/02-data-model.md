# Data model

This page describes the SQLite database `data/vault.db` as it is after all migrations, V1 to V35: every table, view, column and stored setting, and who writes and reads them.

What a rebuild must not get wrong:

- **A listing is not a printing.** Prices, orders and the collection use Cardmarket's product id. Decks, scans and pins use Scryfall's printing id. The derived `product` table joins the two worlds.
- **Only a small part is user data.** Orders, collection, decks, pins and scan data cannot be downloaded again. Neither can old price guides, although they are not the user's own data.
- **The value of a card is defined once**, in the view `product_price`. The set of cards that count as owned is defined once, in the view `owned_item`.
- **NULL has a meaning in most columns**, and it is often not the same as 0 or an empty string. The tables below say what it means.
- **There are few foreign keys, on purpose.** Derived and downloaded tables are emptied and refilled, and user data must survive that.

## Overview

```mermaid
erDiagram
    source_file ||--o{ price_snapshot : "source of"
    source_file ||--o{ purchase_order : "source of"
    price_snapshot ||..o{ price_point : "guide_date"
    purchase_order ||--o{ order_line : "order_id"
    order_line |o--o| collection_item : "source_order_line"
    cm_product |o..|| product : "id_product"
    scryfall_card |o..o{ product : "scryfall_id / printing_id"
    cm_expansion |o..o{ product : "id_expansion"
    link_override |o..o| product : "pins id_product"
    product ||..o{ price_point : "id_product"
    product ||..o| current_price : "id_product"
    product ||..o| card_search : "id_product"
    product ||..o{ collection_item : "id_product"
    product ||..o{ order_line : "id_product"
    scryfall_card }o..o{ card_tag : "oracle_id"
    deck ||--o{ deck_card : "deck_id"
    scryfall_card |o..o{ deck_card : "scryfall_id"
    scan_session |o--o{ scan_photo : "session_id"
    scryfall_card |o..o{ scan_photo : "printing_id"
    collection_item |o..o| scan_photo : "collection_item_id"
```

Solid lines are real foreign keys. Dotted lines are joins that the database does not enforce.

| Table | Kind | Written by |
|---|---|---|
| `source_file` | record of imports; the order file rows are backed up | `SourceFileRepository`, `UserDataSnapshot.restore` |
| `cm_product` | downloaded, can be downloaded again | `ProductCatalogImporter` |
| `scryfall_card` | downloaded, can be downloaded again | `ScryfallSync` (three columns by `linking/Products`) |
| `card_tag` | downloaded, can be downloaded again | `ScryfallTags` |
| `price_snapshot`, `price_point` | downloaded history; **past days cannot be downloaded again** | `PriceRepository` |
| `price_evidence` | derived from `price_point` | `PriceRepository` |
| `product`, `cm_expansion` | derived | `CardLinker` and the classes in `catalog/linking` |
| `current_price` | derived | `CurrentPrices` |
| `card_search` | derived | `SearchIndex` |
| `purchase_order`, `order_line` | user data, from the user's CSV files plus their own marks | `OrderRepository`, `CollectionRepository` (status only), `UserDataSnapshot.restore` |
| `collection_item` | user data | `CollectionRepository`, `UserDataSnapshot.restore` |
| `link_override` | user data | `CardLinks.override`, `UserDataSnapshot.restore`, migration V28 |
| `deck`, `deck_card` | user data | `DeckRepository`, `UserDataSnapshot.restore` |
| `scan_photo`, `scan_session` | user data, **not in the git backup** | `ScanRepository`, `ScanImport`, `ScanSessions` |
| `app_state` | settings and stamps | see [app_state](#app_state) |
| `owned_item`, `product_price` | views | nobody |

Two more tables exist that the app does not manage itself: `flyway_schema_history` (which migrations ran) and `sqlite_sequence` (counters for `AUTOINCREMENT`).

## Conventions

| Topic | Rule |
|---|---|
| Money | Whole euro cents in INTEGER columns. 12,47 EUR is `1247`. NULL means unknown. |
| Booleans | INTEGER 0 or 1. |
| Instants | UTC text from Java's `Instant.toString()`, such as `2026-12-18T13:40:00Z`. The number of decimals varies (none, 3, 6 or 9), so sorting them as text is only exact to the second. |
| Dates | `yyyy-MM-dd` text. |
| Order time | `purchase_order.purchased_at` is `LocalDateTime.toString()`: local time as Cardmarket wrote it, without a zone. Seconds are left out when they are zero, so both `2026-01-02T10:15` and `2026-01-02T10:15:30` occur. |
| Guide day | The date part of the price guide's own `createdAt`, in the offset written in the file (`PriceGuideReader.header`). It is not converted to UTC. A guide made at `2026-07-01T00:30:00+0200` belongs to 1 July. |
| "Today" | The PC's own time zone (`LocalDate.now()`): default purchase date, whether today's guide is missing, folder names of scan photos, names of scan sessions. |
| Lists in a column | Comma separated without spaces, such as `nonfoil,foil`. NULL when empty. To test for one entry the SQL wraps both sides in commas: `',' \|\| finishes \|\| ',' LIKE '%,foil,%'`. |
| Colours | Letters from `WUBRG` in that order. `''` means colourless, NULL means unknown. |
| Ids | Cardmarket product id: INTEGER. Scryfall printing id and oracle id: 36 character UUID text. |
| Row storage | `price_point`, `price_evidence`, `current_price` and `card_tag` are `WITHOUT ROWID`. |
| Deletes | Only `deck_card` follows its parent (cascade). The other foreign keys refuse the delete, so the code has to clear rows in the right order. |
| Text comparison | Names use `COLLATE NOCASE`, which in SQLite only covers ASCII letters. Linking uses names that Java lower-cased beforehand (`CardNames`). |

One value breaks the instant rule: if a restored order names a source file that the backup does not list, `UserDataSnapshot` stores `imported_at` as SQLite's `datetime('now')`, which has a space and no `Z`.

### Connection settings

Set in `DatabaseConfig`:

| Setting | Value | Why |
|---|---|---|
| Journal mode | WAL | Readers do not wait for the writer. |
| Synchronous | NORMAL | Reason not recorded. |
| Foreign keys | on | SQLite has them off by default. Without this, deleting a deck would leave its cards behind. |
| Busy timeout | 600,000 ms | A second writer waits instead of failing. |
| Transaction mode | IMMEDIATE | A transaction that reads first and writes later would fail at once if another writer came in between. |
| Page cache | 64 MB per connection | Search reads all of `card_search`. The code comment gives 3 to 4 times faster searches. |
| Journal size limit | 64 MB | Otherwise the WAL file stays as large as the biggest rebuild. |
| Pool | 10 connections, 120 s to get one | Background writers plus a page's parallel requests. |

The schema needs a recent SQLite. V33 uses `ALTER TABLE ... ALTER COLUMN ... SET NOT NULL`, which older versions do not have. The project uses `sqlite-jdbc` 3.55.0.0, and all 34 migrations also run in order on plain SQLite 3.55.0.

## Imported tables

### source_file

One row per file that was imported. It makes sure the same file is never imported twice, and other rows point to it as their origin.

Written by `SourceFileRepository`. Read by `IngestService` (duplicate check), the Import page, the order pages (file name) and the backup.

| Column | Type | Meaning |
|---|---|---|
| `id` | INTEGER, key, autoincrement | |
| `sha256` | TEXT, not null, unique | Lower case hex of the file's bytes as given. A gzipped file and its unpacked copy have different hashes. |
| `file_name` | TEXT, not null | Display name, may hold a relative path such as `inbox/orders.csv`. |
| `kind` | TEXT, not null | `ORDER_CSV`, `PRICE_GUIDE` or `PRODUCT_CATALOG`. Unknown files get no row. |
| `size_bytes` | INTEGER, not null | Size as given, so compressed size for a `.gz`. |
| `imported_at` | TEXT, not null | Instant. |
| `summary` | TEXT | Result as a sentence, for example `3 new orders (12 articles), 1 already imported`. |

A failed import leaves no row, because the row and the import share one transaction. A file whose contents were all known (a second guide for the same day) does get a row. Scryfall files are never listed here.

### cm_product

Cardmarket's public list of Magic singles. `ProductCatalogImporter` inserts or updates by `id_product` and never deletes, so a product that Cardmarket removes stays. Read by the linking rules and by `CardLinks.candidates`.

| Column | Type | Meaning |
|---|---|---|
| `id_product` | INTEGER, key | Cardmarket's product id. |
| `name` | TEXT, not null | Cardmarket's name, may hold `(V.2)` for a version or `Token (White 4/4)`. |
| `id_expansion` | INTEGER | Cardmarket's expansion number. The file has no expansion names. |
| `id_metacard` | INTEGER | Cardmarket's number for the card across expansions. Stored and indexed, but nothing reads it. |
| `date_added` | TEXT | As in the file, `yyyy-MM-dd HH:mm:ss`. Nothing reads it. |

Indexes: `idx_cm_product_name` (name, no case) and `idx_cm_product_metacard`. No current query needs either; the name lookups now use `match_name`.

### scryfall_card

One row per printing in Scryfall's `default-cards` file. The whole table is emptied and refilled in one transaction (`ScryfallSync.importNow`), with `ScryfallCardMapper` turning JSON into columns. Read by linking, search index, card page, decks and scanner.

| Column | Type | Meaning |
|---|---|---|
| `id` | TEXT, key | Scryfall printing id. |
| `oracle_id` | TEXT | Same for all printings of a card. From the front face when the card itself has none. |
| `cardmarket_id` | INTEGER | The Cardmarket product Scryfall ties to it. NULL when Scryfall gives none. A few are wrong, see `StrayIds`. |
| `name` | TEXT, not null | Full name, `Front // Back` for two faces. |
| `set_code` | TEXT, not null | Lower case. |
| `set_name` | TEXT, not null | |
| `collector_number` | TEXT, not null | Text, because of values such as `12a`, `XLN-161` and `7★`. |
| `rarity` | TEXT | `common`, `uncommon`, `rare`, `mythic`, `special`, `bonus`. |
| `released_at` | TEXT | Date. |
| `mana_cost` | TEXT | Like `{1}{R}`. From the front face when the card has none. |
| `type_line` | TEXT | Faces joined with ` // `. For a reversible card with the same card on both sides: one face only. |
| `oracle_text` | TEXT | Rules text. For cards with faces: `Name: text` per face, with a line holding only `—` between them. |
| `flavor_text`, `artist` | TEXT | From the front face when the card has none. |
| `image_normal`, `image_large`, `image_art_crop` | TEXT | What the app shows: URLs on `cards.scryfall.io` of the WebP sizes `grid`, `display` and `art`, including the `?` version stamp. NULL when there is no picture. |
| `image_back` | TEXT | `grid` picture of the second face. NULL when there is no second picture. |
| `image_jpeg`, `image_back_jpeg` | TEXT | The same two pictures as JPEG, only for the scanner: its index was built from them, and WebP matches a little worse. Since V35. |
| `finishes` | TEXT | List of `nonfoil`, `foil`, `etched`. |
| `frame_effects` | TEXT | List, such as `showcase,extendedart`. |
| `promo`, `full_art` | INTEGER, not null, default 0 | Booleans. |
| `scryfall_uri`, `cardmarket_uri` | TEXT | Links to the web pages. |
| `layout` | TEXT | Scryfall's layout, such as `normal`, `token`, `art_series`, `reversible_card`. |
| `digital` | INTEGER, not null, default 0 | 1 for cards that exist only online. |
| `border_color` | TEXT | `black`, `white`, `gold` and so on. |
| `match_name` | TEXT | Front face name in lower case (`CardNames.scryfallMatchName`). |
| `kind` | TEXT | `CARD`, `TOKEN` or `ART_SERIES`. |
| `promo_types` | TEXT | List, as Scryfall gives it. |
| `foil_treatment` | TEXT | The first name from `Treatments.FOILS` found in `promo_types`, such as `surgefoil`. NULL for none. |
| `card_back_id` | TEXT | Scryfall's id for a single-faced card's back. |
| `cmc` | REAL | Mana value. NULL when unknown. |
| `colors` | TEXT | WUBRG letters, both faces together. |
| `game_changer` | INTEGER | 1 when on Commander's Game Changers list, else 0. |
| `legalities` | TEXT | JSON object such as `{"modern":"legal","commander":"banned"}`. Only the formats in `CardQuery.FORMATS`: standard, pioneer, modern, legacy, vintage, commander, duel, pauper. Values are Scryfall's `legal`, `not_legal`, `restricted`, `banned`. |
| `color_identity` | TEXT | WUBRG letters. |
| `flavor_name` | TEXT | The other name printed on a crossover card. |
| `stats` | TEXT | `4/3`, a loyalty or a defense. One per face joined with ` // `; ` // 9/7` means only the back has one. |

`match_name`, `kind` and `foil_treatment` are not filled by the import. `linking/Products.storeNames` fills them for rows where `match_name` is NULL, as part of a re-link. An import empties them. If the import then finds that nothing relevant changed, there is no re-link and they stay NULL until the next one. `CardLinks.candidates`, which lists printings to choose from, needs them and finds nothing in that time.

`duel` has one correction in `ScryfallCardMapper.legalities`: "legal" becomes "not_legal" when the card is legal in neither Vintage nor Commander, because Scryfall calls some digital-only and acorn cards legal there.

| Index | Used for |
|---|---|
| `idx_scry_cardmarket` (cardmarket_id) | Joining Scryfall to Cardmarket when `product` is built. |
| `idx_scry_oracle` (oracle_id) | All printings of a card. |
| `idx_scry_name` (name, no case) | Finding a card by name when a deck is imported. |
| `idx_scryfall_match_name` (match_name) | Linking by name. |
| `idx_scry_set_number` (set_code, collector_number) | Moxfield's `(SET) 123`. Works because set codes are lower case and the deck importer lower-cases its input. |

### card_tag

What a card does, such as `removal` or `ramp`. `ScryfallTags.store` replaces everything in one transaction. Read by search (`otag:`) and the card page.

| Column | Type | Meaning |
|---|---|---|
| `tag` | TEXT, not null, key part 1 | The app's own label from `card-tags.txt`. |
| `oracle_id` | TEXT, not null, key part 2 | The card. |

`WITHOUT ROWID`. The key order serves "all cards with this label"; the index `card_tag_oracle` serves "all labels of this card".

### price_snapshot

One row per imported price guide day. Read to find the latest day, comparison days and the list of days. `PriceDates` asks this small table, not `price_point`.

| Column | Type | Meaning |
|---|---|---|
| `guide_date` | TEXT, key | See "Guide day" above. The first file for a day wins; later ones are ignored. |
| `created_at` | TEXT, not null | The guide's `createdAt` unchanged, for example `2026-07-01T02:44:17+0200` (no colon in the offset). |
| `source_file_id` | INTEGER, not null, FK `source_file` | |
| `product_count` | INTEGER, not null | Rows in the guide. |

### price_point

All prices of every product on every guide day, exactly as imported. This is the largest table: 13,452,861 rows, 633 MB plus 289 MB for the date index, out of a 1.3 GB file.

Written by `PriceRepository.insertPoints` in batches of 5,000 with `INSERT OR IGNORE`. App code reads it through `product_price`.

| Column | Type | Meaning |
|---|---|---|
| `id_product` | INTEGER, not null, key part 1 | |
| `guide_date` | TEXT, not null, key part 2 | |
| `low`, `trend`, `avg`, `avg1`, `avg7`, `avg30` | INTEGER | Cents, Cardmarket's non-foil fields. |
| `low_foil`, `trend_foil`, `avg_foil`, `avg1_foil`, `avg7_foil`, `avg30_foil` | INTEGER | Cents, Cardmarket's foil fields (`low-foil` and so on in the file). |

NULL means Cardmarket had no price. Cardmarket also writes 0 for that, and the reader turns 0 into NULL. A price that rounds to 0 cents becomes NULL too.

`WITHOUT ROWID`, so rows are stored in key order and one card's history lies together. `idx_price_point_date` is there for reading a whole day at once (`current_price`, market movers).

### price_evidence

Whether a product was ever priced in each finish. Linking uses this instead of prices, because a normal price guide must not cause a re-link (V19).

| Column | Type | Meaning |
|---|---|---|
| `id_product` | INTEGER, key | |
| `has_nonfoil` | INTEGER, not null | 1 when some guide had a non-foil **trend**. |
| `has_foil` | INTEGER, not null | 1 when some guide had a foil trend. |

The flags only turn on. `PriceRepository.rebuildEvidence` can rebuild the table after manual edits, but only tests call it.

## Derived tables

### product

One row per Cardmarket product the app knows: from `cm_product`, Scryfall's Cardmarket ids, single cards in orders, and the collection. It is emptied and rebuilt in one transaction by `CardLinker.rebuild`, and only by that. Everything that shows a card reads it.

| Column | Type | Meaning |
|---|---|---|
| `id_product` | INTEGER, key | Cardmarket's product id. |
| `name` | TEXT, not null | Scryfall's name when linked by id or pin (some other rules set it too), else the order's, else Cardmarket's. |
| `set_name` | TEXT | Scryfall's, else Cardmarket's from an order file, else the anchor set's. May end in ` (other printing)`. |
| `set_code` | TEXT | Scryfall's code. NULL when the listing is not in a Scryfall set. |
| `collector_number` | TEXT | Scryfall's when the link is to that printing, else from an order. A `SAME_SET`, `TWIN_SET` or `NAME_ONLY` link does not copy the number, so it is NULL there unless the user ordered the card. |
| `rarity` | TEXT | Lower case. From an order it can be a Cardmarket word that Scryfall does not use, such as `land`. |
| `released_at` | TEXT | Date. NULL when not known for this listing. |
| `oracle_id` | TEXT | The card. NULL when nothing matched. |
| `scryfall_id` | TEXT | The printing whose data and art are shown. It may only be borrowed. NULL for `NONE` and for `WITHDRAWN`, which can still have an `oracle_id`. |
| `match_type` | TEXT, not null | `EXACT`, `NAME` or `NONE`. Older and coarser than `link_method`. |
| `image_normal`, `image_art_crop`, `image_back` | TEXT | Copied URLs. NULL means shown without art. |
| `artist` | TEXT | Who drew that art, for the credit next to cropped art. NULL without art. Since V35. |
| `is_mtg` | INTEGER, not null | 0 when the product is in no Magic source (`cm_product`, Scryfall's ids, or any Magic price guide), for example another game's card in a mixed order. |
| `hidden` | INTEGER, not null, default 0 | 1 leaves it out of lists. See below. |
| `link_method` | TEXT | A `LinkMethod` name, see below. |
| `link_note` | TEXT | A sentence that says why, shown on the card page. NULL for a product that is not Magic, and by accident for many `OTHER_LISTING` and `SPECIAL_FOIL` rows: see [card linking](04-card-linking.md). |
| `id_expansion` | INTEGER | Cardmarket's expansion, NULL when not in `cm_product`. |
| `finishes` | TEXT | Finishes this **listing** is known to sell. NULL when unsure. |
| `foil_only` | INTEGER, not null, default 0 | 1 when `finishes` is known and has no `nonfoil`. Set once, in `Finishes.setFlags`. |
| `link_certain` | INTEGER, not null, default 0 | Copy of `LinkMethod.certain`. |
| `printing_id` | TEXT | The printing this listing **is**. NULL when it only borrows the art. |
| `finish` | TEXT | Set when Cardmarket split a printing over listings: `nonfoil`, `foil`, `etched`, or a special foil code such as `silverfoil`. NULL means every finish the printing has. |
| `match_name`, `base_name` | TEXT | The name as compared, and the name without `(V.n)`, both lower case. |
| `version` | INTEGER | The n in `(V.n)`. NULL when there is none. |
| `token` | INTEGER | 1 when Cardmarket's name is that of a token. |
| `kind` | TEXT | `CARD`, `TOKEN`, `NON_CARD` or `ART_SERIES`, by name. |
| `foil_treatment` | TEXT | The special foil this listing's foil is, when known. |

`scryfall_id` and `printing_id` are easy to mix up. A foreign printing that borrows art has a `scryfall_id` and no `printing_id`. Code that groups listings uses `COALESCE(printing_id, id_product)`.

| `link_method` | `match_type` | Certain | Finishes from Scryfall | Is that printing |
|---|---|---|---|---|
| `CARDMARKET_ID` | EXACT | yes | yes | yes |
| `MANUAL` | EXACT | yes | yes | yes |
| `SAME_NUMBER` | EXACT | yes | yes | yes |
| `FREED_PRINTING` | EXACT | yes | yes | yes |
| `OTHER_LISTING` | EXACT | yes | no, but a rule may set them | yes |
| `SPECIAL_FOIL` | EXACT | yes | no, the rule sets them | yes |
| `TWIN_SET` | NAME | yes | no | no |
| `WITHDRAWN` | NONE | yes | no | no |
| `SAME_SET` | NAME | no | no | no |
| `NAME_ONLY` | NAME | no | no | no |
| `NONE` | NONE | no | no | no |

Hidden products are Art Series cards (always, also when owned) and, unless they are in the collection or in an order, oversized cards, tokens, things that are not cards, and listings that matched nothing (`Visibility`).

Indexes: `idx_product_name` (name, no case; no current query needs it, since search moved to `card_search`), `idx_product_oracle` (all printings of a card), `idx_product_printing` (all listings of a printing), `idx_product_scryfall` (linking rules).

### cm_expansion

What each Cardmarket expansion corresponds to at Scryfall. Rebuilt with `product` by `ExpansionAnchors`. Read by the linking rules and the Card data page.

| Column | Type | Meaning |
|---|---|---|
| `id_expansion` | INTEGER, key | |
| `name` | TEXT | Cardmarket's name, learned from order files. NULL when no order had a card from it. |
| `anchor_set_code`, `anchor_set_name` | TEXT | The Scryfall set. NULL when none fits. |
| `anchor_method` | TEXT | `LINKED`: most common set among products linked by id. `SAME_CARDS`: at least 90% of 10 or more names are in the set, and they cover at least 30% of it. NULL: no anchor. |
| `coverage` | REAL | 0 to 1, three decimals. LINKED: share of products linked to that set by id. SAME_CARDS: share of names found. |
| `products` | INTEGER, not null | Magic products in the expansion, hidden ones included. |
| `exact` | INTEGER, not null | Products linked by Cardmarket id, minus dropped stray ids. |

### current_price

Prices of the latest guide and of the one 30 days earlier, one row per product, so lists read a plain row. `CurrentPrices.refresh` empties and refills it from `product_price`. Read by every card list, search and the collection.

| Column | Type | Meaning |
|---|---|---|
| `id_product` | INTEGER, key | |
| `trend`, `trend_foil`, `low`, `low_foil`, `avg7`, `avg7_foil` | INTEGER | Cents on the latest guide. |
| `trend_prev`, `trend_foil_prev` | INTEGER | Cents on the comparison guide. |
| `value`, `value_foil` | INTEGER | The value on the latest guide, from the view. |
| `value_prev`, `value_foil_prev` | INTEGER | The value on the comparison guide. |
| `price` | INTEGER | `COALESCE(value, value_foil)`. Used for sorting and `p:` filters. NULL means no price at all. |

A product is missing when it was in neither guide, or is not in `product`. The two dates themselves are not columns; they are in the `current_price.stamp` setting. V9's comments say "about a week earlier" and that `price` is a trend; both are out of date.

The comparison guide is the latest one on or before 30 days before the newest. With less history it is the oldest guide (`PriceDates.compare`).

### card_search

A narrow copy of what search filters on, one row per product with `is_mtg = 1` and `hidden = 0`. Rebuilt by `SearchIndex`. The reason is speed: joining to the wide `scryfall_card` was most of the time of a search (V25).

| Column | Type | Meaning |
|---|---|---|
| `id_product` | INTEGER, key | |
| `printing_key` | TEXT, not null | `COALESCE(printing_id, id_product)`. So it holds a Scryfall id, or a product id as text. |
| `listing_rank` | INTEGER, not null | 1 for the listing that shows the printing: linked by Cardmarket id first, then one without a split finish, then the lowest product id. |
| `oracle_id`, `name`, `set_code`, `set_name`, `rarity`, `released_at`, `link_certain` | as in `product` | |
| `has_image` | INTEGER, not null | 1 when the product has a picture. |
| `type_line`, `oracle_text`, `cmc`, `colors`, `color_identity`, `game_changer`, `legalities`, `flavor_name` | as in `scryfall_card` | NULL when the product has no Scryfall card. |
| `card_rank` | INTEGER | 1 for the row that shows a card when nothing narrows the search to certain printings: `listing_rank` 1 first, then with a picture, newest, certain link, lowest id. |

`idx_card_search_oracle` (oracle_id) lets `deck:`, `is:ownedcard` and `otag:` look up a short list of cards instead of reading the whole table (V31).

The index is filled by an `INSERT` without column names, so the order of its `SELECT` must match the column order, in which `flavor_name` and `card_rank` come last.

## User data

### purchase_order

One row per Cardmarket order. `OrderRepository` inserts, and an order id that exists is skipped, never updated.

| Column | Type | Meaning |
|---|---|---|
| `order_id` | TEXT, key | Cardmarket's order number. |
| `source_file_id` | INTEGER, not null, FK `source_file` | The first file that had it. |
| `seller_username`, `seller_country` | TEXT | Name and address are never stored. |
| `purchased_at` | TEXT, not null | Local date and time, see Conventions. |
| `article_count` | INTEGER, not null | As stated in the file, not recounted. |
| `merchandise_cents`, `shipping_cents`, `fee_cents`, `total_cents` | INTEGER, not null | An empty amount is stored as 0. |
| `currency` | TEXT, not null | As in the file. Nothing converts or checks it; all sums assume euro. |
| `status` | TEXT | NULL normal, `REFUNDED` or `NOT_RECEIVED`. |
| `status_note` | TEXT | Free text. |
| `status_at` | TEXT | Instant of the mark. All three are cleared together when the mark is removed. |

### order_line

One row per article in an order.

| Column | Type | Meaning |
|---|---|---|
| `id` | INTEGER, key, autoincrement | Changes on a restore. The lasting identity is (`order_id`, `line_no`). |
| `order_id` | TEXT, not null, FK `purchase_order` | |
| `line_no` | INTEGER, not null | From 1. Unique together with `order_id`. |
| `id_product` | INTEGER, not null | No foreign key; may be another game's product. |
| `quantity` | INTEGER, not null | |
| `name` | TEXT, not null | The localized name when the file has one, else parsed from the description. |
| `expansion`, `collector_number`, `rarity` | TEXT | As Cardmarket writes them. NULL when missing. |
| `condition` | TEXT | `MT`, `NM`, `EX`, `GD`, `LP`, `PL` or `PO`. NULL for things that are not single cards. |
| `language` | TEXT | English word, such as `English`. |
| `foil`, `signed`, `altered` | INTEGER, not null, default 0 | Booleans. `signed` and `altered` are only stored and backed up; no API returns them and they are not copied to the collection. |
| `unit_price_cents` | INTEGER, not null | Per copy. |
| `kind` | TEXT, not null | `SINGLE` (has a condition) or `OTHER` (sealed, accessories). |
| `raw_description` | TEXT, not null | The original text, to trace or parse again. |
| `collection_status` | TEXT | NULL not decided, `ADDED` or `DECLINED`. |

A deleted collection row does not reset `collection_status`. The order line stays `ADDED` and is not offered again.

Index: `idx_order_line_product` (id_product) for the purchases on a card page.

### collection_item

One row per batch of equal copies that was added. This is the write table. Read through `owned_item`.

| Column | Type | Meaning |
|---|---|---|
| `id` | INTEGER, key, autoincrement | Changes on a restore. |
| `id_product` | INTEGER, not null | The Cardmarket listing. Not checked against `product`. |
| `quantity` | INTEGER, not null, must be over 0 | |
| `foil` | INTEGER, not null, default 0 | 1 for foil and for etched. Which special finish it is follows from the listing. |
| `condition` | TEXT, not null | Default `EX`. The seven codes above; the server does not check them. |
| `language` | TEXT | NULL when unknown (manual and scanned copies). |
| `unit_price_cents` | INTEGER | Paid per copy. NULL when not known, which is not the same as 0. Such copies are left out of the gain. |
| `acquired_on` | TEXT, not null | Date. The order's date, the scan day, or today. The server does not check the format. |
| `source_order_line` | INTEGER, unique, FK `order_line` | NULL for manual and scanned copies. Unique, so a line is added at most once. |
| `note` | TEXT | Scanned copies get `Scanned`. |
| `added_at` | TEXT, not null | Instant. |

Index: `idx_collection_product` (id_product).

A new copy without a condition or date gets EX and today in `CollectionRepository.NewItem`. The import from orders applies the default condition in its own SQL, because `INSERT OR IGNORE` would silently drop a line that breaks the not-null rule.

### link_override

The user's corrections: this Cardmarket product is that printing. Read by `Products.applyOverrides`, where it wins over Scryfall's own id.

| Column | Type | Meaning |
|---|---|---|
| `id_product` | INTEGER, key | |
| `scryfall_id` | TEXT, not null | If that printing disappears from Scryfall's data, the pin is ignored without a message. |
| `note` | TEXT | |
| `created_at` | TEXT, not null | Instant. |

V28 inserts two rows into every database, also a new and empty one.

### deck

| Column | Type | Meaning |
|---|---|---|
| `id` | INTEGER, key, autoincrement | Kept in the backup, because the card lines refer to it. |
| `name` | TEXT, not null | Blank input becomes `Untitled deck`. Not unique. |
| `format` | TEXT, not null, default `commander` | One of `CardQuery.FORMATS`. |
| `description` | TEXT | |
| `created_at` | TEXT, not null | Instant. |
| `updated_at` | TEXT, not null | Instant of the last change to the deck or its cards. The deck list sorts by it. Not in the backup; a restore sets it to `created_at`. |

### deck_card

One row per printing and finish on a board. It holds a Scryfall printing, so a card that Cardmarket does not sell can be in a deck, without a price.

| Column | Type | Meaning |
|---|---|---|
| `id` | INTEGER, key, autoincrement | A new id is given when board, printing or finish changes. |
| `deck_id` | INTEGER, not null, FK `deck`, on delete cascade | |
| `board` | TEXT, not null | `commander`, `main` or `maybe`. |
| `scryfall_id` | TEXT, not null | Printing id, no foreign key. An id Scryfall no longer has is shown as an unknown card. |
| `finish` | TEXT, not null, default `nonfoil` | `nonfoil`, `foil` or `etched`. Special foils are not allowed here. |
| `quantity` | INTEGER, not null, must be over 0 | |
| `added_at` | TEXT, not null | Not in the backup. |

Unique on (`deck_id`, `board`, `scryfall_id`, `finish`): adding the same again raises the quantity. `idx_deck_card_deck` repeats the first column of that unique index.

### scan_session

| Column | Type | Meaning |
|---|---|---|
| `id` | INTEGER, key | Not autoincrement. |
| `name` | TEXT, not null | Default such as `Scan session 5 Dec 14:30`, local time. |
| `started_at` | TEXT, not null | Instant. |
| `ended_at` | TEXT | Instant. NULL means it is the open session. The code keeps at most one open; the database does not enforce it. |

### scan_photo

One row per kept picture. The pictures are files under `data/scans`; `labels.jsonl` there repeats the labels, the guess, `sha256`, `taken_at` and `confirmed`, but not the row id, the import state or the session. It is rewritten in full after every change made through `ScanService`. The database row is the truth.

| Column | Type | Meaning |
|---|---|---|
| `id` | INTEGER, key | Not autoincrement: the id of a deleted newest photo is used again. |
| `file` | TEXT, not null, unique | Path under `data/scans`, `2026-12-17/00001-ab12cd34.jpg` (local day, number, start of the hash). |
| `sha256` | TEXT, not null, unique | The same picture is stored once. |
| `content_type` | TEXT, not null | As sent by the client, must start with `image/`. |
| `bytes` | INTEGER, not null | |
| `original_name` | TEXT | `live.jpg` for the scanner. |
| `taken_at` | TEXT, not null | Instant of the upload. |
| `id_product` | INTEGER | Label: listing. The live scanner leaves it NULL. |
| `printing_id` | TEXT | Label: printing. NULL is unlabelled. The live scanner fills in its own best guess, and a finish, so a label is only checked by a person when `confirmed` is 1. |
| `finish` | TEXT | Label: `nonfoil`, `foil`, `etched`. |
| `sleeve` | TEXT | `none`, `single`, `double`. |
| `lighting` | TEXT | Free text, up to 64 characters. |
| `notes` | TEXT | Up to 1,000 characters. |
| `source` | TEXT, not null, default `photo` | `photo` or `live`. |
| `guide` | TEXT | The on-screen frame as `x,y,w,h`, fractions of the picture. |
| `guess_printing_id` | TEXT | What recognition said. NULL is no answer. |
| `guess_inliers` | INTEGER | Its score. |
| `guess_ms` | INTEGER | Time it took. |
| `confirmed` | INTEGER, not null, default 0 | 1 when the user accepted or fixed the label. |
| `import_state` | TEXT | NULL never on the list, `pending`, `added` or `skipped`. |
| `collection_item_id` | INTEGER | The copy made from it. No foreign key, and nothing reads it. After a restore it can point to the wrong row. |
| `session_id` | INTEGER, FK `scan_session` | NULL when scanned before sessions existed, or when the session was deleted. |

Indexes: `idx_scan_photo_printing`, `idx_scan_photo_import` (the list of waiting cards) and `idx_scan_photo_session`.

There are no foreign keys to cards, because a label must survive a re-link and a Scryfall refresh (V15).

## Views

### owned_item

```sql
CREATE VIEW owned_item AS
SELECT ci.*
FROM collection_item ci
WHERE ci.source_order_line IS NULL
   OR NOT EXISTS (SELECT 1 FROM order_line l JOIN purchase_order o ON o.order_id = l.order_id
                  WHERE l.id = ci.source_order_line AND o.status IS NOT NULL);
```

The collection as the user owns it: every copy, except those from an order marked refunded or not received. The rows are not deleted, so removing the mark brings them back unchanged.

Rule: read `owned_item`, write `collection_item`. The code that reads `collection_item` directly wants marked orders included: building `product` and hiding (`Products`, `Visibility`), the link fingerprint, the scanner's index order, the backup, and the order pages, which show how many copies came from an order even when it is marked.

### product_price

```sql
CREATE VIEW product_price AS
SELECT pp.id_product, pp.guide_date,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.low END   AS low,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.trend END AS trend,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.avg END   AS avg,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.avg1 END  AS avg1,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.avg7 END  AS avg7,
       CASE WHEN p.foil_only = 1 THEN NULL ELSE pp.avg30 END AS avg30,
       pp.low_foil, pp.trend_foil, pp.avg_foil, pp.avg1_foil, pp.avg7_foil, pp.avg30_foil,
       CASE WHEN p.foil_only = 1 THEN NULL
            WHEN pp.low > 10 * pp.trend THEN pp.trend
            ELSE MAX(pp.trend, COALESCE(pp.low, pp.trend)) END                 AS value,
       CASE WHEN pp.low_foil > 10 * pp.trend_foil THEN pp.trend_foil
            ELSE MAX(pp.trend_foil, COALESCE(pp.low_foil, pp.trend_foil)) END  AS value_foil
FROM price_point pp JOIN product p ON p.id_product = pp.id_product;
```

It does two things.

1. **Foil-only rule.** Cardmarket gives non-foil numbers even for printings that exist only in foil. The view removes them.
2. **Value per finish.** The higher of trend and low, because trend lags behind a spike. No trend means no value. A low of more than 10 times the trend is ignored.

| trend | low | value |
|---|---|---|
| 400 | 500 | 500 |
| 400 | 4000 (exactly 10 times) | 4000 |
| 400 | 4001 | 400 |
| 400 | NULL | 400 |
| NULL | 900 | NULL |

Two things to keep in mind when moving this to another database:

- `MAX` with two arguments is SQLite's scalar function and gives NULL when either side is NULL. The `COALESCE` is there for that. Elsewhere it is often `GREATEST`, which may treat NULL differently.
- The inner join drops prices of products that are not in `product`. The rows stay in `price_point`.

The view changes past values too: if a listing becomes foil-only after a re-link, its whole history does. Which finish's value a copy uses is not in the view, but in `Valuation.copyValue`: its own finish, else the other one.

`CollectionRepository.valueHistory` uses `CROSS JOIN` to force SQLite to start from the owned cards. Without it the query read all price rows and took about 35 seconds (code comment).

## app_state

A key and value table: `key` TEXT primary key, `value` TEXT not null. Read and written through `shared/AppState`; `LinkFingerprint` also reads one key in SQL.

| Key | Value | Written by | Purpose |
|---|---|---|---|
| `scryfall.syncedAt` | Instant | `ScryfallSync` | Last import of card data. Older than 7 days (`scryfall-max-age-days`) means stale. Part of the search index stamp. |
| `scryfall.schema` | `10` | `ScryfallSync` | Version of the mapper. When it differs, the file on disk is read again at startup. |
| `scryfall.contentHash` | hex number, `/`, row count | `ScryfallSync` | Sum of row hashes over the first 29 columns, independent of order. Decides whether a download needs a re-link. |
| `scryfall.tags.syncedAt` | Instant | `ScryfallTags` | Last tag download. |
| `scryfall.tags.list` | 16 hex characters | `ScryfallTags` | Hash of `card-tags.txt`. A change downloads the tags again. |
| `linker.fingerprint` | 64 hex characters | `CardLinker` | Hash of everything the links are made from, including rule files and compiled classes. |
| `search.index` | `3;<fingerprint>;<syncedAt>` | `SearchIndex` | What `card_search` was built from. |
| `current_price.stamp` | `product_price.value(V26);days=30;<latest>;<previous>` | `CurrentPrices` | Which dates and formula `current_price` holds. |
| `scan.index.enabled` | `true` or `false` | `IndexBuilder` | Whether the scanner's index build continues after a restart. |
| `sync.remoteUrl` | repository address | `SyncService` | Backup target. |
| `sync.lastSyncedHash` | 64 hex characters | `SyncService` | Hash of the last pushed snapshot. |
| `sync.lastSyncAt` | Instant | `SyncService` | |
| `sync.lastError`, `sync.lastErrorAt` | text, Instant | `SyncService` | After an error, automatic backup waits 10 minutes. |
| `sync.awaitingChoice` | `true` or `false` | `SyncService` | The repository already had a backup and the user must choose. |

The `sync.*` keys are cleared by storing an empty string, not by deleting the row. A reader must treat `''` as missing. No setting is part of the backup.

## Migrations

"Data" says whether the migration changed or added rows.

| V | What it did | Data |
|---|---|---|
| 1 | First schema. | no |
| 2 | Prices of 0 are missing prices. | **yes**: 0 to NULL in `price_point` |
| 3 | `layout`, `digital`, `border_color`; `product.hidden`. | **yes**: deletes `scryfall.syncedAt` to force a download |
| 4 | Order status columns, view `owned_item`. | no |
| 5 | `link_method`, `link_note`, `id_expansion`; `cm_expansion`, `link_override`. | no |
| 6 | `product.finishes`, first `product_price` view. | no |
| 7 | `product.foil_only`, simpler view. The first one took seconds to minutes in some joins. | **yes**: fills the flag |
| 8 | `product.link_certain`. | **yes**: fills the flag |
| 9 | `current_price`. | no |
| 10 | `printing_id`, `finish`. | no |
| 11 | `match_name`, `kind` and other name columns. | no |
| 12 | Index on `product.scryfall_id`. | no |
| 13 | `promo_types`, `foil_treatment`. | no |
| 14 | `card_back_id`, `product.image_back`. | no |
| 15 | `scan_photo`. | no |
| 16 | Live scanner columns. | no |
| 17 | Value columns in `current_price`. | no |
| 18 | The value moves into the view. | no |
| 19 | `price_evidence`. | **yes**: filled from `price_point` |
| 20 | `import_state`, `collection_item_id`. | no |
| 21 | `cmc`, `colors`. | no |
| 22 | `card_tag`. | no |
| 23 | `game_changer`, `legalities`. | no |
| 24 | `color_identity`. | no |
| 25 | `card_search`. | no |
| 26 | View: ignore a low above 10 times the trend. | no |
| 27 | `deck`, `deck_card`, index on set and number. | no |
| 28 | Pins two Forests from Fourth Edition Foreign Black Border. | **yes**: two rows in `link_override`, in every database |
| 29 | `scan_session`, `scan_photo.session_id`. | no |
| 30 | `flavor_name`. | no |
| 31 | Index on `card_search.oracle_id`. | no |
| 32 | `card_search.card_rank`. | no |
| 33 | Condition and date required. | **yes**: missing ones become `EX` and the local day of `added_at` |
| 34 | `scryfall_card.stats`. | no |
| 35 | `product.artist`, `scryfall_card.image_jpeg` and `image_back_jpeg`. | no |

New columns in `scryfall_card` are not filled by the migration. The code raises `ScryfallSync.SCHEMA`, and the file on disk is read again at the next start.

## Redundant and copied data

| What | Copy of | Why |
|---|---|---|
| `product` card columns | `scryfall_card` | Lists need no join, and a listing's data can differ from the borrowed printing. |
| `card_search` | `product` and `scryfall_card` | Search speed. |
| `current_price` | `product_price` for two dates | List speed. |
| `price_evidence` | `price_point` | Stable, small input for linking. |
| `product.foil_only`, `link_certain` | `finishes`, `link_method` | A flag is a direct lookup (V7). |
| `product.match_type` | roughly `link_method` | Older; still sent by the API. |
| `scan_photo` columns | also in `labels.jsonl` | Scripts can read the folder without the app. |
| `order_line` name, set, number | card data | They are the source as imported, and feed linking. |
| `idx_deck_card_deck` | start of the unique index on `deck_card` | No reason recorded. |

Unused at present: `cm_product.id_metacard` and `date_added`, `scan_photo.collection_item_id`, and the indexes on `cm_product` and `product.name`.

## Where it is in the code

- `backend/src/main/resources/db/migration/`: the 35 SQL files.
- `config/DatabaseConfig`: connection settings.
- `shared/AppState`: the settings table.
- `ingest/SourceFileRepository`, `ingest/IngestService`: imported files and the duplicate check.
- `catalog/ProductCatalogImporter`, `catalog/ScryfallSync`, `catalog/ScryfallCardMapper`, `catalog/ScryfallTags`: downloaded card data.
- `catalog/CardLinker`, `catalog/linking/*`, `catalog/LinkMethod`, `catalog/LinkFingerprint`: `product` and `cm_expansion`.
- `catalog/SearchIndex`: `card_search`.
- `prices/PriceRepository`, `prices/CurrentPrices`, `prices/PriceDates`, `prices/Valuation`: prices.
- `orders/OrderRepository`, `collection/CollectionRepository`, `decks/DeckRepository`: user data.
- `scans/ScanRepository`, `scans/ScanImport`, `scans/ScanSessions`: scan data.
- `sync/UserDataSnapshot`: which user data is exported, and how it is put back.

## Tests that pin this behaviour

- `EndToEndTest`: `importsOrdersAndDeduplicates`, `importsPriceGuidesOncePerDay`, `importsCatalogAndScryfallAndLinks`, `addsOrderCardsToCollectionOnlyOnce`, `cardValueIsTheHigherOfTrendAndLow`, `foilOnlyPrintingsShowNoNonFoilPrice`, `refundedOrdersLeaveTheCollectionUntilUnmarked`, `pinnedPrintingsOverrideTheLinkerAndAreBackedUp`, `startupSkipsTheRebuildWhenNothingChanged`, `onlyNewCardDataMakesTheLinksStale`, `backupSnapshotRestoresExactly`.
- `MarketTest.datesPricesAndMovers`: comparison dates, value and `current_price`.
- `PriceGuideReaderTest.readsHeaderAndRowsInCents`: cents and missing prices.
- `ValuationTest`: which finish's value a copy uses, in Java and in SQL.
- `ScryfallCardMapperTest`: faces, reversible cards, Duel Commander, `flavor_name`, `stats`.
- `OrderCsvParserTest.neverKeepsSellerAddress`.
- `ApiAnswersTest.collectionItems`: default condition and date.
- `ScanApiTest.photosRoundTrip`, `ScanSessionsTest.scansJoinTheOpenSessionUntilItEnds`.

Every `AppTest` runs all migrations on an empty database. No test runs the migrations that change data on old data.
