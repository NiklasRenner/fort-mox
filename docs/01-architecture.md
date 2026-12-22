# Architecture

This page covers the running system: its processes, data layers, startup, background work, locking, configuration, network access, files and build. The other pages describe what each feature does.

What a rebuild must not get wrong:

- Data flows one way: imported tables, then derived tables, then what the screens read. Derived tables are rebuilt as a whole and never edited in place.
- Derived tables are rebuilt only when their inputs changed. Each one stores a stamp of its inputs, in the same transaction as the rebuild.
- Large writes go one at a time through a single "ingest" lane. Reads never wait for them.
- Past price guides cannot be downloaded again. A day on which the app does not run is a gap in the price history. This is common: on 22 December 2026 the database held 105 guide days out of 155 calendar days.
- There is no login anywhere. Today anyone who can reach the web page can also change, restore or redirect all data (see "Who can reach the API").

## Processes

There are two processes on one PC, both started in development mode, plus browsers.

```mermaid
flowchart LR
  PC[Browser on the PC] -->|http localhost:5173| V
  Phone[Phone browser] -->|http LAN:5173| V
  Phone -->|https LAN:5174, needed for the camera| V
  V[Vite dev server, Node.js<br/>serves the pages, forwards /api] -->|http localhost:8080| B
  B[Backend, one JVM<br/>Spring Boot + recognition] --> DB[(data/vault.db)]
  B --> F[data/ folders]
  B -->|https| X[Cardmarket, Scryfall, Hugging Face]
  B -->|ssh| G[GitHub backup repository]
```

| Process | Started by | Listens on | Holds |
|---|---|---|---|
| Backend | `gradlew bootRun` | port 8080, no bind address set, so every network interface | All data and logic, the timers, card recognition |
| Frontend server | `npm run dev` (Vite) | port 5173 http and 5174 https, every interface | The page source and the `/api` proxy, no data |
| Browser page | the user | | React state, a query cache in memory, a few choices in `localStorage` |

- The page and the backend talk only over HTTP under `/api`. Bodies are JSON, except file uploads and frames (multipart), the deck export and the phone log (plain text), images, and `labels.jsonl`.
- There is no push channel. The page polls (see "Frontend behaviour while the backend is busy").
- The page asks for Scryfall pictures through `/api/image?url=...` (`frontend/src/lib/images.ts`), so the backend's disk cache serves them.
- What the browser keeps in `localStorage` is per device and not backed up: grid or table view, deck grouping and sorting choices, the sleeve tag, the chosen camera lens, and unsent phone log lines.

Backend and frontend are separate programs so another platform's interface can be added without touching the logic. That was the owner's decision at the start.

## The three data layers

| Layer | Tables | How it changes |
|---|---|---|
| 1. Imported | `source_file`, `purchase_order`, `order_line`, `price_snapshot`, `price_point`, `price_evidence`, `cm_product`, `scryfall_card`, `card_tag` | Written by an import. `price_point` is never edited afterwards. |
| 2. Derived | `product`, `cm_expansion`, `current_price`, `card_search` | Emptied and refilled as a whole when the inputs changed. |
| 2. Derived, views | `product_price`, `owned_item` | Not stored. Worked out at each read, so never out of date. |
| 3. The user's own | `collection_item`, `deck`, `deck_card`, `link_override`, order status columns, `order_line.collection_status` | Edited through the API, and backed up (see [backup and restore](09-backup-and-restore.md)). |
| Beside the layers | `scan_photo`, `scan_session` | Scanner data. The user's, but not backed up. |
| Beside the layers | `app_state` | Key/value: stamps, sync times and backup settings. |

The layers are not perfectly separate. These are the exceptions:

- `purchase_order` and `order_line` are imported, but also carry the user's decisions (`status`, `status_note`, `status_at`, `collection_status`).
- `scryfall_card.match_name`, `kind` and `foil_treatment` are not in the import. `Products.storeNames` fills them during a re-link, for rows where `match_name` is null. A Scryfall import empties them.
- `price_evidence` is computed from `price_point`, but kept up to date row by row while guides come in (`PriceRepository.insertPoints`). Its flags only turn on.
- A database migration (`V28__pin_4bb_forests.sql`) puts two rows in `link_override` in every new database.

