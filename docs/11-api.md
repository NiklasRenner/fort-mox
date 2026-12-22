# HTTP API

This page lists every endpoint of the backend: input, output, errors, side effects and which part of the interface uses it. The interface has no other way to the data.

What a rebuild must not get wrong:

- **There is no login.** Anyone who can reach the port can read, change, delete, restore or replace everything.
- **Money is whole euro cents.** The interface only formats it and never works out a value.
- **Three kinds of card id are in use**, and each endpoint takes a particular one.
- **Error answers have two shapes**, and with one of them the message never reaches the user.
- **Null and missing differ.** `PUT` replaces what it covers, so a field left out is cleared or reset. `PATCH` keeps it.

## General rules

### Address and access

The backend listens on port 8080 (`application.yml`). No bind address is set, so it accepts connections on every network interface unless a firewall stops them. All paths start with `/api`.

In daily use a browser talks to Vite's development server, on http port 5173 or https port 5174. Vite forwards `/api` to `localhost:8080`. The phone uses the same path.

`WebConfig` allows browser pages from `http://localhost:5173` and `http://127.0.0.1:5173` to call the backend directly, with GET, POST, PUT, PATCH and DELETE. Vite removes the `Origin` header before forwarding, because otherwise uploads from the phone would be refused (`vite.config.ts`). So the check does not protect calls that go through Vite. There are no tokens, cookies, CSRF protection or rate limits.

### Ids

| Id | Looks like | Used for |
|---|---|---|
| Cardmarket product id, `idProduct` | `5001` | Card pages, search results, prices, orders, collection. A listing. |
| Scryfall printing id: `scryfallId`, `printingId`, or `id` of a printing | UUID | Decks, scans, pins, link candidates. |
| Oracle id, `oracleId` | UUID | The card across all printings: `/api/decks/printings/{oracleId}`. |
| Row ids: item, deck, deck card, scan, session, source file | `12` | One table each. Item and deck card ids can change, see the data model. |
| Order id | text | Cardmarket's order number. |
| Import job id | UUID | Held in memory only, gone after a restart. |

`idProduct` and `scryfallId` are both accepted by "add card to deck". `ownedPrintings` on the card page has printing ids as keys, or `product:<idProduct>` for a listing that is not a known printing.

### JSON

- Names are camelCase. Fields without a value are sent as `null`, with three exceptions: `CardDetail.details` is `{}` when there is no Scryfall card, backup results leave out `version` when nothing changed, and error bodies.
- Instants are UTC (`2026-12-18T13:40:00Z`). Dates are `yyyy-MM-dd`. `purchasedAt` is local time without a zone and may lack seconds.
- Enumerations are their upper case names.
- In the tables below, `?` after a type means it can be null. `long` and `int` are whole numbers.

### Paging

Only search and the scan list have `offset`. All other lists come whole or are cut at a limit. Search returns the total in `count`.

### Errors

| Case | Status | Body |
|---|---|---|
| Search text that cannot be read; bad input to `/api/card-data`, `/api/cards/{id}/link`, `/api/cards/{id}/candidates`, `/api/backup` | 400 | `{"message": "..."}` |
| Any other failure under `/api/backup`, also broken JSON or a wrong parameter type | 500 | `{"message": "Sync failed: ..."}` |
| Refused by a controller with `ResponseStatusException` (decks, scans, ingest, card page, collection) | 400, 404 or 413 | Spring Boot's own error body: `timestamp`, `status`, `error`, `path` |
| `/api/orders/{id}` unknown, scan to delete unknown | 404 | empty |
| `/api/image` | 400, 502, 503 | empty |
| Elsewhere: wrong type, unknown enum value, broken JSON, failed validation | 400 | Spring Boot's own |
| Upload over the size limit | 413 | Spring Boot's own |
| Anything unexpected | 500 | Spring Boot's own |

The third row matters. The code gives a reason, such as `No such deck`, and a comment in `ApiAnswersTest` says that Spring's answer carries it. Spring Boot leaves the message out unless `include-message` is configured, and `application.yml` does not configure it. The interface would then show `400 Bad Request`. The tests check the reason inside the server, not the body. This has not been confirmed on a running app.

`frontend/src/api/client.ts` shows `message`, else `detail`, else the status and its text. Without a message, 413 becomes "Upload too large for one request". A 503 always becomes "Can't reach the backend". The deck export only ever shows the status and its text.

### How the client waits

