# Known issues

Bugs, weak spots and surprises found while documenting the app on 22 December 2026. Nothing was changed.

How sure each one is:

- **Run**: seen happening in a separate copy of the app with made-up data.
- **Data**: seen in the real database, read-only.
- **Code**: follows from reading the code, not run.

At that time all existing tests passed (148 backend, 144 frontend, type check clean), so none of these is caught by a test.

## Can lose data or stop the app

| Issue | Sure | Where |
|---|---|---|
| **An unknown product in the collection stops the app from starting.** If a copy's Cardmarket id is in no order, not in the product list and not on a Scryfall card, every re-link fails. At the next start the backend exits. The likely way there is restoring a backup on a new PC before the first downloads have finished. | Run (with a copy added through the API) | `Products.buildProducts`, `CardLinker.onStartup`, `UserDataSnapshot.restore` |
| **"Use the backup" when connecting throws away what is on this PC, without a copy.** The page says the other version stays in the history, which is not true for this button. | Run | `SyncService.restore`, `BackupPage` |
| **A repository that holds only a README counts as a backup.** "Use the backup" then deletes all orders, copies, decks and pins. | Run | `SyncService.connect`, `UserDataSnapshot.restore` |
| **A refused first backup can turn into "Up to date" with nothing on GitHub**, for example when the key had no write access at first. The next real change repairs it. | Run | `GitBackup.commitAndPush`, `head` |
| **Price history and scan photos are in no backup.** Old price days cannot be downloaded again. | Code | `UserDataSnapshot` |
| Two PCs that use the same repository overwrite each other's newest version without a warning. Both stay in the history. | Code | `SyncService.sync` |
| After switching to another repository, the old one's local copy is still used. Its history can be pushed to the new one. | Code | `GitBackup`, `SyncService.disconnect` |
| Importing deck text with *Replace* (ticked by default) empties the deck even when no line is recognised. | Run | `DeckImporter.importInto` |
| Removing a copy asks no question and cannot be undone. A copy from an order cannot be added again from that order. | Code | `CopiesPanel` |
| Delete, + and − in the deck list act on the chosen card, which is the commander at first, not on the row that has the keyboard focus. | Code | `DeckList`, `DeckPage` |

## Security and privacy

These matter more once other people use the app.

| Issue | Sure | Where |
|---|---|---|
| **There is no login, and ports 8080, 5173 and 5174 listen on every network interface.** Any device that reaches them can read, change, delete, restore or replace everything. Only the firewall stands in between. | Run | `application.yml`, `vite.config.ts` |
| **The folder scan takes any path.** It lists the names of all files in that folder and below, and imports what it recognises. | Run | `IngestController.scan` |
| **Someone on the network can redirect the backup.** The public key is readable, and the backup can be connected to their repository, which then receives every change. | Code | `BackupController` |
| **Requests from other websites get past the origin check.** The backend refuses them with 403. Through the web server on 5173 they succeed, because it removes the `Origin` header. The website can act but not read the answer. Tried with curl, not in a browser. | Run | `vite.config.ts` |
| The phone is asked to trust a home-made certificate authority for 10 years, with no limit on which sites it may sign for. Its key is an unencrypted file. | Code | `phoneCert.ts` |
| Order files imported through the inbox stay in `data/inbox/processed` with sellers' names and addresses. Only the database leaves them out. | Code | `IngestJobs.handle` |
| The Import page shows a real folder path with a Windows user name as its example. | Code | `ImportPage` |
| Two hand-made card corrections are added to every new database, and so to every new user's backup. | Code | `V28__pin_4bb_forests.sql` |
| An uploaded scan keeps the content type it was sent with, so an SVG with a script would run on the app's own address. | Code | `ScanService.save`, `ScanController.image` |

## Wrong or missing results

