# Backup and restore

Fort Mox copies the user's own data to a git repository the user controls, normally a private one on GitHub. It normally does so within about a minute of a change, and can put back any earlier version. This page covers the key, connecting, the file formats, restoring, and what is not covered.

What a rebuild must not get wrong:

- It must still read these files, including the older forms. They are the only copy of the user's data outside the PC.
- A restore replaces everything. A file missing from a version means "there was none of that", so its data is deleted.
- Files must be the same bytes for the same data: fixed order, no moving timestamps. Otherwise every check makes a new version.
- It never force-pushes to the repository. The history is the safety net.
- Price history and scan photos are not in the backup.

## The key

`SyncKeys` makes one key pair with Java's own generator when the user presses "Create key".

| | |
|---|---|
| Type | ECDSA on P-256 (`secp256r1`) |
| Private key | `data/sync/deploy_key.pk8`, PKCS#8, binary, not encrypted |
| Public key | `data/sync/deploy_key.x509`, X.509 form, binary |
| Shown as | `ecdsa-sha2-nistp256 <base64> vault-backup`, one OpenSSH line |

- P-256 was chosen because GitHub accepts it and the SSH library can sign with Java's keys of this type. It cannot with Java's Ed25519 keys.
- The private file gets `rw-------` permissions where the system supports them. On Windows it relies on the user folder being private.
- Only the public line leaves the backend. The user adds it to the repository on GitHub as a deploy key and must tick "Allow write access". A deploy key works for one repository only.
- Creating again keeps the existing key. "New key" (`replace=true`) overwrites both files, and the old key is then gone from the PC. The page offers this only while not connected.

## Connecting

`SyncService.connect(url)`:

1. The address is normalised. `https://github.com/you/x`, with or without `.git` or a final slash, becomes `git@github.com:you/x.git`. Addresses that start with `git@` or `ssh://` are used as they are. Anything else is refused with "Use the repository's address, ...".
2. Without a key it stops with "Create the key first".
3. It fetches from the repository. For an address of the form `git@github.com:...` it tries two forms: the normal one on port 22, then `ssh://git@ssh.github.com:443/you/x.git`, for networks that block port 22.
4. The form that worked is stored as `sync.remoteUrl` and used from then on. The other form is not tried again later.
5. If both fail, the error of the first is shown, with the advice to check the deploy key.
6. If there is no version yet, the first backup is made at once ("First backup").
7. If there is one, nothing is written. `sync.awaitingChoice` becomes `true`, and automatic backup stays off until the user picks a side.

"There is a version" means `GitBackup.head()` finds a commit. It looks at the fetched `main` first and at the local `main` second. It does not check that the commit holds a Fort Mox backup: a repository that GitHub created with a README also counts. Nor does it notice that the commit belongs to a repository used earlier (see "The first push"). A repository whose only branch has another name counts as empty.

### The choice

| Button | Call | Effect |
|---|---|---|
| "Use the backup from (date)" | `restore/{newest}` | Replaces this PC's data. This PC's data is **not** saved first. |
| "Keep this PC's data" | `replace` | Commits this PC's data on top of the existing history |

The page says that the other version stays in the history either way. That is true only for the second button. After the first, only what this PC had already backed up to that repository can be brought back.

The restore button here has no confirmation step, and the panel has no "Disconnect". The list of versions is shown below it. Restoring an older one there does ask for confirmation, but it also skips the safety backup. The API accepts `POST /api/backup/disconnect` at any time.

### Known hosts

The app does not use the user's own SSH files. `GitBackup` writes `data/sync/ssh/known_hosts` once, if missing, with GitHub's Ed25519 and ECDSA P-256 host keys, each for `github.com` and `[ssh.github.com]:443`.

An unknown server is refused, and there is no way to accept one in the interface. In practice only GitHub works, unless a line is added to that file by hand. If GitHub changes its keys, the file and `GITHUB_HOST_KEYS` must change. A `data/sync/ssh/config` file would be read if someone made one.

Login is by public key only. The timeout is 30 seconds.

### Disconnecting

`disconnect` sets the address, hash, time, choice and error to an empty string. The key, the local repository and the repository on GitHub stay. Connecting to the same repository again leads to the choice above.