`client.ts` retries every call, whatever its method, while the backend cannot be reached (no connection, 502 or 504). It waits 0.5, 1, 2, 3 and then 5 seconds between tries, and gives up after 180 seconds with "Can't reach the backend". 503 is not retried, and neither is a call that was cancelled or ran into its own time limit. It assumes that a call that got no answer never arrived. A probe (`/live/probe`) is dropped after 4 seconds and a scan (`/live`) after 12.

Note that `/api/image` answers 502 when Scryfall cannot be reached. Images are loaded by the browser itself, so that does not start the retry.

### Uploads

| Limit | Value | Where |
|---|---|---|
| One file | 500 MB | `application.yml` |
| One request | 2 GB | `application.yml` |
| Parts in a request | 500 | `application.yml` |
| Files per request from the interface | 20, or about 150 MB | `api.uploadAll` |
| Phone log | 200,000 characters | `ScanController.phoneLog` |

### Caching

| Answer | `Cache-Control` |
|---|---|
| `/api/image` | `max-age=31536000, public, immutable` |
| `/api/scans/{id}/image` | `max-age=31536000, private, immutable` |
| everything else | none set by the app |

Scryfall puts a version stamp in its picture URLs, so a new picture is a new address. For scan photos the interface adds `?v=` and the first 8 characters of the hash, because a photo id can be used again.

## Shared shapes

**CardSummary** is used in almost every list.

| Field | Type | Meaning |
|---|---|---|
| `idProduct` | int | |
| `name` | text | |
| `setName`, `setCode`, `collectorNumber`, `rarity`, `releasedAt`, `oracleId` | text? | |
| `matchType` | text | `EXACT`, `NAME`, `NONE` |
| `imageNormal`, `imageArtCrop`, `imageBack` | text? | Scryfall URLs |
| `artist` | text? | Who drew the art shown |
| `trend`, `trendFoil`, `low`, `lowFoil`, `avg7`, `avg7Foil` | long? | Cents, latest guide |
| `trendPrev`, `trendFoilPrev` | long? | Cents, about 30 days earlier |
| `value`, `valueFoil`, `valuePrev`, `valueFoilPrev` | long? | Value per finish, now and about 30 days earlier |
| `linkMethod` | `LinkMethod` | |
| `linkCertain` | boolean | |
| `linkNote`, `printingId` | text? | |
| `finish` | text? | `nonfoil`, `foil`, `etched` or a special foil code; null means every finish |
| `foilTreatment` | text? | |

**OrderLine** (`OrderRepository.LineView`): `id` long, `orderId`, `lineNo` int, `idProduct` int, `quantity` int, `name`, `expansion`?, `collectorNumber`?, `rarity`?, `condition`?, `language`?, `foil` boolean, `unitPriceCents` long, `kind` (`SINGLE`, `OTHER`), `collectionStatus`? (`ADDED`, `DECLINED`), `purchasedAt`, `orderStatus`? (`REFUNDED`, `NOT_RECEIVED`), `inCollection` int. Signed and altered are stored but not sent.

**CollectionItem** (`CollectionRepository.Item`): `id` long, `idProduct` int, `quantity` int, `foil` boolean, `condition`, `language`?, `unitPriceCents` long?, `acquiredOn`, `sourceOrderLine` long?, `note`?, `addedAt`.

**ScanPhoto** (`ScanRepository.Photo`): `id` long, `file`, `sha256`, `contentType`, `bytes` long, `originalName`?, `takenAt`, `idProduct` int?, `printingId`?, `finish`?, `sleeve`?, `lighting`?, `notes`?, `name`?, `setCode`?, `setName`?, `collectorNumber`?, `imageNormal`?, `source` (`photo`, `live`), `guide`?, `guessPrintingId`?, `guessInliers` int?, `guessMs` int?, `confirmed` boolean, `importState`? (`pending`, `added`, `skipped`), `finishes`?, `sessionId` long?. The card fields come from the labelled printing.

## Cards and market

### GET /api/cards/search

| Parameter | Default | Notes |
|---|---|---|
| `q` | empty | Search language of `CardQuery`; empty finds everything |
| `unique` | `true` | One row per card; `false` is one per printing |
| `sort` | `NAME` | `NAME`, `PRICE_DESC`, `PRICE_ASC`, `NEWEST`, `SET` |
| `limit` | 60 | At most 200, silently. A negative value is not caught. With 0 there are no rows and `count` is 0 too, unless `offset` is above 0. |
| `offset` | 0 | Below 0 becomes 0 |

