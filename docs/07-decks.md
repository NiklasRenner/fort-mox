# Decks

This page covers how decks are stored, imported, exported, priced and checked, and what the deck page counts.

A rebuild must not get these wrong:

- A deck card is a Scryfall printing plus a finish on a board. It is not a Cardmarket listing. The listing is looked up each time, only for the price.
- Text import never guesses silently. Lines it cannot use are listed with a reason, and so are printings it replaced because the text named one it could not find.
- Moxfield's text has no commander heading. The commander is worked out from the order of the lines.
- The order in which a listing is chosen for the price is exact, and scanning uses the same choice.
- Checks only warn. Nothing stops you from saving an illegal deck.

## What is stored

### Table `deck`

| Column | Meaning |
|---|---|
| `id` | Number, also used in the backup |
| `name` | Trimmed; blank becomes "Untitled deck". Names need not be unique. |
| `format` | A format key, default `commander` |
| `description` | Free text or empty. The interface neither shows nor edits it. |
| `created_at`, `updated_at` | Moments; the deck list is sorted by `updated_at`, newest first |

### Table `deck_card`

| Column | Meaning |
|---|---|
| `deck_id` | The deck; deleting it deletes its cards |
| `board` | `commander`, `main` or `maybe` |
| `scryfall_id` | The printing. There is no foreign key. |
| `finish` | `nonfoil`, `foil` or `etched` |
| `quantity` | At least 1 |
| `added_at` | Moment |

One row per deck, board, printing and finish. Adding the same combination again adds copies to that row.

There is no sideboard. Sideboards and maybeboards are one board, `maybe`. A companion has no board of its own and goes to main.

A printing that Cardmarket does not sell can be in a deck. It then has no price. A printing that is missing from the Scryfall data shows under its listing's name, or as "Unknown card (Scryfall data not downloaded?)" without a listing. It gets no checks and does not count as owned.

Nothing about ownership is stored. Copies are not reserved for a deck, so two decks can both count the same copy.

## Text import

`DeckText.parse` reads the text without a database. `DeckImporter` then finds the cards.

### The line format

```text
[quantity[x] ] name [ (SET) [number] ] [ *F* | *E* | *other* ]...  [ #tags ]
```

The pattern, after tags are cut off:

```text
^(?:(\d+)\s*[xX]?\s+)?(.+?)(?:\s+\(([A-Za-z0-9]{2,8})\)(?:\s+([^\s*]+))?)?((?:\s+\*[A-Za-z]+\*)*)$
```

| Part | Rule |
|---|---|
| Quantity | Optional, default 1. `4`, `4x` and `4 x` work, `4xForest` does not. 0 is an error for that line. |
| Name | Everything up to the set. Brackets with a space inside stay part of the name. |
| Set | 2 to 8 letters or digits in round brackets, stored in lower case |
| Number | Any run without spaces or `*`: `135s`, `MRD-282`, `83★` |
| `*E*` | Etched. It wins if `*F*` is there too. |
| `*F*` | Foil |
| Other `*X*` markers | Ignored |
| ` #tag` | Cut off, from the first space followed by `#` and a character to the end of the line |

A name with a slash or two between spaces becomes `A // B`. Moxfield writes one slash, Scryfall two. A curly apostrophe becomes a straight one. Accents are not changed, so a name typed without its accents is not found.

### Headings and skipped lines

Each line is trimmed and handled in this order:

1. An empty line is skipped. It does not end a section.
2. A heading changes the board for the lines after it. A heading is letters and spaces only, optionally with `//` in front, a colon after it and a count such as `(15)`. Upper and lower case are the same.
3. A line starting with `//` or `#` is a comment.
4. Inside an `About` block, a line starting with "Name " is skipped.
5. Anything else is read as a card line.

| Heading | Board |
|---|---|
| Commander, Commanders | commander |
| Deck, Main, Mainboard, Main deck, Companion | main |
| Sideboard, Side, Maybeboard, Maybe, Considering | maybe |
| About, Tokens, Attractions, Stickers, Planes, Schemes | Recognised but ignored: the board stays as it was |