## When a backup is made

- `SyncService.autoSync` runs 30 seconds after start and then 60 seconds after each run.
- It does nothing when not connected, when a choice is waiting, or when the last error is less than 10 minutes old.
- It exports all data in memory, hashes it and compares with `sync.lastSyncedHash`. Only a difference leads to a backup. There is no list of changes and no trigger on edits.
- "Back up now" skips these checks. It always fetches and compares with the newest version in the repository, also after an error.
- A restore makes one backup before and one after, each only if there is something new to store.

Many edits within a minute become one version. A long evening of edits becomes at most one version a minute.

The hash is SHA-256 over the files sorted by name, each as name, a zero byte, content, a zero byte (`SyncService.hash`).

### How a version is written

`SyncService.sync` and `GitBackup.commitAndPush`:

1. Export the files, then fetch.
2. Build a tree with exactly these files. Anything else in the repository's `main` disappears from the newest version, but stays in the history.
3. If the tree equals the head's tree, stop: nothing to store.
4. Commit on top of the head, as `Fort Mox <vault@localhost>`, with the PC's time zone.
5. Push local `main` to `main` without force. Only the local copy's own references are force-moved.
6. Store the hash and the time, and clear the last error. This also happens when step 3 stopped.

The message is the reason, a colon and a summary, for example `Auto sync: 120 collection rows, 14 orders`. The reasons are "First backup", "Auto sync", "Synced by hand", "Before restoring an earlier version", "Restored the version from (date time)" and "Replaced with the data on this PC".

The local copy is a bare repository, `data/sync/repo.git`. No installed git is needed.

### More than one PC

A second PC can use the same repository with its own key. Each builds on the other's newest commit, so pushes work and no history is lost. But the content is not merged. Each version is one PC's complete data, so the PC that changes something last replaces what the other one wrote, without a warning. The earlier state can be restored from the history. "Up to date" only means that this PC's data equals its own last backup. It does not say that the newest version is this PC's.

## File formats

Every `.jsonl` file is UTF-8, one JSON object per line, each line ended by a line feed, no blank lines. Keys are always written in the order below. A missing value is written as `null`, not left out. Yes/no values are `0` or `1`. Money is whole euro cents. Times ending in `Z` are UTC.

| File | Present |
|---|---|
| `README.md` | always |
| `imports.jsonl`, `orders.jsonl`, `collection.jsonl` | always, possibly empty |
| `card-links.jsonl` | when there is at least one pin. A new database already has two (`V28__pin_4bb_forests.sql`), so in practice always. |
| `decks.jsonl` | when there is a deck |
| `deck-cards.jsonl` | when a deck has a card |

`README.md` explains the files and gives four counts: cards, collection entries, orders and order files. It changes when a count changes. It is not read on restore.

The files hold ids, not card names, except in orders. Names would only go stale, and small files keep the differences readable. That was the owner's choice.

### imports.jsonl

One line per imported order file. Sorted by `importedAt`, then `sha256`. It is there so that a file imported before is still recognised after a restore.

| Field | Type | Meaning |
|---|---|---|
| `sha256` | text | checksum of the file |
| `fileName` | text | name when imported |
| `kind` | text | always `ORDER_CSV` |
| `sizeBytes` | number | |
| `importedAt` | time | |
| `summary` | text or null | result shown on the Import page |

### orders.jsonl

One line per order, with its lines inside. Sorted by `purchasedAt`, then `orderId`; the lines by `lineNo`.

| Field | Type | Meaning |
|---|---|---|
| `orderId` | text | Cardmarket's order number |
| `sourceFile` | text | `sha256` of the file it came from |
| `sellerUsername`, `sellerCountry` | text or null | Seller name and address are never in the database or the backup |
| `purchasedAt` | text | local date and time as in the CSV, no zone, for example `2026-07-01T10:15` |
| `articleCount` | number | |
| `merchandiseCents`, `shippingCents`, `feeCents`, `totalCents` | number | |
| `currency` | text | |
| `status` | text or null | `REFUNDED`, `NOT_RECEIVED`, or null for a normal order |
| `statusNote`, `statusAt` | text or null | the note, and when it was marked (UTC) |
| `lines` | list | below |

