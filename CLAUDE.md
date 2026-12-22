# Notes for coding agents

Read README.md first: it has the architecture, package map and data flow.

- Backend: Java 21, Spring Boot 4, plain SQL through `JdbcClient` (no JPA), SQLite, Flyway. Jackson 3 (`tools.jackson.*`).
- Keep the package boundaries: feature packages (`ingest`, `orders`, `prices`, `catalog`, `collection`, `decks`, `scans`, `sync`)
  hold logic and SQL; `web` holds controllers only. Parsing stays in pure classes with unit tests.
- New file type to import: add a `FileKind`, teach `FileSniffer` to recognise it, implement `FileImporter` in its
  feature package. Ingest, dedupe by hash and the upload/scan UI then work for it with no other changes.
- Schema changes: new `backend/src/main/resources/db/migration/V<n>__<what>.sql`. Never edit an existing migration.
- Money is always integer euro cents, in the database and in JSON. The frontend formats it (`lib/format.ts`).
- The `product` table is derived: rebuilt by `CardLinker` from the rule classes in `catalog/linking`. Don't write to
  it anywhere else. A rule for particular sets is an entry in `linking-rules.yaml` (kind + sets + matchOn), not a set
  code in Java; a new kind of rule is a `SetRules.Kind` plus its code. A table the rules newly read goes into
  `LinkFingerprint`, or startup won't re-link when it changes. Rules read prices only through `price_evidence`
  (ever priced non-foil / foil), never `price_point`, so a normal price guide doesn't trigger a re-link. New link methods go in `LinkMethod` (with certain / samePrinting) and `frontend/src/lib/linkMethod.ts`.
  Name normalisation and token/non-card detection live only in `CardNames`; special foils (Scryfall promo_types) in `Treatments`.
  Rules set `finishes` only; `foil_only` is derived from it once in `Finishes.setFlags`. Every link must set
  `link_method` and a `link_note` saying why; user corrections go in `link_override`, never in `product`.
- Prices: the README's "How it works" has the three layers (pipelines → derived data → read side); keep to them.
  A card's value per finish is defined only in the `product_price` view (`value`, `value_foil`); which finish a copy
  uses only in `prices/Valuation` (mirrored by frontend `lib/value.ts`). Never write a trend/low formula or a
  foil fallback anywhere else: read the view, `current_price` (today and the RECENT comparison date) or call
  Valuation. Every "change" takes its dates from `prices/PriceDates` (a `Window`), never its own day count.
- Long background work (imports, rebuilds) runs inside `try (var t = activity.start("…"))` (`shared/Activity`), so
  /api/status lists it and the UI shows "Updating data…". Write transactions start IMMEDIATE and wait up to 10 min
  for the write lock (`config/DatabaseConfig`); reads never wait (WAL). The frontend client retries while the backend
  isn't listening yet.
- Never store seller names or addresses from order CSVs.
- New user data (anything that can't be downloaded again) must be added to `sync/UserDataSnapshot` export *and*
  restore, with the round trip covered by `EndToEndTest.backupSnapshotRestoresExactly`, or backups will miss it.
  The one exception is Scan page photos (`scans` package, `data/scans`): image files too big for the git backup,
  kept as a dataset folder with `labels.jsonl` rewritten on every change. The live scanner saves every frame there
  too (source live, guess, confirmed): keep that, it is how recognition gets test data.
- Card recognition (`scans/recognition`) runs in the backend JVM: ONNX Runtime for the embedding model, OpenCV
  (openpnp, natives bundled) for SIFT. No Python. Change the model or its preprocessing only together with
  `ModelFiles.MODEL_VERSION`, which names the index file, so the index is rebuilt. Thresholds are in `CardRecognizer`.
- Text boxes whose value lives in the URL use `components/SyncedInput` (binding them straight to the URL drops letters).
- Frontend: all HTTP goes through `src/api/client.ts`; JSON types in `src/api/types.ts` mirror the backend records.
- UI: build screens from `components/ui` (Button, Panel, PageHeader, Badge, Segmented, Field, Carousel) and the tokens at the
  top of `styles.css` (`--space-*`, `--text-*`, `--control-h*`); no one-off sizes or colours. Every page starts with
  `PageHeader` (Home is the exception: its headline is the collection value); one primary button per screen.
  The look is "Ember": a quiet warm near-black interface with few boxes, and colour that comes from the cards.
  `components/PageArt` puts the art of what the page is about behind its top (one per page at most; pages that aren't
  about a card take a fixed one from `lib/pageArt.ts`). Scryfall's rules for its pictures: never blur, recolour or
  distort them, and cropped art without the whole card needs the artist and "© Wizards of the Coast" on the same screen
  (`PageArt` writes it from `artist`). One set of colours on every page (tokens in `styles.css`):
  `--accent` (orange) = the main action, links, charts, needs attention; `--chosen` (deep ember) = the tab, option, filter
  or row that is on; `--control` = every other button and select; `--field` = what you type in; `--box`
  (`<Panel tone="box">`) = the one see-through box, for things you work in. Never style a button or box for one page, and
  no plain grey, black or white. Pale blue = foil only; `--up`/`--down` = gains/losses,
  success/failure and legal/banned (`--restricted` yellow and `--game-changer` blue only there). Never tell things apart by colour alone: changes in value go through `trendClass` or `Change`,
  which add an arrow to the sign. Fonts are self-hosted in `public/fonts`: Geist for everything including numbers,
  Grenze (`--name`) only for the wordmark, page titles, card and deck names. No uppercase labels, no ornaments.
- A page in `pages/` loads data and puts parts together; its parts live in `components/deck`, `components/card` and
  `components/scan`. Shared bits: `useTask` (busy / error around a button), `useCopied`, `useRefreshDeck`, `plural`.
- Changed behaviour gets a test: `AppTest` for the API, `openApp` (`frontend/src/test/app.tsx`) for a page.
- Run `./gradlew test` (backend) and `npm test && npx tsc -b` (frontend) before committing.
- Before and after changing linking rules or query SQL, compare `tools/snapshot.py` recordings on real data.