Answer: `{cards: CardSummary[], count: int}`. 400 with a message when `q` cannot be read. Price sorts leave out cards without a price, also from `count`.

Used by `api.search`: Cards page (all cards), the scan card picker (24 printings), adding a card to a deck (8 cards). The interface never sends `offset`. The Cards page asks for 60, 120, 180 and 240 rows from the start, so the limit of 200 ends the list there.

### GET /api/cards/owned-matches

Parameter `q`, default empty. Answer: `{ids: int[], preferred: int[]}`: product ids in the collection that match, and those in the exact printing that a `deck:` term names. Hidden and non-Magic products never match. 400 as above. Used by the Cards page (owned).

### GET /api/cards/tags

Answer: list of `{name: text, cards: int}`, every label in the order of `card-tags.txt`, 0 before the first download. Used by the syntax help (`SearchSyntax`).

### GET /api/cards/{idProduct}

404 for an unknown product. Hidden products do open. Used by the card page.

| Field | Type |
|---|---|
| `card` | CardSummary |
| `details` | object, see below; `{}` without a Scryfall card |
| `listings` | CardSummary[]: every listing of this printing, at least the card itself |
| `printings` | CardSummary[]: one listing per printing of the card, newest first |
| `purchases` | OrderLine[], oldest first |
| `owned` | CollectionItem[] of this listing |
| `tags` | text[] |
| `ownedPrintings` | object: printing key to number of copies |

`details` holds columns of the Scryfall row: `manaCost`, `typeLine`, `oracleText`, `flavorText`, `flavorName`, `stats`, `artist`, `imageLarge`, `imageBack`, `finishes`, `frameEffects`, `promo` (0 or 1), `fullArt` (0 or 1), `scryfallUri`, `cardmarketUri`, `setName`, `collectorNumber`, `legalities` (JSON **as text**), `gameChanger` (0 or 1), `cardBack` (picture URL for single-faced cards). Each can be null.

### GET /api/cards/{idProduct}/history

| Parameter | Default | Notes |
|---|---|---|
| `days` | 0 | 0 or less means everything; else days before the latest guide |
| `fill` | `true` | Fill missing days with a straight line between known days |

Answer: oldest first, `{date, estimated: boolean, low, trend, avg, avg1, avg7, avg30, lowFoil, trendFoil, avgFoil, avg1Foil, avg7Foil, avg30Foil}`, prices `long?`. These are Cardmarket's numbers with the foil-only rule applied, not the value. An unknown product gives an empty list. Used by the card page's chart, which never sends `fill`.

### GET /api/market/movers

| Parameter | Default | Notes |
|---|---|---|
| `minCents` | 100 | The value must be at least this on both days |
| `era` | `ALL` | `ALL`, `MODERN` (from 2003-07-28), `PRE_MODERN` |
| `foil` | `false` | Measures the foil value |
| `limit` | 24 | Per list. No maximum, and a negative value is not caught. |

Answer: `{from, to, risers: Mover[], fallers: Mover[]}` with `Mover` = `{card: CardSummary, foil, fromCents: long, toCents: long, changePct: number}`. `from` is the guide about 7 days before `to`. Both are empty text without price guides. When fewer cards qualify, one card can be in both lists, since they are the two ends of one ranking. Used by the Market page.

## Card data (linking)

### GET /api/card-data

Answer `{methods, expansions}`. Used by the Card data page.

- `methods`: `{method: LinkMethod, certain, products: int, owned: int}`, visible Magic products only.
- `expansions`: `{idExpansion: int, name?, anchorSetCode?, anchorSetName?, anchorMethod?, coverage: number?, products, exact, manual, sameNumber, sameSet, twinSet, nameOnly, none, owned, ownedUncertain}`, all counts int. An expansion without visible products is left out. Those with the most uncertain owned products come first. `sameNumber` also counts `FREED_PRINTING`, `OTHER_LISTING`, `SPECIAL_FOIL` and `WITHDRAWN`. `products` includes hidden ones, the other counts do not, so they need not add up.

### GET /api/card-data/products

| Parameter | Default | Notes |
|---|---|---|
| `expansion` | none | Without it: owned cards that are not certain |
| `uncertain` | `true` | Only uncertain links. Ignored without `expansion`. |

Answer: CardSummary[], by name, cut at 1,000 without saying so. Used by the Card data page.

### GET /api/cards/{id}/candidates