### Stamps in `app_state`

| Key | Written by | Meaning |
|---|---|---|
| `linker.fingerprint` | `CardLinker` | SHA-256 of what the links were built from |
| `search.index` | `SearchIndex` | `VERSION` (`"3"`), the linker fingerprint and `scryfall.syncedAt` |
| `current_price.stamp` | `CurrentPrices` | formula name, latest guide date and comparison date |
| `scryfall.syncedAt`, `scryfall.schema`, `scryfall.contentHash` | `ScryfallSync` | last import, mapper version (`SCHEMA`, now `"11"`), order-independent checksum of the first 29 columns (`LINK_COLUMNS`) plus the number of cards |
| `scryfall.tags.syncedAt`, `scryfall.tags.list` | `ScryfallTags` | last tag download, hash of the labels read from `card-tags.txt` (comments do not count) |
| `scan.index.enabled` | `IndexBuilder` | `true` or `false`: whether the card index builds by itself |
| `sync.*` (six keys) | `SyncService` | backup settings and state, see [backup and restore](09-backup-and-restore.md) |

`LinkFingerprint.compute` covers: count, highest id and summed expansion ids of `cm_product`; `scryfall.contentHash`; count and flag sums of `price_evidence`; count and highest id of `order_line`; count and id sum of distinct products in `collection_item`; every pin; the bytes of `linking-rules.yaml`; and the compiled bytes of the 15 linking classes. A change to one of those classes therefore causes a re-link after an upgrade without anyone bumping a version. An ordinary price guide, a second copy of an owned card or a duplicate download does not.

Three limits of the fingerprint:

- The 29 Scryfall columns include picture addresses, artist and flavour text. A change there also causes a re-link, although no rule reads it.
- Names in `cm_product` are not covered. If Cardmarket only renames a listing, nothing is re-linked until another input changes.
- It is compared after an import, after a restore and at startup, not after an edit. Adding a product you did not own changes the fingerprint, but the re-link comes with the next of those moments.

`current_price.stamp` holds only dates and the formula, not the linker fingerprint. It relies on the refresh that follows every re-link. If the program stops between the two, old values stay until the next guide or re-link.

## Packages

All under `backend/src/main/java/dk/renner/vault`.

| Package | Does | Depends on | Writes |
|---|---|---|---|
| `shared` | HTTP, hashing, gzip, money, opening files, `Activity`, `AppState` | nothing | `app_state` (used by many) |
| `config` | settings, database, CORS | nothing | |
| `ingest` | file detection, duplicate check, the import lane, inbox | config, shared | `source_file` |
| `orders` | order CSV parsing, order status | ingest, shared | `purchase_order`, `order_line` |
| `prices` | price guides, value, change dates, movers, history | catalog (one event class), ingest, shared | `price_snapshot`, `price_point`, `price_evidence`, `current_price` |
| `catalog`, `catalog.linking` | product list, Scryfall import and tags, linking, search, scheduled downloads | config, ingest, prices, shared | `cm_product`, `scryfall_card`, `card_tag`, `product`, `cm_expansion`, `card_search`, `link_override` |
| `collection` | owned copies and their value | catalog, prices | `collection_item`, `order_line.collection_status` |
| `decks` | decks, text import and export, choosing a printing | catalog, prices | `deck`, `deck_card` |
| `images` | picture cache | config, shared | files only |
| `scans`, `scans.recognition` | scanned photos, sessions, recognition, card index | catalog, collection, config, decks, images, shared | `scan_photo`, `scan_session` |
| `sync` | git backup and restore | collection, config, ingest, shared | On restore it rewrites the user tables of `orders`, `collection`, `decks`, `catalog` and `ingest` directly |
| `web` | REST controllers | all | the phone log and temporary uploads |