| Field in `lines` | Type | Meaning |
|---|---|---|
| `lineNo` | number | position in the order |
| `idProduct` | number | Cardmarket product id |
| `quantity` | number | |
| `name` | text | |
| `expansion`, `collectorNumber`, `rarity`, `condition`, `language` | text or null | |
| `foil`, `signed`, `altered` | 0 or 1 | |
| `unitPriceCents` | number | price of one |
| `kind` | text | `SINGLE` or `OTHER` |
| `rawDescription` | text | the article text from the CSV |
| `collectionStatus` | text or null | `ADDED`, `DECLINED`, or null when not decided |

### collection.jsonl

One line per collection entry, in the order they were added (row id). The row id itself is not written.

| Field | Type | Meaning |
|---|---|---|
| `idProduct` | number | Cardmarket product id |
| `quantity` | number | |
| `foil` | 0 or 1 | |
| `condition` | text | for example `NM`; older backups can have null |
| `language` | text or null | |
| `unitPriceCents` | number or null | what was paid for one; null means unknown |
| `acquiredOn` | date | `yyyy-MM-dd`; older backups can have null |
| `fromOrder`, `fromOrderLine` | text and number, or null | the order line it came from |
| `note` | text or null | |
| `addedAt` | time | |

Example:

```json
{"idProduct":5001,"quantity":2,"foil":0,"condition":"NM","language":"English","unitPriceCents":49,"acquiredOn":"2026-07-01","fromOrder":"1000000001","fromOrderLine":1,"note":null,"addedAt":"2026-07-02T08:00:00Z"}
```

Copies from refunded orders are included. They count as not owned because of the order's status, not because they are missing.

### card-links.jsonl

The user's own corrections of which printing a listing is. Sorted by `idProduct`.

| Field | Type | Meaning |
|---|---|---|
| `idProduct` | number | Cardmarket product id |
| `scryfallId` | text | Scryfall printing id |
| `note` | text or null | |
| `createdAt` | time | |

### decks.jsonl

Sorted by `deck`.

| Field | Type | Meaning |
|---|---|---|
| `deck` | number | the deck's id, kept on restore so links to it still work |
| `name`, `format` | text | |
| `description` | text or null | |
| `createdAt` | time | |

### deck-cards.jsonl

Sorted by `deck`, then board (commander, main, then maybe), then `scryfallId`, then `finish`.

| Field | Type | Meaning |
|---|---|---|
| `deck` | number | the id in `decks.jsonl` |
| `board` | text | `commander`, `main` or `maybe` |
| `scryfallId` | text | |
| `finish` | text | `nonfoil`, `foil` or `etched` |
| `quantity` | number | |

The deck files hold no "last changed" times and are not sorted by row id. Importing the same list again deletes and adds every row, and must still give the same bytes. The first deck backups were one long line per deck that changed every time, so the format was replaced on 18 December.

### Older forms that are still read

| Form | Handling |
|---|---|
| `decks.jsonl` from 18 December: no `deck` id, and the cards in a `cards` list in the deck's line | The deck gets a new id. Its cards are read from the list; their `addedAt` is ignored. |
| Collection copies without `condition` | `EX` |
| Collection copies without `acquiredOn` | the day of `addedAt` in the PC's time zone, or today when that cannot be read |
| Versions from before a file existed | treated as empty, see below |

There is no version number in the files. An unknown field is ignored.

## What is not in the backup

Left out on purpose:

| Data | Reason or consequence |
|---|---|
| Card data, listings, links, tags, current prices | downloaded or computed again |
| Scan photos and their labels | too big for git. The README advises copying `data/scans`. |
| The private key | it must not leave the PC |

Left out without a stated reason, or easy to overlook:

| Data | Consequence |
|---|---|
| Price history (`price_point`, `price_snapshot`) and the guide files | Past guides cannot be downloaded again. The code comment says prices are "downloaded again anyway", which holds only for today's guide. On a new PC charts, value history and changes start over. |
| Scan sessions, scans waiting to be added, what was guessed and confirmed | lost with the database |
| The original order CSV files | An uploaded file is deleted after the import. Only files that came through the inbox stay, in `inbox/processed`. `rawDescription` keeps each article's text. |
| Import records of price guides and product lists | not needed; guides are also recognised by date |
| Deck "last changed", and when a card was added to a deck | both become the deck's creation time, so the deck list's order can change |
| `app_state`: repository address, whether the card index is on, all stamps | set up or computed again |
| Choices in the browser, `application.yml`, environment variables, `frontend/.cert` | set again; the phone must trust a new certificate authority |

Copying the whole `data/` folder while the backend is stopped keeps all of this except the last row and uploaded CSV files.

The export is made of several separate queries, not one transaction. If data changes during the export, a version can mix two moments. The next check notices the difference and writes a correct one.

## Restoring

`SyncService.restore(commit)`, called with a full 40-character commit id:

1. Unless a choice is waiting, the current data is backed up first ("Before restoring an earlier version"), so the restore can be undone. If that fails, for example without a network, the restore stops here, even though the wanted version is in the local copy.
2. The version's files are read from the local copy.
3. On the import lane, so no import runs at the same time, `UserDataSnapshot.restore` replaces the data in one transaction. It applies fully or not at all.
4. `IngestFinishedEvent` is published. The new rows change the link fingerprint, so listings are normally re-linked and prices and search refreshed. This happens within the request.
5. The waiting choice is cleared.
6. The restored data is pushed as the newest version ("Restored the version from (date time)"), unless it equals the newest one already. The history is not rewound. If this push fails, the page shows an error although the data has been replaced. The automatic backup tries again after 10 minutes.

Inside step 3, in this order:

1. Delete all decks (their cards go with them), then insert decks and cards.
2. Replace all pins.
3. Delete all collection entries, order lines and orders.
4. Insert or update the order-file records, and delete the records of order files that are not in the version. Those files can then be imported again.
5. Insert orders and lines, then collection entries. A copy is tied to its order by order number and line number. If that line does not exist, the copy is kept without the tie.

If an order names a file that is not in `imports.jsonl`, a record called "unknown order file" is made. An order with no `sourceFile` at all stops the restore. So does a card line for a deck that does not exist, through the database's foreign key.

### What happens to other tables

| Data | After a restore |
|---|---|
| Price history, card data, tags, images | untouched |
| `product`, `current_price`, `card_search` | rebuilt, if the restore changed what the links are made from |
| Settings and stamps in `app_state` | kept, apart from what the backup itself writes |
| Ids of orders' lines and collection entries | new. Do not store them elsewhere. |
| Deck ids | kept |
| `scan_photo`, `scan_session` | untouched. `scan_photo.collection_item_id` then points to a row that no longer exists. Nothing reads that column today. |
| Scans already added | stay marked `added`, also when the restored version is from before they were added. Their copies are then gone from the collection and the scans do not come back to the list. |

A version without a file empties that kind of data. Restoring a version from before decks were built removes all decks. A commit with none of these files, such as a repository's first README, removes orders, collection, decks and pins. The backup made in step 1 is the way back, and it does not exist when restoring from the waiting choice.

## Failures

| Situation | What happens |
|---|---|
| Any error while backing up | `sync.lastError` holds the innermost message, `sync.lastErrorAt` the time. The page shows "Last sync failed". Automatic tries resume after 10 minutes. |
| Someone else pushed between fetch and push | "Push was refused (REJECTED_NONFASTFORWARD)". The next try builds on their commit. |
| Read-only deploy key | Fetching works, and then the first push fails. The app stays connected with an error. About 10 minutes later the error disappears without a backup having been made, see below. |
| The very first push fails | See below. |
| Version history without a network | The local copy's history is shown and a warning is logged. |

Status codes: 400 with `{"message": ...}` for wrong input, wrong state and a repository that cannot be reached while connecting. 500 with "Sync failed: ..." for the rest.