Scryfall printings a listing can be pinned to, matched by front face name. Answer: at most 300 of `{id, name, setName, setCode, collectorNumber, releasedAt?, imageNormal?, promo: boolean, borderColor?, cardmarketId: int?}`, oldest first. 400 "No such card". Used by the printing picker on the card page.

### PUT /api/cards/{id}/link

Body `{scryfallId, note?}`. Answer 204. Pins the listing to that printing and rebuilds **all** links before answering, which takes 10 to 15 seconds according to the decision notes, and waits for running imports first. 400 "Unknown Scryfall card". The product id is not checked. A null `scryfallId` removes the pin. Used by the printing picker.

### DELETE /api/cards/{id}/link

Removes the pin and rebuilds. 204, also when there was no pin. Used by the note about the card's identity (`IdentityNote`).

## Collection

### GET /api/collection

One entry per owned Cardmarket listing and finish (foil or not), highest value first; no value sorts as 0. Used by Home and the Cards page. Entry:

`{card: CardSummary, foil, quantity: int, unitValueCents: long?, valueCents: long?, paidCents: long, pricedQuantity: int, unitValuePrevCents: long?, itemIds: long[], copies: [{id, quantity, unitPriceCents: long?, acquiredOn, addedAt}]}`

`paidCents` and `pricedQuantity` only count copies with a known price. Hidden products, and items whose product is not in `product`, are left out.

### GET /api/collection/summary

`{cards: int, uniquePrintings: int, valueCents, paidCents, pricedValueCents, valuePrevCents, priceDate, previousPriceDate}`, amounts long. `uniquePrintings` is the number of entries above, so a printing owned in foil and non-foil counts twice. Gain is `pricedValueCents - paidCents`, over copies that have both a price paid and a value today. For a copy without a value on the earlier day, today's value is used, with the effect that it shows no change. The dates are empty text without price guides. Used by Home.

### GET /api/collection/value-history

List of `{date, valueCents: long, estimated: boolean}`. Today's collection valued on every past day, not what was owned then. A copy without a price on a day counts as 0. Used by Home's chart.

### GET /api/collection/pending

Parameter `sourceFileIds`, comma separated; none means all files. Answer `{lines: int, cards: int, preview: [{id, idProduct, name, expansion?, quantity, foil, unitPriceCents, purchasedAt}]}`. The preview has at most 60 lines. Pending means: a visible single Magic card, not decided, from an order that is not marked. Used by the Import page.

### POST /api/collection/pending/accept and /decline

Body `{sourceFileIds?: long[]}` or none. Missing or empty means **every** pending line. Accept answers `{added: int}` and makes one collection row per line. Decline answers `{declined: int}` and marks the lines. Nothing in the API undoes a decline. Used by the Import page.

### POST /api/collection/items

Body `{idProduct, quantity, foil, condition?, language?, unitPriceCents?, acquiredOn?, note?}`. 201 with `{id: long}`. `quantity` must be 1 or more, else 400. Without a condition or date: EX and today. Product, condition and date are not checked. Used by the card page, which sends no language or note.

### PUT /api/collection/items/{id}

Body `{quantity, condition?, note?}`. 200 without a body, 404 when unknown, 400 for a quantity under 1. A blank condition keeps the old one. A missing `note` **clears** the note. Finish, price, date and language cannot be changed. Used by the card page.

### DELETE /api/collection/items/{id}

204 or 404. The order line it came from stays `ADDED`, so it is not offered again. Used by the card page.

## Orders

| Call | Answer | Used by |
|---|---|---|
| GET `/api/orders` | OrderSummary[], newest first, all of them | Orders page |
| GET `/api/orders/{orderId}` | `{order: OrderSummary, lines: OrderLine[]}`, or 404 | Order page |
| PUT `/api/orders/{orderId}/status` | same as above, or 404 | Order page |
| GET `/api/orders/{orderId}/lines` | OrderLine[]; an empty list for an unknown order | **never called** |

`OrderSummary`: `orderId`, `purchasedAt`, `sellerUsername`?, `sellerCountry`?, `articleCount` int, `merchandiseCents`, `shippingCents`, `feeCents`, `totalCents` long, `sourceFile`, `status`?, `statusNote`?, `statusAt`?, `collectionCards` int.

The status body is `{status: "REFUNDED" | "NOT_RECEIVED" | null, note?}`. Marking takes the order's cards out of the owned collection. Null brings them back and clears note and time. A blank note becomes null. An unknown status gives 400.

## Decks