- `catalog` and `prices` depend on each other: `BackgroundSync` reads `PriceRepository`, and `CurrentPrices` listens for `ProductsRebuiltEvent`.
- The README says each table has one owner. The exceptions are `UserDataSnapshot.restore`, `collection`, which sets `order_line.collection_status`, and `catalog.linking`, which fills three columns of `scryfall_card`.
- A new importable file type needs a `FileKind`, a rule in `FileSniffer` and a `FileImporter` in its own package. The rest of the import flow then works unchanged.

## What happens at startup

1. `start.ps1` opens a PowerShell window for the backend, runs `npm install` if `node_modules` is missing, opens a second window for the frontend, waits 10 seconds and opens `http://localhost:5173`.
2. The backend creates the data, `downloads` and inbox folders (`DatabaseConfig.dataSource`) and opens the database.
3. Flyway runs any new migration (V1 to V35). The backend does not listen yet, so the page shows "Waiting for the backend to start...".
4. Services are created. A mistake in `linking-rules.yaml` or `card-tags.txt` stops the start here (`SetRules.load`, `ScryfallTags.parseLabels`).
5. The web server listens on 8080 and the timers begin. Requests are answered from now on, from the tables as they were stored.
6. Spring publishes `ApplicationReadyEvent`. Its listeners run one after another on the main thread:

| `@Order` | Listener | Does |
|---|---|---|
| 0 | `CardLinker.onStartup` | Compares the fingerprint. If it differs, rebuilds `product` and publishes `ProductsRebuiltEvent`, whose listeners finish before the next step. |
| 5 | `SearchIndex.onStartup` | Rebuilds `card_search` if its stamp differs. |
| 10 | `CurrentPrices.onStartup` | Refreshes `current_price` if the dates or formula differ. |
| none | `BackgroundSync.onStartup` | Starts a virtual thread for the downloads (step 7). |
| none | `InboxWatcher.scan` | Queues the files waiting in the inbox. |
| none | `IndexBuilder.onStartup` | Resumes the card index if it was switched on. |

The numbered ones must run in that order, because prices and search are read through `product`. The last three have no order, so they run after the numbered ones in an unspecified order.

7. The download thread first checks `ScryfallSync.needsReimport`. If the stored cards came from an older mapper (`SCHEMA`), it re-reads the bulk file already on disk, even with automatic download off. Then, if automatic download is on, it runs `syncIfNeeded`. If re-reading the file fails, the error is not logged and the download check of this start is skipped. The file is still there, so nothing replaces it until the card data is 7 days old.

On an empty data folder the first start therefore downloads the price guide, the product list, the Scryfall cards and the tags in that order, and re-links after each import that brought something new.

## Background work

| Job | Trigger | Condition | Class |
|---|---|---|---|
| Price guide | start, and cron `0 15 */4 * * *` (00:15, 04:15 ... 20:15 PC time) | the newest stored guide date is before today | `BackgroundSync.downloadPriceGuide` |
| Product list and Scryfall cards | the same | Scryfall import older than `scryfall-max-age-days` (7), never done, or older mapper with no file on disk | `BackgroundSync.refreshCatalog` |
| Card tags | the same | older than the same 7 days, or `card-tags.txt` changed | `ScryfallTags.refresh` |
| Inbox | start, then 10 minutes after each run | files present | `InboxWatcher.scan` |
| Backup | 30 seconds after start, then 60 seconds after each run | connected, no choice waiting, no error in the last 10 minutes, data changed | `SyncService.autoSync` |
| Card index | start, after every re-link, and by button | `scan.index.enabled` is true | `IndexBuilder` |
| Imports | upload, folder scan, inbox, download | a file was queued | `IngestJobs` |

Details that are easy to lose:

- Each download step is independent. A failed price download does not stop the Scryfall refresh. A failure is logged and retried at the next 4-hour check. It is also put in `sync.lastMessage` in `/api/status`, but the next step that runs replaces that text. A failed product list download is only logged.
- The product list has no age of its own. If its download fails but the Scryfall import works, it is not tried again until Scryfall is stale, a week later.
- The downloader does not know when Cardmarket publishes. It asks every 4 hours until a guide dated today is stored. A guide with nothing new is deleted from `downloads` again.
- `POST /api/sync/prices` and `/api/sync/catalog` run the same methods without the conditions, also when automatic download is off. There is no button for the tags. If a download started by a button fails, the error is dropped (`StatusController.trigger`): nothing is logged and `lastMessage` keeps its last text, for example "Downloading Scryfall card data".
- The three `@Scheduled` methods share Spring's scheduler, which has one thread unless configured otherwise (it is not). A long download at 04:15 therefore delays the backup check and the inbox.
- Nothing happens while the backend is off. A missed cron time is not made up, but the start does the same check.
- The card index uses one lowest-priority thread, 6 parallel downloads and batches of 16. It waits while a scan happened in the last 4 seconds.

## Events

Events are Spring application events. They run synchronously, on the thread that published them.

| Event | Published by | Listeners, in order |
|---|---|---|
| `IngestFinishedEvent(files)` | `IngestJobs` after each queued batch and after each `runNow`; `SyncService.restore` (with 0) | `CardLinker` (0), then `CurrentPrices` (10) |
| `ProductsRebuiltEvent` | `CardLinker.rebuild`, after its transaction | `CurrentPrices`, `SearchIndex`, `IndexBuilder`, with no set order among them |

- The import event follows a batch, not a file, so 20 dropped files cause at most one re-link. Each upload request is one batch, so a very large selection can cause one per request.
- It is published even when nothing was new. The fingerprint decides whether anything happens.
- `ScryfallSync.importFile` publishes no event. It calls `CardLinker.rebuildIfNeeded` and `SearchIndex.refreshIfStale` itself. The search index is rebuilt after every Scryfall import, because `scryfall.syncedAt` is in its stamp.
- For batch imports, an exception in a listener is not reported anywhere: the job's future is never read, so the job just shows as finished (`IngestJobs.enqueue`).

## Concurrency

### Database settings (`DatabaseConfig`)

| Setting | Value | Why |
|---|---|---|
| Journal mode | WAL | Readers do not block the writer, and the writer does not block readers. |
| Synchronous | NORMAL | Reason not recorded. |
| Foreign keys | enforced | |
| Busy timeout | 600,000 ms (10 minutes) | A second writer waits instead of failing. |
| Transaction mode | IMMEDIATE | A transaction that reads first and writes later fails at once if another writer committed in between. Taking the lock at the start makes it wait instead. |
| Page cache | 64 MB per connection | The default of 2 MB made searches re-read `card_search` from disk. 3 to 4 times faster. |
| Journal size limit | 64 MB | One large rebuild left an 800 MB WAL file for good. |
| Connection pool | 10 connections, 120 seconds to get one | Enough for the background writers and one page's parallel requests. |

`product`, `current_price` and `card_search` are each rebuilt in their own transaction. A page never sees a half-filled table, but for a moment it can see new links with old prices.

### The exclusive lane

`IngestJobs` owns one daemon thread named `ingest`. Everything below runs on it, one at a time:

- every file import (upload, folder, inbox, download), including the re-link and price refresh that follow
- the Scryfall import (`BackgroundSync`)
- pinning or unpinning a printing, with its re-link (`CardLinks.override`)
- the data part of a backup restore (`SyncService.restore`)

`IngestJobs.exclusive` queues the work and waits for the result. Code already on the `ingest` thread must not call it, or it waits for itself forever. Nothing does so today.

These writes do not use the lane, and rely on the 10-minute lock wait: the startup rebuilds, the re-link after a restore, card tags, edits to collection, decks, orders and scans, and all `app_state` writes.

### Other locks