**The first push.** `commitAndPush` moves the local `main` before pushing. When nothing has ever been pushed, `head()` falls back to that local `main`. If the first push fails and the data does not change before the next try, the trees are equal, the app concludes there is nothing to store, clears the error and shows "Up to date", although the repository on GitHub is empty. The automatic check after 10 minutes is such a try, so this happens without the user doing anything. Any later change to the data pushes both versions.

**Another or emptied repository.** `data/sync/repo.git` is reused and a fetch does not remove old references. After switching to a new, empty repository, the app therefore finds the old repository's newest version and says that the new one already has a backup. "Keep this PC's data" pushes nothing if the data equals that version. Otherwise it pushes the old repository's whole history to the new one. When a repository is deleted and made again, empty, at the same address, the app keeps showing "Up to date" and pushes only after the next change to the data.

A rebuild must compare only with what the remote really has.

## Moving to a new PC

1. Start the app on the new PC. It makes an empty database and starts its downloads. **Wait until the product list and the Scryfall data are in** (Settings, Card data). A restored copy whose product id the app does not know yet makes every re-link fail, and the backend then does not start again (see [Known issues](13-known-issues.md)).
2. On Settings, Backup: create a key and add it to the same repository as another deploy key, with write access.
3. Connect. The page reports that the repository already has a backup.
4. Choose "Use the backup". Doing this before adding anything on the new PC matters, because that data is not saved.
5. The app links the restored cards again. After that they have names, art and values.
6. The full price history is only in the old `data/vault.db`. Guides the app downloaded itself can also be imported again: copy the old `data/downloads/price-guides` folder and import it with "Scan a folder", or drop the files on the Import page.
7. Scan photos can be copied as files, but no function reads them or `labels.jsonl` back into the database.
8. The scanner's models and index are made again, and the phone must trust the new PC's certificate.
9. On the old PC, disconnect. Otherwise its next change replaces the new PC's data as the newest version.

Moving the whole `data/` folder instead needs only the phone's certificate from step 8, and step 9.

## The page

`frontend/src/pages/BackupPage.tsx` asks for the status every 15 seconds. Every status request makes a full export to work out whether there are changes. Only an app that was never connected skips this.

- Not connected: the three setup steps. Connected: address, state, "Back up now", "Disconnect" and the versions, newest first, up to 100 (the API allows 500).
- The state shown is the first that applies: waiting for your choice, syncing, last sync failed, changes not backed up yet, up to date.
- The newest version is marked "Current" and cannot be restored there. Others ask for confirmation.
- After a restore, all loaded data in the page is fetched again.

## Where it is in the code

- `sync/SyncService`: connecting, automatic backup, restore, errors and settings
- `sync/UserDataSnapshot`: file formats, export and restore
- `sync/GitBackup`: local repository, fetch, commit, push, history, known hosts
- `sync/SyncKeys`: key pair and OpenSSH line
- `web/BackupController`: `/api/backup/...`
- `collection/CollectionRepository`: default condition and date
- `frontend/src/pages/BackupPage.tsx`: the page
- `frontend/src/api/types.ts`: `BackupStatus`, `BackupVersion`, `BackupResult`

## Tests that pin this behaviour

- `EndToEndTest.backupSnapshotRestoresExactly`: export, empty restore, restore, same bytes again; copies without condition or date
- `EndToEndTest.decksImportMoxfieldTextAndExportItBack`: decks restored exactly, only changed lines change, the first deck format
- `EndToEndTest.pinnedPrintingsOverrideTheLinkerAndAreBackedUp`: pins
- `EndToEndTest.refundedOrdersLeaveTheCollectionUntilUnmarked`: order status is in the export
- `BackupApiTest.backsUpAndRestores`: the whole life against a real SSH git server, including the waiting choice and a server that is gone
- `GitBackupTest`: `pushesVersionsAndReadsThemBack`, `anotherPcSeesTheHistoryAndBuildsOnIt`, `refusesAnUnknownServer`, `refusesAWrongKey`, `publicKeyIsInOpenSshFormat`, `acceptsTheAddressGithubShows`
- `frontend/src/pages/other.test.tsx`, "Backup": connecting, confirmation before a restore

Not tested: a failed first push, switching repositories, restoring from the waiting choice, the port 443 fallback against a server, two PCs overwriting each other, and scan data after a restore.