| Call | Body | Answer | Used by |
|---|---|---|---|
| GET `/api/decks` | | DeckView[], last changed first, with all cards | Decks page, scan deck options |
| GET `/api/decks/{id}` | | DeckView, 404 | Deck page |
| POST `/api/decks` | `{name?, format?, description?}` | 201 `{id}` | Decks page |
| PUT `/api/decks/{id}` | `{name, format, description}` | 200 without body, 404 | Deck header |
| DELETE `/api/decks/{id}` | | 204, 404 | Deck actions |
| POST `/api/decks/import` | `{name?, format?, text}` | 200, Report | Deck import page |
| POST `/api/decks/{id}/import` | `{text, replace?}` | Report, 404 | Deck tools |
| GET `/api/decks/{id}/export` | | `text/plain`, Moxfield's format, 404 | Deck tools |
| POST `/api/decks/{id}/cards` | `{scryfallId? or idProduct?, finish?, board?, quantity?}` | 201 `{id}`, 404 | Add card |
| PATCH `/api/decks/{id}/cards/{cardId}` | `{quantity?, board?, scryfallId?, finish?}` | 200 without body, 404 | `useDeck` |
| DELETE `/api/decks/{id}/cards/{cardId}` | | 204, 404 | **never called** |
| GET `/api/decks/printings/{oracleId}` | | Printing[], paper only, newest first | Card inspector |

Rules:

- A blank name becomes `Untitled deck`. A blank format becomes `commander`, also on PUT, so leaving it out there changes the format. `EDH`, `dc`, `std` and similar are accepted. Unknown formats give 400.
- PUT replaces the description too: null clears it.
- Adding: board defaults to `main`, quantity to 1 (lower values become 1). Without a finish it takes the listing's own, else the printing's first. Adding a card that is already there raises its quantity and returns the same row.
- When both ids are sent, `scryfallId` wins. A listing without a Scryfall printing is refused with 400.
- With `idProduct` the listing's `finish` may be a special foil code such as `surgefoil`. Decks only accept `nonfoil`, `foil` and `etched`, so that call is refused with 400.
- PATCH: null or missing keeps the value, quantity 0 or less removes the row. This is how the interface removes cards. Changing board, printing or finish makes a new row with a **new id**, and joins a row that is already there. Nothing is returned, so the client must load the deck again.
- `replace` empties the deck first, in the same transaction as the import.

**DeckView** is `{deck, summary, cards}`.

- `deck`: `id`, `name`, `format`, `description`?, `createdAt`, `updatedAt`.
- `summary`: `cards` int (commander and main), `maybe` int, `valueCents` long, `ownedCards` int, `missingValueCents` long, `colorIdentity`? (null without a commander), `gameChangers` int, `commanderArt`?, `commanderArtist`?, `commanders` text[].
- `cards`, by board and then name: `id`, `board`, `quantity`, `finish`, `scryfallId`, `oracleId`?, `name`, `setCode`?, `setName`?, `collectorNumber`?, `manaCost`?, `typeLine`?, `cmc` number?, `colorIdentity`?, `finishes` text[], `imageNormal`?, `imageArtCrop`?, `imageBack`?, `artist`?, `gameChanger`, `canBeCommander`, `idProduct` int?, `unitValueCents` long?, `owned` int, `ownedPrinting` int, `legal` boolean?, `bannedAsCommander`, `outsideIdentity`, `tooMany`.

**Report**: `{deckId, cards: int, problems: Line[], notes: Line[]}` with `Line` = `{lineNo: int, raw, message}`. Problems were left out, notes were added differently from what was written.

**Printing**: `id`, `oracleId`, `name`, `setCode`, `setName`, `collectorNumber`, `releasedAt`?, `manaCost`?, `typeLine`?, `oracleText`?, `cmc`?, `colorIdentity`?, `finishes`? (one text, comma separated), `imageNormal`?, `imageArtCrop`?, `imageBack`?, `artist`?, `legalities`?, `gameChanger`.

## Images

### GET /api/image

Parameter `url`, required: an `https` address without a port on `cards.scryfall.io`, `svgs.scryfall.io` or `backs.scryfall.io`. Anything else is 400, so it cannot be used to fetch other sites. The first request downloads the picture into `data/images`; later ones read the file. The type follows the extension: `.png`, `.svg`, otherwise JPEG. 502 when the download fails. Used for all card art and mana symbols through `cachedImage`.

## Import and status

### POST /api/ingest/upload

