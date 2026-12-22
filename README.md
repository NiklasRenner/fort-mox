# Fort Mox

A local app for your Magic: The Gathering cards: import your Cardmarket orders, track what your collection is
worth, and look up the price history of any card, with art and details from Scryfall.

(The app used to be called Vault. The code, folders, database file and environment variables still use that name: `mtg-vault`, `dk.renner.vault`, `data/vault.db`, `VAULT_DATA_DIR`.)

- **Home**: the collection at a glance: its value, what you paid, gain since bought, the change this month, value over
  time, and a few cards (most valuable, rising, recently bought). Every tile opens Cards sorted to match.
- **Cards**: one browser for your collection and every Magic card on Cardmarket. An *Owned / All cards* switch picks the
  scope (URL `scope=all`); the query, filters, sorts and grid/table views are the same in both. The box takes a
  Scryfall-like syntax, with Scryfall's keys where both have the idea (`t:` type, `o:` rules text (also `d:`), `mv:` mana
  value (also `m:`), `c:` colours, `i:` Commander colour identity, `s:` set (a set code finds that set only, other text the start of a word in the set's name; `s=` the exact name), `r:` rarity, `p:` value range, `y:` year,
  `is:owned`, `is:ownedcard` (any printing), `own:` copies, `deck:` cards in a deck, `otag:` what the card does, `f:`/`l:` format legality, `banned:`/`restricted:`
  (`f:duel` is Duel Commander; `restricted:duel` its cards banned as commander),
  `is:gamechanger`, `n:`/no prefix name; `!` not, `and`/`&`, `or`/`|`, parentheses), parsed by `catalog/CardQuery`;
  old `o:y`/`o:n` links still mean owned. The *Syntax* button shows it. The Filters panel edits the r: p: y: terms in
  that text (`lib/searchQuery.ts`); filters only your cards have (finish of the copy, bought between, gained/lost) are
  URL parameters shown as chips. Owned rows are collection entries (printing + finish, with paid and gain), filtered in
  the browser by the product ids `/api/cards/owned-matches` finds for the query; sorts are in `lib/cardsView.ts`.
  All cards is the backend search, which reads the narrow table card_search (`catalog/SearchIndex`, rebuilt after a
  re-link or Scryfall import), not product + scryfall_card. One request answers a page and the total count; a search
  on card fields alone picks each card's precomputed representative row (`card_rank` 1) instead of ranking every
  printing; name searches put the exact name first, then names starting with the words. Old `/search` links redirect to Cards with All cards.
- **Card page**: art (flip for double-faced cards), rules text, all printings, price chart (trend / low / 7d / 30d,
  foil and non-foil), your copies and purchase history. Every copy has
  a condition and the day you got it: EX and today unless you say otherwise, and always for scanned cards.
- **Decks**: build decks from any card (Commander by default, Duel Commander with its own ban list): grouped by type, mana curve, value of the printings
  you picked, how much of it your collection already covers (and what the rest costs), and warnings for cards outside
  the commander's colours, not legal, or doubled in a singleton deck. Paste a Moxfield export to import a deck
  (`1 Sol Ring (CMM) 703 *F*`: set + collector number keep the exact printing, `*F*` foil, `*E*` etched, the first card
  is the commander, SIDEBOARD becomes the maybeboard) and *Export* gives the same text back (`decks/DeckText`).
  Decks are stored as Scryfall printings + finish (`deck`, `deck_card`) and are part of the GitHub backup (`decks.jsonl` + `deck-cards.jsonl`, one line per card, sorted, no timestamps that move, so a
  backup commit shows only the cards that changed).
- **Market**: biggest risers and fallers in card value over the last week.
- **Import**: drop in anything. Order CSVs, price guides and product lists are recognised by content, and nothing
  is imported twice.

How the whole system works, page by page, with the reasons and the known issues, is in [docs/](docs/README.md).

## Running it (Windows)

Needs a JDK 21+ and Node.js 20+.

```powershell
.\start.ps1
```

That starts the backend and the frontend in two windows and opens http://localhost:5173. Or by hand:

```powershell
cd backend;  .\gradlew.bat bootRun     # API on http://localhost:8080
cd frontend; npm install; npm run dev  # UI on http://localhost:5173
```

### On your phone (same Wi-Fi)

`npm run dev` listens on the network too (`server.host` in `frontend/vite.config.ts`). It prints a `Network:` address
such as `http://192.168.1.23:5173`: open that on the phone. The phone only talks to Vite, which forwards `/api` to the
backend on this PC, so the backend needs no change. The first time, Windows Firewall asks whether Node.js may accept
connections: allow it on **Private** networks. If you clicked it away, allow `node.exe` under Windows Security →
Firewall → Allow an app through firewall, or run once in an admin PowerShell:
`New-NetFirewallRule -DisplayName "Fort Mox dev (5173)" -Direction Inbound -Protocol TCP -LocalPort 5173 -Action Allow -Profile Private`.

**Scan** reads cards with the phone's camera, one session at a time (see below), and keeps every picture as test data
for the recognition. Photos are kept in `data\scans` with a `labels.jsonl` line per photo
(file, Scryfall printing id, name, set, collector number, finish, sleeve, light, notes, and for the live scanner what
it guessed and whether you confirmed it), also at `/api/scans/labels.jsonl`. They're not in the GitHub backup (too
big for it): copy `data\scans` to keep them.

### Live card scanner (Scan → Live scanner)

A phone browser only gives a page the live camera over **https**. Next to `http://…:5173`, `npm run dev` therefore
also serves the app on `https://<PC's LAN IP>:5174` with a self-signed certificate (made once, kept in
`frontend\.cert`). It prints the address as `Phone scanner: https://…:5174/scan/live`; add it to the phone's Home
Screen to skip typing. On the iPhone, Safari warns the first time: *Show Details → visit this website*. The PC keeps
using http://localhost:5173 with no warning. Allow port 5174 through Windows Firewall like 5173 above (Private
networks). Other ports: `VAULT_HTTPS_PORT`, and `VAULT_HTTP_PORT` for an extra http port that sends other devices on
to https (off by default).

1. The first time, press **Build index** on the Live scanner page. It fingerprints every printing's Scryfall image
   (~105k) in the background on the PC: roughly an hour or two, your own cards first, and it pauses while you scan.
   It saves as it goes, so stopping the backend is fine; it resumes on the next start and adds new printings after
   Scryfall updates. Cards not indexed yet can't be recognised. The two card models (30 MB each) and a small text reader (11 MB,
   PaddleOCR's English models) are downloaded to `data\models`,
   the index lives in `data\scan-index` (~110 MB; delete it to rebuild).
2. On **Scan**, *Start session* (give it a name, e.g. the deck) or *Continue* the open one: the scanner opens full
   screen. Hold a card inside the frame and keep still. When it sees a card it ticks and the frame flashes
   white: that's your cue for the next card, no need to wait. The card is read in the background (up to 3 at once) and
   shows up in the strip at the bottom of the viewfinder (green ring sure, gold have a look, red not recognised: scan
   it again) and in the list below, with a rising chime, two equal beeps or a low buzz. Every time the card is held still
   after the picture moved, it's read again, so a second copy of the same card (basic lands) counts. When the same
   printing comes right after itself without leaving the frame, it's marked ×2 / "Same as the one before": remove it
   if it was the same copy. The finish
   defaults to Normal. *Wrong card?* / *Which printing?* shows the other candidates and a search.
   When the picture alone isn't sure (glare on a foil, a dark room), the card's name is read too and those cards are
   checked as well; a name read clearly plus a decent picture match counts as sure. **Light** (shown when the phone's
   camera has one) turns on the flash; a hint suggests it when the card stays dark. A lens picker shows when the phone
   offers several back cameras. Session list on *Add to collection*: **Delete** drops a session's waiting cards (the
   photos stay as test data).
   The round buttons: light, take the picture now, and *More* (lens, Add scanned cards, End session). The back arrow
   leaves the session open to continue later. The card index, the phone certificate steps and the sleeve tag for the
   test data are under Settings → Scanner.