| Lock | Protects |
|---|---|
| `synchronized` on `BackgroundSync` | One download round at a time. A button press waits for a running round. |
| `synchronized` on `CardLinker.rebuild`, `SearchIndex.rebuild`, `ScryfallSync.importFile`, `ScryfallTags.refresh` | One rebuild of each kind |
| `synchronized` on `SyncService` | One backup operation at a time. Reading the version history takes it too, `status` does not. |
| `synchronized` on `ScanService`, `ScanSessions` | Photo numbering, `labels.jsonl`, one open session |
| One lock per URL in `ImageCache` | A picture is downloaded once even when many tiles ask for it |
| `synchronized` on `EmbeddingIndex`, `ModelFiles` | One lookup in the card index at a time (split over the cores), one model download at a time |
| `Semaphore(2)` in `CardRecognizer` | At most two scans at once, each with half the processor cores |

Import jobs and their results live in memory only. After a restart the queue and the job list are gone, and temporary uploads of an interrupted job stay in `data/tmp`.

### Busy status

Long work runs inside `try (var t = activity.start("..."))`. `Activity` keeps the running texts in memory, oldest first, and `GET /api/status` returns them as `busy`. The texts are: "Importing (file)", "Importing Scryfall card data", "Matching Cardmarket listings to Scryfall cards", "Updating current prices", "Updating the search index" and "Downloading card tags from Scryfall".

The price guide, product list and Scryfall card downloads themselves, the backup and the card index are not listed there. The backup and the card index have their own status. `sync.running` in `/api/status` is true during a catalog refresh, but not during a price guide download.

### Frontend behaviour while the backend is busy

`frontend/src/api/client.ts` and `components/BackendBanner.tsx`:

| Rule | Value |
|---|---|
| Counts as "not reachable" | a failed `fetch`, or status 502 or 504 |
| Wait between tries | 0.5, 1, 2, 3, then 5 seconds each time |
| Gives up after | 180 seconds, with "Can't reach the backend. Is it running on port 8080?" |
| Applies to | every call through `client.ts`, also POST, PUT and DELETE. The code assumes such a request never arrived. If the connection was lost after the backend did the work, it is done twice. |
| Not retried | aborted requests, and any other error status. 503 shows the same "Can't reach the backend" text at once. |
| Scanner limits | 4 seconds for the quick check, 12 seconds for a read |
| Query defaults (`main.tsx`) | fresh for 60 seconds, one more try, no refetch on window focus |

- The banner asks for `/api/status` every 15 seconds, or every 3 seconds while something runs. It shows the oldest task and "(+N more)".
- When a poll finds `busy` empty after a poll that found it filled, every query except the status is fetched again. Work that starts and ends between two polls is not noticed.
- Uploads are split into requests of at most 20 files or about 150 MB. All of them join one import job.

## Configuration

### Backend (`application.yml`, read by `VaultProperties`)

| Setting | Default | Meaning |
|---|---|---|
| `vault.data-dir` / `VAULT_DATA_DIR` | `./data` | Database and all files. `bootRun` sets the working folder to the repository root. |
| `vault.inbox-dir` / `VAULT_INBOX_DIR` | `./data/inbox` | Drop folder. It does not follow `VAULT_DATA_DIR`. |
| `vault.price-guide-url` | Cardmarket `price_guide_1.json` | |
| `vault.product-catalog-url` | Cardmarket `products_singles_1.json` | |
| `vault.scryfall-bulk-url` | `https://api.scryfall.com/bulk-data/default-cards` | The tag file's address is fixed in `ScryfallTags`. |
| `vault.scryfall-max-age-days` | 7 | Also used for the tags |
| `vault.auto-download` | `true` | Tests turn it off |
| `server.port` | 8080 | The Vite proxy has 8080 written in, so both must change together. |
| `server.tomcat.max-part-count` | 500 | Tomcat's default allows too few files per upload. |
| `server.tomcat.max-swallow-size` | -1 | Avoids connection resets when an upload is refused. |
| `spring.servlet.multipart.max-file-size` / `max-request-size` | 500 MB / 2 GB | |

Only the two folder settings have a named variable in the file. Spring Boot also accepts the others as environment variables or arguments (for example `SERVER_ADDRESS`), but nothing in the project uses that.

### Frontend server (`vite.config.ts`)