Multipart: `files` (one or more) and optional `jobId`. Answers a job at once; the work happens in the background, one file at a time. With `jobId` the files join that job. 404 for an unknown job. Used by the Import page.

**Job**: `{id, startedAt, total: int, processed: int, current?, done: boolean, results: [{fileName, kind, status, message, sourceFileId: long?, newRecords: int, duplicateRecords: int}]}`

- `kind`: `ORDER_CSV`, `PRICE_GUIDE`, `PRODUCT_CATALOG`, `UNKNOWN`.
- `status`: `IMPORTED`, `PARTLY_DUPLICATE`, `DUPLICATE`, `SKIPPED` (unknown type), `FAILED`.
- A bad file does not give an HTTP error. It is a result with `FAILED` and a message.
- `done` can go back to false when more files join.

### POST /api/ingest/scan

Body `{path?}` or none. Imports every file in that folder **on the PC running the backend**, with subfolders, sorted by path; without a path, the inbox. The files stay where they are. For the inbox this includes its `processed` subfolder, whose files then come back as duplicates. Answers a Job, or 400 when it is not a folder. Any folder the backend can read is accepted. Used by the Import page.

### Other

| Call | Answer | Used by |
|---|---|---|
| GET `/api/ingest/jobs/{id}` | Job, 404 | Import page, every 700 ms until done |
| GET `/api/ingest/files?limit=100` | `{id, sha256, fileName, kind, sizeBytes, importedAt, summary?}[]`, newest first. No maximum. | Import page, always 100 |
| GET `/api/ingest/config` | `{inboxDir}`, a full path on the PC | Import page |
| GET `/api/status` | see below | Banner every 15 s (3 s while busy), Import page every 5 s |
| GET `/api/prices/dates` | text[], all guide days, oldest first | **never called** |
| POST `/api/sync/{what}` | the `sync` object below | Import page |

**Status**: `{products, cardmarketProducts, scryfallCards, orders, orderLines, collectionCards, prices: {snapshots, first?, last?}, sync: {autoDownload, running, lastMessage, scryfallSyncedAt?, tagsSyncedAt?}, busy: text[]}`. `products` counts visible Magic products. `busy` lists running background work, oldest first.

`POST /api/sync/prices` downloads today's price guide. `POST /api/sync/catalog` downloads the product list and the Scryfall cards, not the tags. Both answer 200 at once. An unknown word also answers 200 and does nothing. A failed download is not reported anywhere: only the scheduled download writes failures to `lastMessage`. `running` is true only during a catalog refresh.

## Backup

All errors come as `{"message": ...}`. Used by the Backup page.

| Call | Does | Answer |
|---|---|---|
| GET `/api/backup/status` | Exports and hashes all user data to see whether something changed (not before the first connect). The page asks every 15 s. | Status |
| POST `/api/backup/key?replace=false` | Makes a deploy key if there is none, or a new one with `replace=true` | Status |
| POST `/api/backup/connect` | Body `{url}`. Tests the key, then makes a first backup, or sets `awaitingChoice` when the repository already has one | Status |
| POST `/api/backup/disconnect` | Forgets the address. Key and repository stay. | Status |
| POST `/api/backup/sync` | Commits and pushes when changed | Result |
| GET `/api/backup/history?limit=100` | Versions, newest first, at most 500 | `{id, message, time}[]` |
| POST `/api/backup/restore/{commit}` | **Replaces all orders, collection, pins and decks.** `commit` must be 40 hex characters. The current state is backed up first, except when `awaitingChoice` is set. | Result |
| POST `/api/backup/replace` | Makes this PC's data the newest version in a repository that already had a backup | Result |

**Status**: `{keyReady, publicKey?, remoteUrl?, awaitingChoice, changesPending, running, lastSyncAt?, lastError?, lastErrorAt?}`. After a disconnect `remoteUrl` and `lastSyncAt` are empty text instead of null, and `changesPending` is true.

**Result**: `{changed: false}` or `{changed: true, version: {id, message, time}}`.

## Scanner

### Photos