3. Every card scanned also lands on **Add to collection** (`/scan/add`), one session at a time (tick several to do
   them together; with one session, the deck option takes its name), which keeps it until you add or remove it
   there: fix card, version or finish, remove mistakes, then *Add to collection*. Each scan becomes one copy of that printing's
   Cardmarket listing in that finish (a printing Cardmarket doesn't sell can't be added). Cards you already have
   (from your orders, most likely) are asked about first, per card: skip, add only the copies beyond the ones you
   have, or add all again. Tick *Also save these as a deck* to register them as a deck in the same go (new or
   existing, commander ticked): every scan goes in, also the ones you skip for the collection.
4. Every frame with a card in it is saved to `data\scans` with the guess, the score and your final answer, so
   scanning sessions are test data.

How it recognises a card (`scans/recognition`, all in Java: ONNX Runtime + OpenCV, no Python): the part of the frame
inside the guide is turned into a 256-number fingerprint by an MTG card embedding model
([dhvazquez/mtg_card_identification_embeddings](https://huggingface.co/dhvazquez/mtg_card_identification_embeddings),
MIT), which gives a shortlist of printings from the index. A second model from the same author
([dhvazquez/mtg_card_pose_estimation](https://huggingface.co/dhvazquez/mtg_card_pose_estimation), MIT) finds the
card's corners anywhere in the frame, for when it's held off-centre, and that crop joins the shortlist too; each is then checked with SIFT keypoints + RANSAC
against the frame, and the most matching points ("inliers") wins: 100+ is sure, 50-99 "check this", below that not
found, and "sure" also needs a clear lead over the next card. Before any of that, the corner
model decides whether there is a card in the frame at all: if not (the table between cards), the frame is dropped
(not saved, no beep) and the phone tries again a moment later. So dark full-art cards on a dark table still get
captured. *Capture now* skips that check. Printings with the same art (reprints) score alike. Then the
photo is straightened using the outline that matched, and its bottom-left corner (collector number and set code,
e.g. "R 0459 / MH3") is compared with the same corner of each reprint's Scryfall image (`CollectorLine`, no OCR
needed): the closest wins.

Stamped promos need one step more (`VersionPicker`, `StampCheck`): a promo pack card (planeswalker symbol), a prerelease
card (date) and a serialised card have the regular card's art and small print. So they're first put together with their
regular card (Scryfall numbers them 190p, 190s, 190z), and the spot where the two images differ most is compared with
the photo. No stamp there: it's the regular card, without asking. A stamp there: the promo is suggested, and you're
asked. Can't tell (glare, or the back was scanned): the regular card is suggested, and you're asked. Every version that
isn't settled is asked under *Which version?* in the Fix step of *Add scanned cards*; until you pick, the scan has the
suggested one. On 647 saved scans of regular cards this gave the right printing for 644 and asked about 43, the 3 wrong
ones among them.

## Where things live

```
data/                 your database and downloads (git-ignored; back this folder up)
  vault.db            SQLite database: everything the app knows
  downloads/          price guides as downloaded (gzipped), Scryfall bulk file, product list
  images/             card art and mana symbols, fetched from Scryfall once and then served locally (a cache)
  inbox/              drop files here to have them imported
  scans/              photos from the Scan page and live scanner, one folder per day, labels in scans/labels.jsonl (not backed up to GitHub)
  models/             the card recognition model, downloaded once (a cache)
  scan-index/         fingerprints of every printing's image for the live scanner (a cache, rebuilt if deleted)
backend/              Spring Boot API (Java 21, Gradle)
frontend/             React + TypeScript UI (Vite)
```

Settings are in `backend/src/main/resources/application.yml` (data folder, download URLs, auto download on/off).
`VAULT_DATA_DIR` and `VAULT_INBOX_DIR` environment variables override the folders.

## How it works

Three layers, and data only flows down. Each table has one owner that writes it; everything else only reads.

```
 1. PIPELINES: files in, raw tables out (stored as imported, never edited later)
    files (upload / folder scan / inbox / scheduled download)
      → ingest: detects the type by content, skips files it has seen (SHA-256), records the source_file
          orders   Cardmarket order CSV  → purchase_order + order_line   (dedupe by OrderID)
          prices   price guide JSON      → price_snapshot + price_point  (dedupe by guide date)
          catalog  product list JSON     → cm_product                    (upsert by idProduct)
                   Scryfall bulk data    → scryfall_card
                   Scryfall oracle tags  → card_tag  (catalog/ScryfallTags: Scryfall's daily oracle-tags bulk file,
                                           ~6 MB, weekly; card-tags.txt maps its tags to labels for otag:removal etc.)

 2. DERIVED DATA: rebuilt from layer 1 (+ your pins), never edited by hand
    product        catalog/CardLinker: one row per Cardmarket listing, tied to a Scryfall printing, with its
                   finishes and foil_only flag. Rebuilt only when what it's made from changed (LinkFingerprint):
                   new Cardmarket products or Scryfall cards (by content, not download date), a listing's first
                   price in a finish (price_evidence), new orders, a card newly in your collection, your pins, or
                   the rules and their code. Duplicate downloads and ordinary price guides leave it alone.
    product_price  SQL view over price_point: every product's prices per day with the foil-only rule applied,
                   and its VALUE per finish (value / value_foil): the higher of trend and low (a low over 10x the trend
                   is a lone silly listing and ignored), none without a trend. This is the only place the value is defined.
    current_price  prices/CurrentPrices: product_price on the latest guide and the one a month earlier
                   (PriceDates.Window.RECENT), one row per product, so lists and search read a plain row
                   Refreshed after a re-link, or when a new guide moves the dates; otherwise untouched.

 3. YOUR DATA: things that can't be downloaded again, backed up to GitHub (sync/UserDataSnapshot)
    collection_item (owned_item view), order statuses, link_override pins, deck + deck_card

 READ SIDE: services combine 2 and 3, web/ only turns them into JSON
    card tiles, search      CatalogRepository   (product + current_price)
    collection, its value   CollectionService   (owned_item + current_price; history from product_price)
    market movers           prices/MarketMovers (product_price, PriceDates.Window.MOVERS = a week)
    card page chart         PriceHistoryService (product_price, gaps filled by GapFiller)
```

Two rules keep the numbers consistent everywhere:

- **A copy's value** is `value` (non-foil) or `value_foil` from the view, and which of the two a copy uses is
  `prices/Valuation.copyValue` (its own finish, else the other one). The frontend mirrors that one function in
  `lib/value.ts` and never computes a value itself. The card page's Trend / Low boxes and chart show Cardmarket's raw
  numbers on purpose.
- **A change** is always measured between the latest guide and one `PriceDates.Window` earlier: `RECENT` (30 days)
  for the collection and card tiles, `MOVERS` (7 days) for the Market page.

Set-specific linking rules (which sets sell special foil, etched or silver foil listings, what data tells them apart,
the withdrawn cards) are data in `backend/src/main/resources/linking-rules.yaml`, read by `SetRules`. The rule code
lives in `catalog/linking/`, one small class per kind of rule, run in the order CardLinker lists: Products (rows,
your pins, names via `CardNames`), ExpansionAnchors (each Cardmarket expansion → a Scryfall set in `cm_expansion`),
NameMatching, SecondListings, SpecialPrintings, Visibility, Finishes. Every product records `link_method` (see
`LinkMethod`: which methods count as certain) and a plain-language `link_note`. Printing-first: listings that are the
same printing share `printing_id`, and `finish` says what a listing sells when Cardmarket splits a printing
(non-foil / foil / etched / ripple or special foil). Rules only set `finishes`; `foil_only` follows from it once, in
`Finishes.setFlags`.

Every imported row points back to the `source_file` it came from. Prices are stored as euro cents. Seller names and
addresses in the order CSVs are never stored (only the seller's username and country).

### Backend packages (`backend/src/main/java/dk/renner/vault`)

| Package      | Owns                                                                 |
|--------------|----------------------------------------------------------------------|
| `ingest`     | file detection, hashing, import jobs, inbox; `FileImporter` interface |
| `orders`     | order CSV parsing and storage                                         |
| `prices`     | price guide parsing and storage, the value (`Valuation`, product_price view), comparison dates (`PriceDates`), current_price, gap filling, market movers |
| `catalog`    | Cardmarket products, Scryfall sync, card linking, background downloads |
| `collection` | your collection and its valuation                                     |
| `sync`       | backup to a git repository: deploy key, snapshot export/restore, JGit push |
| `scans`      | Scan page photos as a labelled dataset; `scans/recognition`: live card recognition (model, index, SIFT check) |
| `decks`      | decks, their analysis, deck text import and export                    |
| `images`     | card art and symbols, fetched once and served from `data/images`      |
| `web`        | REST controllers only, no logic                                       |
| `shared`     | small helpers (money, hashing, HTTP, gzip, running work)              |
| `config`     | settings, database                                                    |

Parsers and rules (`CardNames`, `OrderCsvParser`, `ArticleDescriptionParser`, `PriceGuideReader`, `GapFiller`, `ScryfallCardMapper`) are
pure functions with no database, so they're easy to test and change. The schema is in
`backend/src/main/resources/db/migration` (Flyway: add a new `V2__...sql` file, never edit an applied one).

### Frontend (`frontend/src`)

| Folder        | Owns                                                        |
|---------------|-------------------------------------------------------------|
| `api/`        | `client.ts` (every URL lives here) and `types.ts` (JSON shapes) |
| `pages/`      | one file per route: loads the data and puts the parts together |
| `components/ui/` | shared building blocks: Button, Panel, PageHeader, Badge, Segmented, Field, Carousel |
| `components/deck/`, `card/`, `scan/` | the parts of the deck page, the card page and the scanner pages |
| `components/` | app pieces used on several pages: layout, card tile, flip button, price chart, mana symbols, … |
| `lib/`        | helpers and hooks: formatting, a copy's value (`value.ts`), listings, filters, decks, the camera |
| `test/`       | helpers for the page tests: `openApp` and made-up data      |
| `styles.css`  | all styling, in five parts: tokens (colours, spacing, type, control heights), base, ui, layout, features |

The top bar has Home, Cards, Decks, Market and Scan; the gear opens Settings (`/settings/…`) with Import, Orders, Card
data, Backup and Scanner. Old addresses such as `/import` redirect there.

## Tests

```powershell
cd backend;  .\gradlew.bat test   # parsers and rules, and every part of the API on a database made from fixtures
cd frontend; npm test             # helpers, and every page opened with made-up answers from the backend
```

- **Backend**: tests of the API extend `AppTest`, which starts the app once on an empty data folder. Parsers and rules
  have plain unit tests. The recognition models and downloads from Scryfall and Cardmarket are not covered.
- **Frontend**: page tests (`pages/*.test.tsx`) call `openApp(address, answers)` from `test/app.tsx`: it shows the whole
  app at that address on a fake backend, and tells which requests the page sent. The builders in `test/data.ts` make
  cards, orders, decks and scans. The live camera is not covered: try it on a phone after changing it.

Test fixtures in `backend/src/test/resources/fixtures` are made up; no real order data is in the repository.

## Data sources

- Card images and data: [Scryfall](https://scryfall.com) bulk data and image CDN, used as their
  [guidelines](https://scryfall.com/docs/api) allow (no paywall, images not altered, artist credit kept).
- Prices and product ids: Cardmarket's public price guide and product list.
- Magic: The Gathering and card images are © Wizards of the Coast. This app is not affiliated with Wizards,
  Scryfall or Cardmarket.

### Changing the linking or SQL safely

`tools/snapshot.py` records what the app shows (search, card pages, collection, movers, the product table) for a
fixed set of requests against a running backend, and compares two recordings. Take one before a change and one
after: a refactor should show no differences; a rule change should only show the ones you meant.