| Variable | Default | Meaning |
|---|---|---|
| `VAULT_HTTPS_PORT` | 5174 | https port for the phone. If it is taken, or 0, 5174 is tried. |
| `VAULT_HTTP_PORT` | 0 (off) | An extra http port. It serves the PC itself and redirects other devices to https, with `/` going to `/scan/live`. |

There is no settings screen for any of these. The window lengths, thresholds and intervals named on this page are constants in the code.

## External hosts

| Host | For | Class | Retry |
|---|---|---|---|
| `downloads.s3.cardmarket.com` | price guide, product list | `BackgroundSync` | next 4-hour check |
| `api.scryfall.com` | addresses of the two bulk files | `ScryfallSync`, `ScryfallTags` | the same |
| the address Scryfall answers with (`data.scryfall.io`) | the bulk files | the same | the same |
| `cards.scryfall.io`, `svgs.scryfall.io`, `backs.scryfall.io` | pictures, mana symbols, card backs | `ImageCache`, only these three and only https | none, asked again at the next view |
| `cards.scryfall.io` | pictures for the card index | `IndexBuilder` | 3 tries, with a wait of 1 and then 2 seconds between them |
| `huggingface.co` | recognition models | `ModelFiles`, SHA-256 checked | none, tried again at the next use |
| `github.com:22` or `ssh.github.com:443` | backup | `GitBackup` | see [backup and restore](09-backup-and-restore.md) |

All HTTP goes through `shared/Http`:

- `User-Agent: FortMox/<version> (Magic card collection app)`, with the version from `build.gradle`, and `Accept: application/json;q=0.9,*/*;q=0.8`. Scryfall asks clients to send both.
- Connect timeout 20 seconds, request timeout 10 minutes, or 1 minute for the card index's pictures (`Http.getBytes`). Redirects are followed, except from https to http. The system proxy is used.
- Anything but status 200 is an error. A file is written as `<name>.part` and then moved, so half a download never counts.
- Picture requests are not rate limited. The bulk files need one small API request each.

The browser itself opens links to Scryfall, Cardmarket and GitHub, but loads no data from them. Fonts are served by the app.

## What is written under `data/`

| Path | Written by | Can it be rebuilt? |
|---|---|---|
| `vault.db`, `-wal`, `-shm` | everything | User data from the backup. Card data by download. Price history only from guide files you still have. |
| `downloads/price-guides/cardmarket_guide_<date>_<time>.json.gz` | `BackgroundSync` | No. These are the only originals of past guides. |
| `downloads/products_singles_1.json`, `scryfall-default-cards.jsonl.gz`, `scryfall-oracle-tags.jsonl.gz` | downloads, overwritten each time | Yes |
| `images/<host>/<2 hex>/<sha256 of the URL>.<ext>` | `ImageCache` | Yes. Never cleaned. The query part of the URL is Scryfall's version stamp and belongs to the key. |
| `inbox/` and `inbox/processed/` | the user, `InboxWatcher` | The user's files. A handled file moves to `processed`, without its subfolder, replacing one with the same name. A file whose import failed stays and is tried again every 10 minutes. |
| `scans/<day>/<number>-<8 hex>.<ext>` | `ScanService` | No, and not in the backup |
| `scans/labels.jsonl` | `ScanService`, rewritten on each change | Yes, from the database |
| `scans/phone-log.txt` | `ScanController` | No. A diary for finding problems, only ever grows. |
| `scan-index/mtg_embed_fp32-20260521.bin` | `EmbeddingIndex` | Yes, in an hour or two (about 110 MB) |
| `models/` | `ModelFiles` | Yes, while the files are still offered at that address |
| `sync/deploy_key.pk8`, `deploy_key.x509` | `SyncKeys` | No, but a new key can be made |
| `sync/repo.git`, `sync/ssh/` | `GitBackup` | Yes. Made again at the next backup and filled from GitHub. |
| `tmp/` | uploads | Temporary |

Outside `data/`, the frontend server writes `frontend/.cert`: `ca.pem`, `ca-key.pem` and `server.pem`.

An uploaded file is deleted after the import. A CSV imported through the inbox stays in `inbox/processed`, with the sellers' names and addresses that the database leaves out.

## Network and https for the phone