| Call | Notes | Used by |
|---|---|---|
| GET `/api/scans?limit=30&offset=0` | `limit` is kept between 1 and 200. `{total, labelled, folder, recent: ScanPhoto[]}`; `folder` is a full path on the PC | Scanner settings (sends 0, gets 1) |
| POST `/api/scans` | Multipart `file`, optional `idProduct`, `printingId`, `finish`, `sleeve`, `lighting`, `notes`. `{photo, duplicate}`. 400 when not an image or a tag is unknown | **never called**; from the former Scan page upload |
| PUT `/api/scans/{id}` | Body: the same tags plus `confirmed?`. **Replaces all tags**; `confirmed` only when sent. ScanPhoto, 404 | Scan list |
| DELETE `/api/scans/{id}` | Deletes row and picture. 204, 404 | **never called** |
| GET `/api/scans/{id}/image` | The picture, with the content type given at upload. 404 | Scan list |
| GET `/api/scans/labels.jsonl` | One JSON object per photo, `application/x-ndjson` | **never called** by the interface; for scripts |

Tags: `finish` is `nonfoil`, `foil` or `etched`; `sleeve` is `none`, `single` or `double`; text is trimmed and cut (64 characters, notes 1,000); blank means null.

### Live scanner

**POST /api/scans/live/probe**: multipart `file`, a small picture. Answers `{card: boolean, score: number}`. Stores nothing. If the model gives no answer at all, `score` is minus infinity, which JSON has no number for. Used by the camera.

**POST /api/scans/live**: multipart `file`, `guide?` (`x,y,w,h` as fractions; nonsense is ignored), `sleeve?`, `force` (default `false`; `true` skips the check for a card). Used by the live scanner page, which always sends `force=true`, because its camera has already asked the probe.

Answer `{photo: ScanPhoto?, result}` with `result` = `{verdict, best?, printings: Candidate[], others: Candidate[], indexed: int, millis: long, printingRead: boolean}`.

`Candidate` = `{card, inliers: int, similarity: number, corners: number[8]?}` and its `card` = `{id, oracleId?, name, setCode, setName, collectorNumber, imageNormal, finishes?, back: boolean, flavorName?}`. With `back` true the picture is the back face.

| `verdict` | Meaning | Saved |
|---|---|---|
| `SURE` | 100 or more matching points, or a "maybe" whose name was also read; both need a clear lead over other cards | yes |
| `MAYBE` | from 50, or from 25 with the name read and a clear lead | yes |
| `NONE` | nothing scored enough | yes |
| `NO_CARD` | no card in the frame; never with `force` | no, `photo` is null |
| `NO_INDEX` | the card index is empty; tested before looking for a card | yes, with or without a card |

Saving a frame stores the picture, puts it on the "to add" list as `pending`, joins it to the open session (starting one if needed) and gives it the best guess as an unconfirmed label. The same bytes sent again are not stored or listed twice.

**POST /api/scans/live/log**: `text/plain` body, appended to `data/scans/phone-log.txt`. 204, or 413 over 200,000 characters. Used by `lib/phoneLog.ts` with its own `fetch`, the only call outside `client.ts` besides images.

### Sessions

**Session**: `{id, name, startedAt, endedAt?, scanned: int, pending: int}`.

| Call | Notes | Used by |
|---|---|---|
| GET `/api/scans/sessions` | Newest first | Add to collection |
| GET `/api/scans/sessions/current` | Session, or 204 when none is open | Scan, live scanner |
| POST `/api/scans/sessions` | Body `{name?}`. Ends the open one and starts a new one. 200 | Scan |
| PATCH `/api/scans/sessions/{id}` | `{name?, ended?}`. Only `ended: true` does something; a session cannot be opened again. 400 for a blank name, 404 | Scan, live scanner (only to end; renaming is never used) |
| DELETE `/api/scans/sessions/{id}` | `id` may be `earlier`: scans from before sessions. `{dropped: int}`. Waiting cards become `skipped`, photos and added cards stay. 400, 404 | Session picker |

### Adding scans to the collection

| Call | Notes | Used by |
|---|---|---|
| GET `/api/scans/to-add` | All waiting scans, oldest first | Scan, live scanner, Add to collection |
| POST `/api/scans/to-add/accept` | see below | Add to collection |
| POST `/api/scans/to-add/{id}/skip` | 204, also when the id is unknown | Scan list |

An entry is `{photo: ScanPhoto, finish?, idProduct: int?, foil, owned: int, problem?, canBeCommander, anyNumber}`. `problem` is `Pick the card` or `Not sold on Cardmarket, can't be added`.

The accept body is `{add: long[], skip: long[], remove: long[], deck?: {deckId?, newName?, format?, commanders?: long[]}}`.