The last row skips only the heading, not the cards below it. Those lines are read and go to the board that was active.

A Commander heading is followed in every format, also where a deck has no commander. Other words are not headings. `Creatures` or `Lands (36)` on a line of its own is read as a card name and reported as not found. MTGO's `SB:` prefix is not understood either.

### Finding the printing

For each line:

1. With a set and a number: the printing with that set code and exactly that collector number. It must also be the card the line names. Names match when they are equal, when one is the front face of the other, or when both front faces are equal. Case does not matter.
2. Otherwise, or if step 1 finds nothing: by name (`Printings.byName`). The full name is tried first. If that fails and the name has no `//`, it is tried as the front face of a double-faced card.
3. Still nothing: the line is a problem, `No card called "..."`.

By name, the best printing is the first in this order:

1. in the set the line names,
2. paper before digital-only,
3. a printing you own,
4. not a promo,
5. has a picture,
6. newest release,
7. lowest Scryfall id, so the choice is stable.

Art Series, tokens, double-faced tokens and emblems are never used. Flavour names are not searched, though the search page does find them. The finish is not checked against the printing: `*F*` on a card without a foil is stored as foil.

### Finding the commander

This runs only for Commander and Duel Commander, and only when the text has no Commander heading (`DeckImporter.guessCommanders`). It looks at the found cards that stood before any heading. `a`, `b` and `c` are the first three, and "after" means later in the alphabet, ignoring case.

1. With fewer than two such cards, or when the first found card stood under a heading: no commander.
2. If `a` cannot be a commander: none.
3. If there are at least three, `b` can be a commander too, `a` is not after `b`, and `b` is after `c`: both `a` and `b` are commanders (partners).
4. If those cards add up to exactly 100 copies, or `a` is after `b`: `a` is the commander.
5. Otherwise: none.

The idea is that Moxfield lists the commander first and the rest by name, so the commander breaks the alphabet.

| First lines (made up) | Copies | Result |
|---|---|---|
| Zada, Arcane Signet, Brainstorm | 60 | Zada |
| Akiri, Zada, Arcane Signet | 60 | Akiri and Zada |
| Adeline, Arcane Signet, Brainstorm | 60 | None: the order is not broken |
| Adeline, Arcane Signet, Brainstorm | 100 | Adeline |

Lines that were not found do not count towards the 100.

Partners are only found when the second one breaks the alphabet. If it does not (Akiri, Ardenn, Azorius Signet), a list of 100 cards gets only the first as commander and the second goes to main. A shorter list gets none. Partners listed in reverse order also give only the first.

"Can be a commander" (`Printing.canBeCommander`) means the front face's type line has both "Legendary" and "Creature", or the rules text contains "can be your commander". Backgrounds are not included.

### Saving and the report

- The cards are added in the order of the text. The same printing and finish on the same board is added together.
- A new deck and an import into a deck each run in one transaction.
- Importing into a deck can replace its cards or add to them. The page has "replace" ticked; the API's default is to add.
- With "replace", the deck is emptied first. If no line can be read, it stays empty.
- When adding, a commander found in the text is added next to the one the deck has.

The report (`DeckImporter.Report`) has the deck id, the number of copies added (maybeboard included), and two lists with line number, original line and message:

| List | Messages |
|---|---|
| `problems` (left out) | Couldn't read this line; Quantity must be at least 1; No card called "..." |
| `notes` (added, worth a look) | Printing XYZ 1 not found, used ABC 7; Listed first, so taken as the commander |

A line that names no set gets no note about which printing was chosen. A line with a set but no number always gets the first note, even when a printing in that set was used: "Printing CMM not found, used CMM 703".

On the import page an empty name is made from the first line that starts with a number: the card's name up to a comma or a single slash, plus "deck", for example "Caesar deck". Without such a line it is "Imported deck". The format starts on Commander.

## Text export

`DeckText.format` writes Moxfield's text:

```text
1 Caesar, Legion's Emperor (PIP) 529 *F*
1 Demonic Tutor (STA) 90 *E*
1 Dollmaker's Shop / Porcelain Gallery (DSK) 4
3 Mountain (PIP) 323

SIDEBOARD:
1 Grave Pact (CMD) 85
```

- Order: commanders, main, maybe; by name inside each, ignoring case.
- Set codes are in upper case. Double-faced names use one slash. `*F*` and `*E*` come last.
- There is no commander heading, because Moxfield has none. The maybeboard goes under `SIDEBOARD:` after an empty line. The empty line is left out if nothing comes before it.
- Every line ends with a line break.

Not every deck comes back the same. The commander must be found again by the rules above. An unfinished deck whose commander is first in the alphabet comes back without one, and the second of two partners can end up in main.

## Which listing gives the price

`Printings.listings` picks one Cardmarket listing per printing and finish. `ScanImport` uses the same choice for cards that go into the collection.

A listing is a candidate when:

- it is a Magic product,
- it is this printing (`product.printing_id`), or it has no known printing and borrows this printing's art (`product.scryfall_id`),
- its own `finish` is empty (it sells every finish) or equal to the asked finish.

The best candidate is the first in this order:

1. a listing of only that finish before one that sells every finish,
2. a listing that is this printing before one that only borrows its art,
3. one that has ever had a trend in that finish (etched counts as foil),
4. one without a special foil treatment,
5. visible before hidden,
6. lowest listing id.

Reason for rule 2: a Great Furnace from The List was priced as a foil-only Secret Lair listing that borrows its art.

Rule 3 reads `price_evidence`, which says whether there was ever a price, not whether there is one today.

The value is then `Valuation.copyValue` of that listing (see [Prices](05-prices-and-collection-value.md)). Foil and etched both use the foil value, with the usual fallback to the other finish. No candidate means no price and no link to a card page. If the choice is a hidden listing, the deck links to its card page but shows no price, because `CatalogRepository.summaries` leaves hidden listings out.

A listing's `finish` can also be the name of a special foil, such as `silverfoil`. A deck only knows `foil`, and the two are not equal. A foil printing whose foil is sold only by such a listing therefore gets no listing and no price. In December 2026 this was so for 358 printings. Adding such a listing from search is refused with 400 ("Unknown finish silverfoil").

## Formats and checks

Formats: Commander, Duel, Modern, Pioneer, Standard, Legacy, Vintage and Pauper. The API also takes `edh`, `dc`, `duelcommander`, `duel commander` and `std`. An unknown format is refused with 400.

All checks are worked out on every read in `DeckService.view`. They come from Scryfall's legalities as stored in the last card download.

| Check | Formats | Rule | Warning |
|---|---|---|---|
| Legal | All | Scryfall says `legal` or `restricted`. Unknown gives no warning. | Not legal in ... |
| Banned commander | Duel | Scryfall says `restricted` and the card is on the commander board | Banned commander in Duel |
| Colour identity | Commander, Duel | The card has a colour none of the commanders has | Outside the commander's colour identity |
| Singleton | Commander, Duel | More than one copy of the card on commander and main together, over all printings and finishes | More than one copy in a singleton deck |

Details:

- Banned and "not legal" give the same warning.
- Scryfall uses `restricted` for cards Duel Commander bans only as commander. They are fine in the deck.
- When the card data is stored, a card that Scryfall calls `legal` in Duel but `not_legal` in Vintage and also in Commander is made not legal in Duel. This catches digital-only and acorn cards (`ScryfallCardMapper.legalities`).
- The colour check needs a commander with a known identity. The identity of several commanders is taken together. A colourless commander makes every coloured card a warning.
- The singleton check skips type lines that start with "Basic" and cards with the text "A deck can have any number of cards named".
- The legality and colour checks also run on the maybeboard. The singleton check does not count it or mark it.

Size is shown, not checked: Commander and Duel show `n/100`, with how many are to go or too many. With cards on the maybeboard, their number is shown instead of that hint. Other formats show only the number.