| Issue | Sure | Where |
|---|---|---|
| **Doubtful scans look like sure ones when you add them.** "Have a look" results and undecided reprints are not listed under Fix. The verdict and the other candidates are not stored. This goes against the choice to ask instead of guess. | Code | `ScanImport`, `ScanAddPage` |
| **Special foils do not work in decks and scans.** Decks know non-foil, foil and etched, but some listings are surge, silver or ripple foil. Adding one is refused, a foil deck card has no price, and a foil scan says "Not sold on Cardmarket". 358 printings have a special foil listing and no plain foil one. | Run, data | `DeckService.cleanFinish`, `Printings.listings` |
| **All cards never shows more than 200 results.** *Show more* disappears while the header still gives the full number. | Run | `CardController.search`, `CardsPage` |
| The price filter `p:` on your own cards looks at the listing's non-foil value first, not at your copy's finish. | Code | `CatalogRepository.ownedMatches` |
| Some exact prices fall outside their own range: `p:1.1-` leaves out a card at 1.10. About 6% of amounts under 100 euro are affected as a lower bound, and as many as an upper bound. | Run | `CatalogRepository.compare` |
| Typing `1.234,50` as a price stores 1.23. | Run | `EuroInput`, `CopiesPanel` |
| A card that loses its price counts as a full loss in the monthly change, and as 0 in the value chart. | Code | `CollectionService.summary` |
| The value chart prices today's copies back in time. It does not show what you owned then, and does not say so. | Code | `CollectionRepository.valueHistory` |
| Exported deck text can lose its commander, or second partner, when it is imported again. | Run (commander), code (partner) | `DeckImporter.guessCommanders` |
| The deck's side panel jumps back to the commander after a change of printing or finish. | Run | `DeckService.changeCard`, `DeckPage` |
| "Pick the right printing" finds nothing after the same Scryfall file is imported twice, until the next re-link. A restart does not help. Not the case in the real database today. | Run, data | `ScryfallSync.importNow`, `CardLinks.candidates` |
| About 2,060 links have no explanation text (1,198 second listings, 865 special foils), because the text includes a collector number that is empty. | Data | `SecondListings`, `SpecialPrintings` |
| A listing that only borrows a printing's art stops that printing's split into non-foil and foil. How many are affected was not measured. | Code, tried on made-up data | `Finishes.splitFinishListings` |
| A price guide for another game is accepted and blocks that day's Magic guide. | Run | `FileSniffer`, `PriceGuideReader` |
| An order file that starts with a byte order mark is refused. An article with a condition but neither rarity nor number makes the whole file fail. | Run | `OrderCsvParser`, `ArticleDescriptionParser` |
| An order that is already known is never updated by a later export. | Code | `OrderCsvImporter` |
| Market lists can show a card that fell among the risers when few cards match. | Code, pinned by `MarketTest` | `MarketMovers` |

## Failures the user is not told about

| Issue | Sure | Where |
|---|---|---|
| Messages for refused actions in decks, scans and folder scan are lost. The user sees only "400 Bad Request" or "404 Not Found". The tests check the message before Spring removes it. | Run | `ResponseStatusException` in the controllers |
| A download started with a button fails silently. The status keeps its last text. | Code | `StatusController.trigger` |
| An error while re-linking after an import is neither logged nor shown. | Code | `IngestJobs.enqueue` |
| Several failed changes show nothing: removing a copy, renaming or deleting a deck, undoing a correction, accepting pending cards. | Code | `CopiesPanel`, `DeckHeader`, `DeckActions`, `IdentityNote`, `ImportPage` |
| There is no error boundary, so an error while drawing leaves an empty window. | Code | `App.tsx` |

## Scanner

| Issue | Sure | Where |
|---|---|---|
| The evidence for accuracy is a few small samples, recorded in comments and notes. The models, keypoint matching, the full chain and the live camera have no tests. | Code | `scans/recognition` |
| Scans accepted without a change are not marked as confirmed, so good results look unreviewed in the test data. | Code | `ScanImport.accept` |
| Reads still running when a session ends land in the next session, or in a new one named by the app. | Code | `LiveScanService`, `ScanSessions` |
| Two image downloads that hang can hold up all reading, because they use the general 10 minute limit. | Code | `ReferenceImages` |
| Names for the text reader are loaded once, so new cards are not matched by name until a restart. | Code | `CardRecognizer` |

## Documents and comments that are out of date

- `README.md`: the scanner section describes an older interface. It says Home shows the most valuable cards, asks for Node.js 20 while the locked packages need 22.22 or newer, and says to accept the certificate warning on the phone, which works for only about a minute.
- `frontend/src/api/types.ts`: scan scores of 60 and 30. The code uses 100 and 50.
- `card-tags.txt`: says labels are searched with `f:`. It is `otag:`.
- `LinkMethod`: says its order is the order the linker tries. It is not.
- `vite.config.ts`: says the backend can stay local. It listens on every interface.

## Not covered here

Many smaller points are described where they belong, in the page about that feature. Still unknown, and worth checking before a rebuild:

- How Cardmarket's two order exports ("Purchased Orders" and "Purchased Shipments") differ. The tests hold one layout.
- How the app behaves in a real iPhone browser when it goes offline or the camera is interrupted.
- Whether OpenCV builds for other platforms give the same scores as the one bundled with the Java library.