- `add`: one copy each in the collection. `skip`: off the list. `remove`: off the list and also not in the deck.
- With `deck`, the scans in `add` and `skip` that name a card go into that deck, also ones that could not be added to the collection.
- An id may be in only one list, else 400. An unknown deck is 400 here, not 404, and is only noticed when there is a card to put in it. A new deck is made even when no scan ends up in it. All of it is one transaction.
- Answer: `{added: int, skipped: int, notAdded: long[], deckId?, deckCards: int}`. `skipped` includes the removed ones, and `deckCards` counts scans.

### Card index

GET `/api/scans/index`, POST `/api/scans/index/start` and POST `/api/scans/index/pause` all answer `{enabled, running, phase, indexed, total, failed, etaMinutes: int?, error?}`. Start and pause are remembered over a restart. `phase` is a sentence for the user. Used by the index status box, every 5 seconds while running, else every 30.

## Endpoints the interface never calls

- GET `/api/orders/{orderId}/lines`
- GET `/api/prices/dates`
- DELETE `/api/decks/{id}/cards/{cardId}` (it sends PATCH with quantity 0)
- POST `/api/scans`
- DELETE `/api/scans/{id}`
- GET `/api/scans/labels.jsonl`

Parameters it never sends: `offset` on search and scans, `fill` on history, `limit` on imported files and backup history, `language` for a new copy, `description` when creating a deck, `uncertain=false` on card data, `note` with a pin, and `scryfallId`, `finish` or `quantity` when adding a card to a deck.

## types.ts compared with the backend

All field names that the interface reads exist in the backend. These are the differences:

| Type in `types.ts` | Difference |
|---|---|
| `CardDetails` | Fields are declared as possibly missing. The backend sends them as `null`. `setName` and `collectorNumber` are sent but not declared. |
| `DeckPrinting` | The backend also sends `manaCost`, `typeLine`, `oracleText`, `cmc`, `colorIdentity`, `imageArtCrop`, `imageBack`, `legalities`, `gameChanger`. |
| `ScanCard` | The backend also sends `back` and `flavorName`. |
| `ScanCandidate` | The comment says 60 points is sure and 30 probable. The code has 100 and 50 (`CardRecognizer.SURE`, `MAYBE`). |
| `ScanProbe` | `score` is declared a number; minus infinity cannot be sent as one. |
| `OrderSummary` | `sellerUsername` and `sellerCountry` are declared never null; the database allows null. |
| `BackupStatus` | `remoteUrl` and `lastSyncAt` can be empty text as well as null. |
| `CardDetail`, `CardTag` | Comments say `f:<tag>`. The key is `otag:`; `f:` is now for formats. |
| `CardSummary` | Matches. The comment on `finish` in the Java record leaves out the special foil codes; the one in `types.ts` is right. |

## Where it is in the code

- `web/CardController`: cards, search, history, movers.
- `web/CardDataController`: linking and pins.
- `web/CollectionController`, `web/OrderController`, `web/DeckController`, `web/ImageController`.
- `web/IngestController`, `web/StatusController`: imports, status, manual downloads.
- `web/BackupController`: backup, with its own error handling.
- `web/ScanController`: photos, scanner, sessions, list to add, card index.
- `config/WebConfig`: allowed origins. `application.yml`: port and upload limits.
- `frontend/src/api/client.ts`: all calls, retry and error text. `frontend/src/api/types.ts`: shapes.
- `frontend/src/lib/images.ts`, `frontend/src/lib/phoneLog.ts`: the two calls made elsewhere.
- `frontend/vite.config.ts`: the proxy.

## Tests that pin this behaviour

- `ApiAnswersTest`: `cardsAndSearch`, `cardData`, `ordersAndTheirLines`, `collectionItems`, `decks`, `images`, `statusOfTheData`. Status codes and messages for wrong input.
- `EndToEndTest`: search, card page, collection, movers, decks and orders on test data.
- `IngestApiTest`: `uploadsAreImportedInOneJobEvenWhenSentInParts`, `importsAFolderAndLeavesItsFilesWhereTheyAre`, `inboxFilesAreImportedAndMovedAside`.
- `BackupApiTest.backsUpAndRestores`: the backup endpoints against a real SSH git server.
- `ScanApiTest`: `photosRoundTrip`, `rejectsWhatIsNotAPhoto`, `liveFrameIsKeptAndCanBeConfirmed`.
- `ScanListApiTest`: `sessions`, `addingFromTheList`, `phoneLogIsAppended`.
- `ImageCacheTest.onlyFetchesFromScryfallImageHosts`.

No test checks the access rules (allowed origins), the upload limits or the body of Spring's own error answers.