Game changers (Scryfall's list for Commander) get a bolt. The count is the number of rows on commander and main, in any format. There is no limit on them.

Not checked: that the commander may be one, that two commanders may be partners, deck size, four copies in 60-card formats, one copy of a restricted card in Vintage, sideboard rules, and companions. The ban of Lutri as companion is known only to the card page.

## The deck's numbers

`DeckService.summary` leaves the maybeboard out, apart from its own count.

| Number | Rule |
|---|---|
| Cards | Copies on commander and main |
| Value | Unit value times copies; cards without a price count as 0 |
| Owned | Copies covered by the collection in any printing and finish |
| Missing value | Unit value times the copies not covered, in the printing the deck names |
| Colours | The commanders' identity in the order WUBRG; empty is shown as colourless |
| Picture | The first commander's art, else the first card's |

### What you own

Ownership uses `owned_item`, so copies from refunded orders do not count.

- Any printing: owned copies of the card (oracle id), any finish.
- This printing: owned copies of the exact printing, any finish. A copy whose listing only borrows a printing's art counts for that printing.

Copies are handed out to the rows in order (commander before main, then by name), so two rows of the same card cannot both use one copy. With 3 Forests owned and rows of 4 and 2, the first row gets 3 and the second 0. The "any printing" count is made in the backend; both bars on the page are made by `ownership` in `lib/deck.ts` with the same rule.

A ring in the list marks a card of which you own no copy at all. A card you own partly has no mark, but its missing copies are in the numbers. The list of missing cards also has only cards with no copy, at most 6, highest value times copies first.

"Show the missing cards in search" opens the search with `deck:<name> !is:ownedcard`. `deckTerm` puts the name in quotes when it has spaces or one of `( ) & | !`, and uses the deck's id when the name is empty, has a double quote, or starts or ends with a space. The `deck:` search takes a name in any case or an id, leaves out the maybeboard, and covers all decks with that name.

### Curve and types

| Count | Rule |
|---|---|
| Mana curve | Copies by mana value 0 to 7+, on commander and main, without lands. A card without a mana value is left out. Fractions are rounded down. |
| Average mana value | Same cards, weighted by copies, exact values |
| Card types | Main board only, without the commander |

A card belongs to one type, decided by the front face. If the type line contains Land it is a land. Otherwise the first match in this order counts: Creature, Planeswalker, Battle, Instant, Sorcery, Artifact, Enchantment, else Other. An artifact creature is a creature, and Dryad Arbor is a land.

Double-faced cards count by the front face. If the back face is another type, that type gets a second number: 30 Islands and 3 cards with a land on the back show as "30 (33)" lands. For the curve, a spell with a land on the back is a spell.

## Changing a deck

| Action | What happens |
|---|---|
| New deck | "Untitled deck", Commander, empty |
| Add a card | Search for at least 2 characters, one result per card, first 8, Enter takes the first. One copy goes to the main board, in the printing the search shows (normally the newest with a picture). |
| Change copies | Buttons, a number field, or `+` and `-` in the list. The minus button and key stop at 1; the field accepts 0, which removes the card. |
| Change printing | Every paper printing, newest first. The finish is kept if the new printing has it, else its first finish is used. |
| Change board | Deck or Maybe, and Commander if the card can be one or already is |
| Delete deck | Asked once in the menu, then gone |

- A card added from search is a listing. The deck gets that listing's printing. The finish is the listing's own if it has one, else the printing's first in Scryfall's list. A listing without a printing is refused.
- Changing board, printing or finish deletes the row and adds a new one, so its id changes. If that combination is already on the board, the two are merged.
- Setting a commander on the page first moves every other commander to main, then moves the card. These are separate requests. The API itself allows any number of commanders. Two commanders can come from a text import or from adding scans as a deck.
- `PUT /api/decks/{id}` replaces name, format and description together. A field that is left out goes back to its default.
- Every change sets `updated_at`.

In the list, arrow keys move, Delete removes and Escape closes the side panel. With nothing picked, the side panel shows the commander, else the first card. On a phone the panel is a sheet that opens only on a tap.

## Grouping and sorting

Group by type (default) gives: Commander, Creatures, Planeswalkers, Battles, Instants, Sorceries, Artifacts, Enchantments, Lands, Other, Maybeboard. "None" gives Commander, Cards, Maybeboard. Empty groups are left out.

| Sort | Rule |
|---|---|
| Name (default) | By name |
| Mana value | Lowest first, then name. Unknown counts as 99. Lands have 0, so they come first. |
| Price | Value times copies, highest first, then name; unpriced last |

The browser remembers both choices for all decks (`deck.groupBy`, `deck.sortBy`).

The list has 1 to 3 columns, each at least 380 px wide. Type groups are never split, and `splitColumns` finds the split in which the tallest column is as short as possible. Without groups the list runs on from column to column (`flowColumns`).

## Backup

| File | One line per | Fields |
|---|---|---|
| `decks.jsonl` | Deck | id, name, format, description, created |
| `deck-cards.jsonl` | Deck card | deck id, board, Scryfall id, finish, quantity |

Lines have a fixed order: decks by id, cards by deck, board, Scryfall id and finish. Row ids, the time a card was added and the time a deck was last changed are left out on purpose, so a backup changes only where a deck did. Card names are not in it.

The two files are left out when there are no decks or no deck cards. A restore replaces all decks and keeps their ids. "Last changed" becomes the creation time, so the deck list can be in another order afterwards. The first backups had the cards inside the deck's line and are still read.

## Endpoints

All are under `/api/decks`. Bad input answers 400 and an unknown deck or card 404, each with a message.

| Request | Use |
|---|---|
| `GET /`, `GET /{id}` | All decks or one, with cards, checks and summary. The list has the full decks. |
| `POST /`, `PUT /{id}`, `DELETE /{id}` | Make (201 with the id), change, delete (204) |
| `POST /import` | New deck from text |
| `POST /{id}/import` | Text into a deck; `replace` |
| `GET /{id}/export` | Plain text |
| `POST /{id}/cards` | Add by `scryfallId` or `idProduct`; default 1 copy on main; 201 with the row's id |
| `PATCH /{id}/cards/{cardId}` | Change; fields left out stay; quantity 0 removes |
| `DELETE /{id}/cards/{cardId}` | Remove |
| `GET /printings/{oracleId}` | Paper printings, newest first |

## Where it is in the code

- `decks/DeckText`: the text format, both ways.
- `decks/DeckImporter`: finding cards and commanders, the report.
- `decks/Printings`: printings, choice of listing, owned copies.
- `decks/DeckService`: prices, checks, summary, edits.
- `decks/DeckRepository`: the two tables.
- `web/DeckController`: endpoints.
- `catalog/CardQuery`: format keys and other names for them.
- `V27__decks.sql`: the tables.
- `sync/UserDataSnapshot`: backup and restore.
- `frontend/src/lib/deck.ts`: groups, sorting, columns, curve, types, ownership.
- `frontend/src/lib/useDeck.ts`: saving changes in order.
- `frontend/src/pages/DecksPage.tsx`, `DeckPage.tsx`, `DeckImportPage.tsx`: the pages.
- `frontend/src/components/deck/`: list, side panel, statistics, add field, import and export.

## Tests that pin this behaviour

- `DeckTextTest`: `readsAMoxfieldExport`, `readsOtherCommonFormats`, `writesMoxfieldsFormatAndReadsItBack`.
- `EndToEndTest.decksImportMoxfieldTextAndExportItBack`: import, report, checks, Duel, search by deck, merging, backup.
- `ApiAnswersTest.decks`: defaults, messages, 400 and 404.
- `deck.test.ts`: groups, curve, types, columns, ownership, warnings.
- `decks.test.tsx`: the pages, keyboard, commander swap, import and export.
- `ScanImportTest`: `theListingThatIsThePrintingWinsOverOneThatBorrowsItsArt`, `aListingPricedInTheFinishWinsAmongArtBorrowers`, `scannedCardsGoIntoTheCollectionAsTheirListing` (a listing of only that finish wins), `scansCanAlsoBecomeADeck`.

Not tested: finding two partners, the 100-card rule, and the last three steps of the listing order (special foil, hidden, lowest id).