iPhone browsers give a page the live camera only over https. That is the only reason for the second port.

- `server.host: true` makes Vite listen on all interfaces at 5173, so a phone on the same network can open the page.
- The plugin `phonePorts` in `vite.config.ts` serves the same Vite server over https on 5174. It passes websocket upgrades on, so hot reload works there as well. It exists only under `npm run dev`, not in a build.
- `phoneCert.ts` makes a private certificate authority ("Fort Mox local CA", RSA 2048, 10 years) once, and with it a server certificate for `localhost`, `127.0.0.1` and the PC's IPv4 addresses.
- The server certificate lasts 397 days, the most iPhones accept. It is made again when an address is missing from it, when less than 30 days are left, or when the CA changed. The check runs only when the frontend server starts.
- The phone gets the CA's public part from `/fort-mox-ca.crt` and must install it and then trust it in the iPhone's settings (`components/scan/TrustHelp.tsx`).
- Accepting the browser's warning instead works for about a minute. After that, new requests are dropped without an error.
- Ports 80 and 443 were tried and could not be reached from the phone. The Windows Firewall must allow Node.js on private networks.

### Who can reach the API

There is no login, no token and no per-user data. The bind addresses, the firewall and the browser's rules are the only barriers.

| Who | Way in | Result |
|---|---|---|
| Any program or user on the PC | 8080, 5173, 5174 | Everything |
| Any device on the same network | 5173 and 5174, once the firewall allows Node.js | Everything, through the Vite proxy |
| The same devices | 8080 | Everything, if the firewall allows Java. The backend does not limit itself to the PC, although a comment in `vite.config.ts` says it can stay local. |
| A website open in a browser on the PC, calling 8080 | cross-origin | Refused by the CORS setting (`WebConfig`), which allows only `http://localhost:5173` and `http://127.0.0.1:5173` |
| The same website, calling 5173 | cross-origin | It cannot read answers. But the proxy removes the `Origin` header (so uploads from the phone are not refused), and with it the backend's check. Requests that browsers send without asking first, such as a form POST or a file upload, are accepted. |

What that access allows:

| Area | Effect |
|---|---|
| Read | Collection, values, all orders with seller usernames and amounts, decks, scan photos, folder paths |
| Change | Add, edit and delete copies and decks, set order status, delete scans, import files |
| `POST /api/ingest/scan` | Takes any folder path. The backend walks it, reads the start of every file, returns the file names and imports what it recognises. |
| `POST /api/backup/connect` | Points the backup at another repository. `/api/backup/status` shows the public key needed to prepare one. |
| `POST /api/backup/restore`, `replace`, `disconnect`, `key?replace=true` | Replaces the user's data, or stops or breaks the backup |
| `GET /api/image` | Limited to Scryfall's three picture hosts |

The private deploy key is never returned by the API.

## Build and dependencies

Backend: Gradle 9.9.4 through its wrapper, Java 21 bytecode, version 0.1.0.

| Dependency | Version | Used for |
|---|---|---|
| Spring Boot (webmvc, jdbc, flyway, validation) | 4.2.0 | HTTP, database access, migrations, input checks, timers, events |
| `sqlite-jdbc` | 3.55.0.0 | SQLite with bundled native library. `V33` uses `ALTER COLUMN ... SET NOT NULL`, which only recent SQLite versions know. |
| `commons-csv` | 1.14.1 | Order files |
| Jackson 3, with YAML | from Spring Boot | JSON and `linking-rules.yaml` |
| JGit and its Apache SSH transport | 7.8.1 | Backup, without an installed git or ssh |
| ONNX Runtime | 1.32.0 | The recognition models |
| `org.openpnp:opencv` | 4.9.0-0 | Keypoints, warping, decoding. Brings native libraries for Windows, Linux and macOS. |
| Test only | | Spring test starters, JUnit, `jgit.junit.ssh` (a real SSH git server) |

Frontend: npm and Node.js. The README says Node.js 20 or newer, but the locked packages ask for more: `react-router` for 22.22 or newer, and the test tools for 22.22.2, 24.15 or 26. Versions from `package-lock.json`.

| Dependency | Version | Used for |
|---|---|---|
| React, React DOM | 19.3.1 | Interface |
| `react-router` | 8.5.4 | Pages and addresses |
| `@tanstack/react-query` | 5.108.7 | Loading, caching, polling |
| `recharts` | 3.11.3 | Charts |
| Vite, `@vitejs/plugin-react` | 8.4.4, 6.3.1 | Development server, proxy, build |
| `node-forge` | 1.4.5 | Certificates in `phoneCert.ts` |
| TypeScript, Vitest, Testing Library, jsdom, oxlint | 7.0.2, 5.1.2, and others | Types, tests, lint |
| `@vitejs/plugin-basic-ssl` | 2.3 | Listed but not used |

`npm run build` produces static files, but the normal start does not use them. The backend has no static file setup, and the https part belongs to the development server. `npm run preview` can show a build, but `start.ps1` and the README do not use it. There is no installer, no packaged start and no continuous integration file in the project.

`tools/snapshot.py` records what the API answers for a fixed set of requests and compares two recordings. It is used by hand, before and after changing linking rules or SQL.

## What ties the system to a PC

- The logic needs a JVM and a database of over a gigabyte beside it. The page has no data and no offline mode.
- Recognition uses desktop native libraries and half the processor cores, and keeps about 105,000 fingerprints of 256 floats in memory.
- The timers run only while the program is open.
- Photos, pictures, models and the index are ordinary folders. The "Scan a folder" function reads paths on the PC.
- The phone depends on the development server, the home network, the firewall and the hand-installed certificate.
- `start.ps1` and the README's commands are for Windows. The Java and Node code also has branches for other systems, for example file permissions in `SyncKeys`.

## Where it is in the code

- `VaultApplication`: entry point, turns on scheduling
- `config/DatabaseConfig`, `config/VaultProperties`, `config/WebConfig`: database, settings, CORS
- `backend/src/main/resources/application.yml`: defaults
- `ingest/IngestJobs`, `IngestService`, `InboxWatcher`: import lane, single entry for files, inbox
- `catalog/BackgroundSync`: scheduled downloads
- `catalog/CardLinker`, `LinkFingerprint`, `SearchIndex`: derived tables and their stamps
- `catalog/ScryfallSync`, `ScryfallTags`: Scryfall data
- `prices/CurrentPrices`: current prices
- `shared/Activity`, `AppState`, `Http`: busy list, key/value store, HTTP
- `web/StatusController`, `web/IngestController`: status, manual downloads, uploads, folder scan
- `images/ImageCache`: picture cache and allowed hosts
- `scans/recognition/IndexBuilder`, `ModelFiles`, `EmbeddingIndex`: index building, models
- `frontend/vite.config.ts`, `frontend/phoneCert.ts`, `start.ps1`: development server, https, start
- `frontend/src/api/client.ts`, `components/BackendBanner.tsx`, `main.tsx`: requests, banner, query defaults

## Tests that pin this behaviour

- `EndToEndTest.startupSkipsTheRebuildWhenNothingChanged`, `onlyNewCardDataMakesTheLinksStale`: when links are rebuilt
- `EndToEndTest.importsPriceGuidesOncePerDay`, `importsOrdersAndDeduplicates`: nothing counts twice
- `IngestApiTest.uploadsAreImportedInOneJobEvenWhenSentInParts`, `importsAFolderAndLeavesItsFilesWhereTheyAre`, `inboxFilesAreImportedAndMovedAside`
- `ActivityTest.listsRunningTasksOldestFirstAndForgetsFinishedOnes`
- `ImageCacheTest.onlyFetchesFromScryfallImageHosts`
- `ApiAnswersTest.statusOfTheData`
- `frontend/src/api/client.test.ts`: retry, giving up, no retry of real errors

`AppTest` starts the whole app on an empty temporary folder with downloads off. Not tested: the timers and downloads, database locking under load, `vite.config.ts` and `phoneCert.ts`, and the banner's refetch.
