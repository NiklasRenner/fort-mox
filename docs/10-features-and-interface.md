# Features and interface

This page describes everything the user can see and do in Fort Mox, page by page, and how the interface behaves. It covers `frontend/src`. The rules behind the screens are in other files: [search syntax](06-search.md), [decks](07-decks.md), [scanner](08-scanner.md), [prices and collection value](05-prices-and-collection-value.md), [imports](03-import-pipelines.md) and [backup](09-backup-and-restore.md).

What a rebuild must not get wrong:

- One Cards page serves both the collection and the whole catalogue. The search, filters, sort and scope live in the address, so a view can be linked, bookmarked and returned to.
- The interface never works out a card's value. It shows the backend's `value` and `valueFoil`, and only picks which finish applies.
- Requests wait and retry for up to 3 minutes while the backend starts, and a banner says so. A slow start must not look like a broken app.
- The phone is not a shrunken desktop. The card page, deck page and scanner have their own phone behaviour (bottom sheets, tabs, bigger targets).
- Scanned cards never go straight into the collection. They wait on a list until the user has gone through it.
- Nothing is told by colour alone. Gains and losses always carry a sign and an arrow.

## Contents

1. [Feature checklist](#feature-checklist)
2. [Addresses](#addresses)
3. [The frame around every page](#the-frame-around-every-page)
4. [Page by page](#page-by-page)
5. [Main flows, step by step](#main-flows-step-by-step)
6. [Client state](#client-state)
7. [Card images](#card-images)
8. [Formatting rules](#formatting-rules)
9. [The look](#the-look)
10. [Phone and desktop](#phone-and-desktop)
11. [Accessibility](#accessibility)
12. [Browser workarounds and why they exist](#browser-workarounds-and-why-they-exist)

## Feature checklist

Tick these off in a rebuild. "Where" is the page or the component that shows it.

### General

| ✓ | Feature | Where | Notes |
|---|---|---|---|
| ☐ | Five tabs (Home, Cards, Decks, Market, Scan) and a gear for Settings | Top bar | The open one has a filled shape. |
| ☐ | Pressing the tab you are on scrolls to the top | Top bar | On Cards it also clears the search and filters, because the tab links to plain `/cards`. |
| ☐ | Logo goes to Home | Top bar | Not a Tab stop. Under 640 px only the mark shows, not the name. |
| ☐ | Top bar is clear over the art and turns to glass once scrolled more than 8 px | Top bar | |
| ☐ | "Waiting for the backend to start…" | Banner | While requests cannot reach the backend. |
| ☐ | "Updating data: … Pages may be slow until it's done." | Banner | Names the oldest running job, and "(+2 more)" when several run. |
| ☐ | Everything shown refreshes when background work ends | Banner | |
| ☐ | Another page starts at the top; back and forward return to the old place | Everywhere | See [scrolling](#scrolling). |
| ☐ | Credit line for Scryfall, Cardmarket and Wizards of the Coast | Footer | On every page except the live scanner. |
| ☐ | "Nothing here." for an unknown address | Everywhere | |
| ☐ | Art behind the top of a page that fades when it changes | Most pages | See [page art](#page-art). |
| ☐ | Loading line with a spinner, error box "Something went wrong." plus the reason | Everywhere | Some pages have their own words, such as "Opening the fort…" and "Shuffling up…". |

### Home

| ✓ | Feature | Where | Notes |
|---|---|---|---|
| ☐ | Collection value as the headline | Home | With card count, printing count (a link to Cards) and the date of the prices. A printing here is a listing in one finish. |
| ☐ | Paid, gain since bought, change since about a month ago | Home | Each opens Cards sorted to match. |
| ☐ | Value over time chart | Home | Only with 2 or more points. Estimated days are dashed. |
| ☐ | Recently added: 6 cards | Home | "See all" opens `/cards?sort=added`. |
| ☐ | Rising this month: up to 6 cards | Home | Only cards worth at least 1 € each that rose. Hidden when there are none. |
| ☐ | First-run state "Your fort is empty" | Home | With an *Import files* button. |

### Cards

| ✓ | Feature | Where | Notes |
|---|---|---|---|
| ☐ | Owned / All cards switch | Cards | Owned is the default. |
| ☐ | Search as you type | Cards | Sent 300 ms after typing stops. Focused when the page opens, cursor at the end. |
| ☐ | Syntax help with examples you can press | Cards | Pressing an example replaces the search. Also lists every `otag:` label that has cards, with the count in the tooltip. |
| ☐ | Filters: value, release year, rarity | Cards | They edit the search text. Quick buttons for common ranges. |
| ☐ | Filters for your own copies: bought between, finish, gained or lost | Cards, Owned | Stored in the address, shown as chips you can remove. |
| ☐ | Number of active filters on the Filters button | Cards | The panel starts open when a filter is active. |
| ☐ | Clear button | Cards | Clears the search and the copy filters, keeps scope, sort and view. |
| ☐ | 10 sorts for your cards, 5 for all cards | Cards | See [sorts](#sorts). |
| ☐ | One per card / Every printing | Cards | Works in both scopes. |
| ☐ | Grid / Table | Cards | Remembered in the browser. |
| ☐ | Totals for what is shown | Cards | Value, paid and gain only appear while a search or filter is on and something is shown. |
| ☐ | "3 owned" on cards you have | All cards | Counted per printing, or per card in "One per card". |
| ☐ | Show more | All cards | 60 at a time. The backend stops at 200. Owned shows everything at once. |
| ☐ | Moving line under the controls while a search runs | Cards | The old results stay visible meanwhile. |

### Card tile (Home, Cards, Card data)

| ✓ | Feature | Where | Notes |
|---|---|---|---|
| ☐ | Picture, name, set, price, change in a month | Tile | Everything sits under the picture, nothing on it. |
| ☐ | ×n when you have more than one | Tile | |
| ☐ | Foil star ✦, or ✧ for etched, after the name | Tile | Its name ("Surge foil") shows on hover, focus or tap. A tap does not open the card. |
| ☐ | Turn-over button on double-faced cards | Tile | Does not open the card. |
| ☐ | Mark for doubtful art: "Variant", "≈ Art", "No art", "Banned" | Tile | In front of the set name, with the reason in the tooltip. A card matched through a twin set also borrows its art, but counts as certain and has no mark. |
| ☐ | Placeholder when there is no picture | Tile | Name, set, and "No image" or the notice for the seven cards withdrawn in 2020. |

### Card page

| ✓ | Feature | Where | Notes |
|---|---|---|---|
| ☐ | Large picture you can turn by drag, click, tap, Enter or Space | Card page | Single-faced cards turn to their printed back. |
| ☐ | Foil shine on the picture | Card page | Follows the Normal / Foil choice. |
| ☐ | Name, mana cost, type, power/toughness or loyalty per face, rules text with symbols, flavour text, artist | Card page | |
| ☐ | "Printed as …" for crossover cards | Card page | |
| ☐ | Set name links to all cards in that set | Card page | By set code (`s:cmm`), else by exact name (`s="Kaldheim"`). |
| ☐ | Special foil named in the line under the name | Card page | For example "✦ Fracture foil". |
| ☐ | "Does" labels link to cards that do the same | Card page | `otag:` searches. |
| ☐ | Legality in 8 formats, with restricted, game changer, banned commander, banned companion | Card page | Phones list only the formats where it can be played. |
| ☐ | Price and collection summary with jump links | Card page, not on phones | |
| ☐ | Links to Scryfall and Cardmarket | Card page | The Cardmarket link is built from the app's own product id. |
| ☐ | Trend, low, 7-day and 30-day average; pick one to chart it | Prices | |
| ☐ | Normal / Foil choice, struck out with a reason when there is none | Prices | |
| ☐ | Range 30d, 90d, 1y, All, with the change over that range | Prices | Starts at All and trend. |
| ☐ | "You paid" line in the chart | Prices | Average over your copies in that finish that have a price. |
| ☐ | All printings in a row, yours first with ×n | Printings | Only when there is more than one. |
| ☐ | Cardmarket listings of this printing | Listings | Only when Cardmarket splits it by finish. |
| ☐ | Your copies: quantity, finish, condition, date, paid, change | Your copies | The date links to the order. |
| ☐ | Order lines that are not in the collection, with the reason | Your copies | Refunded, Never received, Not added, Removed, Not decided. |
| ☐ | Add a copy by hand | Your copies | |
| ☐ | Change a quantity in place | Your copies, not on phones | Saved when you leave the box. |
| ☐ | Remove a copy | Your copies | At once, with no question. |
| ☐ | "Wrong printing?" and a picker, "Undo" for a pin | Under the picture | On phones only when the match is unsure. |

### Decks

| ✓ | Feature | Where | Notes |
|---|---|---|---|
| ☐ | Deck tiles with commander art, colours, count, value, % owned, last change | Decks | |
| ☐ | New deck in one press | Decks | Made as "Untitled deck" and opened. |
| ☐ | Import from pasted text | `/decks/import` | The name is guessed from the first card. |
| ☐ | Report of lines left out and lines worth a look | After an import | |
| ☐ | Rename by pressing the name, change format in the header | Deck | |
| ☐ | Cards, curve, average mana value, game changers, value on one line | Deck | |
| ☐ | Add a card by search, Enter takes the first result | Deck | |
| ☐ | Group by type or not, sort by name, mana value or price | Deck | Remembered in the browser. |
| ☐ | 1 to 3 columns depending on the room | Deck | |
| ☐ | Marks: ✦ foil, ✧ etched, bolt game changer, ○ not owned, ! breaks a rule | Deck list | Each with a tooltip. |
| ☐ | Side panel for the chosen card: finish, printing, board, copies, remove | Deck | A bottom sheet on phones. |
| ☐ | Keyboard control of the list | Deck | See [keys](#keys). |
| ☐ | Stats: curve, card types with back faces, what you own | Deck | |
| ☐ | "Show the missing cards in search" | Deck stats | |
| ☐ | Export as text with a Copy button | Deck menu | |
| ☐ | Import into a deck, replace or add | Deck menu | Replace is ticked by default. |
| ☐ | Delete a deck in two steps | Deck menu | "Delete deck…", then "Delete for good" or "Keep the deck". |

### Market

| ✓ | Feature | Where | Notes |
|---|---|---|---|
| ☐ | Rising and falling lists, up to 24 each | Market | Over about a week. |
| ☐ | Era, finish and minimum value | Market | Starts at Modern era, non-foil, 1 €. Not remembered and not in the address. |

### Scan

| ✓ | Feature | Where | Notes |
|---|---|---|---|
| ☐ | Named sessions: start, continue, end, replace with a new one | Scan | |
| ☐ | Number of cards waiting | Scan | |
| ☐ | Build, pause and resume the card index, with time left | Scan, Settings | Hidden on Scan once complete. |
| ☐ | How to trust the PC's certificate | Scan, Settings | Hidden when opened on `localhost`. |
| ☐ | Full-screen camera that takes a picture by itself | Live scanner | |
| ☐ | Tick, white flash and buzz per shot; four different sounds | Live scanner | |
| ☐ | Strip of the last 6 cards with a ring per outcome, ×2 for a repeat | Live scanner | |
| ☐ | Light button, "too dark" hint, lens choice, take a picture now | Live scanner | Light and lens show only when the phone offers them. |
| ☐ | Five-step flow to add scans | Add scanned cards | Scans, Fix, Finishes, Already owned, Deck & add. |
| ☐ | Save the scans as a new or existing deck too | Add scanned cards | |
| ☐ | Delete a session in two steps | Add scanned cards | |

### Settings

| ✓ | Feature | Where | Notes |
|---|---|---|---|
| ☐ | Drop files or whole folders, or press to choose | Import | |
| ☐ | Let the PC read a folder itself | Import | |
| ☐ | Live progress and a result per file | Import | |
| ☐ | "Add n cards to your collection?" | Import | Also shown on a later visit while anything is undecided. |
| ☐ | Download today's prices, refresh card data | Import | |
| ☐ | Facts about the data, list of imported files | Import | |
| ☐ | List of orders and what they cost | Orders | |
| ☐ | One order with its lines; mark refunded or never received, with a note; undo | Order | |
| ☐ | How cards were matched, which of yours are unsure, all expansions | Card data | |
| ☐ | Set up a backup with a key you can copy | Backup | |
| ☐ | Back up now, state, versions, restore, disconnect | Backup | |
| ☐ | Sleeve tag for test photos | Scanner | Remembered per device. |

## Addresses

The routes are in `App.tsx`. All pages sit inside `Layout` except the live scanner.

| Address | Page | Parameters |
|---|---|---|
| `/` | Home | |
| `/cards` | Cards | See below. |
| `/card/:id` | Card page. `id` is the Cardmarket product id. | `#prices` and `#copies` jump to a panel. |
| `/decks` | Decks | |
| `/decks/import` | Import a deck | |
| `/decks/:id` | One deck | |
| `/market` | Market movers | |
| `/scan` | Scan | |
| `/scan/live` | Live scanner, full screen | `?debug` adds the measured movement to the status text. |
| `/scan/add` | Add scanned cards | `sessions=3,4`: the sessions to show. `earlier` stands for scans made before sessions existed. |
| `/settings/import` | Import | |
| `/settings/orders` | Orders | |
| `/settings/orders/:id` | One order | |
| `/settings/card-data` | Card data | |
| `/settings/backup` | Backup | |
| `/settings/scanner` | Scanner settings | |
| anything else | "Nothing here." | |

Parameters of `/cards` (`CardsPage`, `lib/collectionFilter.ts`, `lib/cardsView.ts`):

| Parameter | Values | Meaning when missing |
|---|---|---|
| `q` | Search text | No search |
| `scope` | `all` | Owned |
| `all` | `1` = every printing | One per card |
| `sort` | `value`, `valueAsc`, `name`, `newest`, `set`, `gain`, `gainPct`, `change`, `copies`, `added` | Owned: `value`. All cards: `name` with a search, else `newest`. |
| `finish` | `foil`, `nonfoil` | Any |
| `from`, `to` | `yyyy-MM-dd`, both inclusive | No limit |
| `gain` | `up`, `down` | Any |

A sort the chosen scope does not have falls back to the default without changing the address. The copy filters (`finish`, `from`, `to`, `gain`) also stay in the address in All cards, where they do nothing, and apply again after switching back. Changes on this page replace the current history entry, so Back leaves the page instead of undoing one filter at a time.

Redirects, all replacing the history entry:

| Old address | Goes to |
|---|---|
| `/settings` | `/settings/import` |
| `/import`, `/orders`, `/orders/:id`, `/card-data`, `/backup` | The same page under `/settings` |
| `/search?…` | `/cards?…&scope=all`. Old sort names are translated (`PRICE_DESC` becomes `value`), unknown ones dropped (`searchToCards`). |
| `sort=bought` on `/cards` | Read as `added`, the address is not rewritten |

## The frame around every page

`Layout` draws the top bar, the banner, the page and the footer. The bar sticks to the top.

**The banner** (`BackendBanner`) has two messages:

1. "Waiting for the backend to start…" while any request is being retried because nothing answers.
2. "Updating data: …" while the backend reports busy work. The page stays usable.

It asks `/api/status` every 15 seconds, and every 3 seconds while there is work. When the work ends it marks everything except the status as out of date, so the open page reloads its data. Work that starts and ends between two checks is not noticed.

**Settings** has a side menu with a short hint under each item. Under 960 px the menu becomes a row and the hints disappear.

**Page headers** hold a back link where there is one, the title, a muted line saying what the page is for, and the actions on the right. Home is the exception: the collection value is its headline, and its "Home" title exists only for screen readers.

## Page by page

### Home (`HomePage`)

Purpose: the collection at a glance. In order: value headline, three figures, chart, Recently added, Rising this month.

- *Paid* counts only copies with a known price that also have a value today. *Gain* compares the same copies' value today with that, so other copies do not distort it. The *Paid* figure opens Cards sorted by value, because there is no sort by price paid.
- The third figure is labelled "Since 20. nov. 2026", with the date of the older price guide. A copy without a value on that date counts at today's value, so it adds no change.
- *Recently added* goes by the date the copy was acquired, newest first, then by the copy added last (`lastAdded`). It is not the time the copy was entered.
- *Rising this month* shows collection rows (printing plus finish) worth at least 100 cents a copy with a positive change, biggest percentage first.

States: "Opening the fort…" while loading; an error box if the summary or the collection fails; nothing at all if only the chart fails; the first-run text when the collection has 0 cards.

### Cards (`CardsPage`)

Purpose: one browser for your cards and all cards. In order: header with the scope switch; search box and *Syntax*; *Filters*, sort, printings and view; panels that are open; chips; totals; results.

**How Owned works.** The whole collection is loaded once. With a search, the backend answers which product ids match (`/api/cards/owned-matches`), and the browser filters, groups, sorts and adds up. All cards instead asks the backend for the first n results. The collection is loaded in that view too, to mark what you own.

**One per card, for owned cards** (`groupByCard`): all printings and finishes of a card become one row. Quantities, value, paid and gain are added. The value of one copy is the average over the copies that have one. The picture is the most valuable printing, except that a `deck:` search shows the deck's own printing when you own it. The row counts as foil only when every copy is. The month's change is left out when any valued copy had no value a month ago.

#### Sorts

| Sort | Order | All cards too |
|---|---|---|
| Value: high to low | Grid: the price on the tile. Table: the row's total value. | Yes |
| Value: low to high | One copy's value, cards without a value last | Yes |
| Name | Alphabetical | Yes |
| Newest printing | Release date, then name | Yes |
| Set | Set name, then name | Yes |
| Biggest gain (€) | Gain on copies with a known price | |
| Biggest gain (%) | The same in percent | |
| Moving this month | Percentage change, highest first | |
| Most copies | Quantity, then name | |
| Recently added | Newest acquired copy, then the one added last | |

The grid and the table differ for "Value" on purpose: nine cheap copies should not stand above one dear card in a grid that shows the price of one (`gridSorters`).

In All cards, sorting by value leaves out cards without a price, and the page says so. With One per card it adds "Each card at its cheapest printing."

**Filters panel.** Value, release year and rarity are read from the search text and written back into it (`lib/searchQuery.ts`). Example: choosing Rare and Mythic gives `(r:rare | r:mythic)`, and a value of 2,50 to 10 gives `p:2.5-10`. The rest of the text is kept as typed. Rules:

- Only plain terms at the top level are recognised. Negated terms, and terms inside other groups, are left alone.
- If the search has an "or" at the top level, the panel shows no filters, and adding one wraps the old text: `a or b` becomes `(a or b) r:rare`.
- Only complete 4-digit years are written.
- Quick buttons: Under 1 €, 1–10 €, 10 €+, 50 €+; This year, Last 2 years, Before 2003 (up to 2002).

The panel for your own copies has quick ranges This year, Last year, Last 30 days, Last 90 days. A date range narrows a row to the copies bought in it and recomputes its quantity, value and paid. *Gained* and *Lost* leave out rows without a purchase price or a value, and rows with a gain of exactly 0. In All cards a sentence says these filters need Owned.

**Tables.** Owned: Card (with a sliver of art), Set, Qty, Each, Value, Paid, Gain, Month. All cards: Card, Set, Rarity, Released, Value, Owned. A foil row has a "Foil" badge and a merged row says "3 printings". The whole row opens the card, and the name is a real link. Tables scroll sideways in their box when too wide.

**Totals.** For example "12 of 340 cards · 19 copies". The word is "printings" in Every printing.

States: "Searching your cards…", "Searching…"; the backend's own words when the search cannot be read; "You have no cards yet…" with a link to Import; "None of your cards match…"; "No cards found."

### Card page (`CardPage`)

Purpose: everything about one Cardmarket listing and the card it is.

In order: picture | card text | facts; printing picker when open; prices; printings; listings; your copies.

**Which finish is shown first.** A printing with one finish shows that one. Otherwise it is foil when every copy you own is foil, or when Cardmarket prices only the foil; else normal. If Cardmarket sells the finishes as separate listings, each finish uses its own listing's prices and chart (`listingFor`). A finish you choose yourself stays chosen when you go on to another printing from this page, as do the price line and the range. The page is reused, not made anew, so the rule above only applies again after leaving it.

**Prices.** The four figures are Cardmarket's raw numbers, unlike the value elsewhere in the app. The line above the chart is the change of the chosen price between the first and last day drawn, for example "▲ +20.0% since 1. jan. 2026".

**The chart** (`PriceChart`) draws real days solid and estimated days dashed. Dots appear when there are 40 real days or fewer. The axis is on the right and is widened to include the "You paid" line. With nothing to draw it says "No price history yet".

**Formats** (`lib/formats.ts`), always in this order: Standard, Pioneer, Modern, Legacy, Vintage, Commander, Duel, Pauper. Three cases are translated from Scryfall's data:

- A legal card on the game changer list says "Game changer" for Commander.
- "Restricted" in Duel means "Banned commander".
- Lutri, the Spellchaser is "Banned companion" in Commander and Duel. Scryfall cannot say this, so it is a small list in the code.

**How sure the match is** (`IdentityNote`):

| Match | What shows |
|---|---|
| Certain | A quiet "Wrong printing?" link, with the reason in its tooltip |
| Pinned by you | "Printing pinned by you", *Change*, *Undo* |
| Unsure | A framed note with the reason, a warning that the art may differ, and *Pick the right printing* |
| Withdrawn in 2020 | Nothing |

**Your copies.** "You paid" in the chart and this list use the copies of the open listing only. The add row starts at quantity 1, condition EX, today's date, no price, and Normal unless the printing has no normal version. Conditions: MT, NM, EX, GD, LP, PL, PO. A date in the future is not allowed. The price takes a comma or a dot. After adding, quantity and price are reset; finish, condition and date stay. The *Change* column is today's value of one copy minus what was paid, and the add row shows it for the price being typed.

Of an existing copy only the quantity can be changed here, and only in the table. Condition, date, price, note and language cannot be edited, and the note and language are not shown. A change means removing the copy and adding it again.

States: "Fetching card…"; an error box; "Loading prices…"; "You have no copies of this printing." on phones.

### Decks (`DecksPage`)

Purpose: all decks, newest change first. A tile shows commander art, name, colour identity, commander names (or the format when there is none), cards such as "98/100" (the "/100" only for Commander and Duel Commander), value, the share of copies you own in any printing, and the date of the last change.

Empty state: "No decks yet", with *Import from Moxfield*. A deck without cards shows "No cards yet" in place of art.

### Import a deck (`DeckImportPage`)

Name, format (Commander at first) and the list. The name box shows a guess from the first line that starts with a number: `1 Gix, Yawgmoth Praetor (BRO) 95` gives "Gix deck". If nothing can be guessed the name is "Imported deck". After importing, the form is replaced by a report with *Open the deck*.

### Deck page (`DeckPage`)

Purpose: a workbench for one deck. In order: name, colours, commander, format; the line of numbers with *Stats* and the ⋯ menu; an open tool; stats; the add box with Group and Sort; the list next to the side panel.

- **Numbers.** Under Cards it says "4 maybe", or otherwise "2 to go" or "3 too many" for a 100-card format.
- **Add a card.** The search takes the full search syntax, starts at 2 letters, waits 250 ms, and shows 8 results with one per card. A press or Enter adds one copy to the main board, clears the box and keeps it focused. On a desktop the new card opens in the side panel. On a phone it does not, because the sheet would cover the list.
- **Groups.** Commander, Creatures, Planeswalkers, Battles, Instants, Sorceries, Artifacts, Enchantments, Lands, Other, Maybeboard. The front face decides. An artifact creature is a creature, but anything with Land in its type is a land. Empty groups are left out. Each heading has its count and value.
- **Columns.** As many as fit at 380 px each, at most 3. A type group is never split over columns. With Group set to None, the one large group runs on into the next column and says "Cards, continued".
- **Rows.** Copies, name (front face only), marks, mana cost, set and number, price times copies.
- **Side panel.** With nothing chosen it shows the commander, else the first card. It has the picture with a turn-over button, facts, warnings, a link to the card page, finish, a row of all printings, board and copies. Picking a printing keeps the finish if that printing has it, else takes its first finish.
- **Boards.** Deck and Maybe, plus Commander for cards that can be one. Making a card the commander first moves every other commander to the main board, so two partner commanders cannot be set here, only by a scan. An error while saving is shown in this panel.
- **Stats.** The mana curve runs from 0 to 7+, without lands and maybeboard. Card types show a second, hatched part for cards whose back face is that type, for example "Lands 34 (37)". Ownership is counted twice: in any printing, and in the exact printing. Below it are the cost of what is missing and the 6 dearest cards you own no copy of, then "and n more".

States: "Shuffling up…"; "No cards yet. Search above to add some, or import a list."; "No card matches."; a row being saved is dimmed.

### Market (`MarketPage`)

Purpose: the biggest changes in card value over about a week. Two lists of up to 24 with a wide piece of art, name, set, new value, "from" value and the change in whole percent. Minimum value choices: 1, 5, 20 and 50 €. The minimum must be met on both dates. Modern era means released on or after 28 July 2003 (8th Edition). Cards without a release date only show under All. The lists are simply the largest and the smallest ratios, so with a narrow filter a card under Rising may not have risen. The subtitle names the two dates compared. When there are no risers, neither list is shown and it says "Need at least two price guides on different days to show movers."

### Scan (`ScanPage`)

Purpose: the starting point on the phone. In order: the card index while it needs attention, the session box, cards waiting, certificate help. The page is at most 560 px wide.

The session box has four faces:

| State | Shows |
|---|---|
| No open session | *Start session*. After ending one: "Ended “Gix deck” (3 cards). Add its cards" |
| Naming | A name box and *Start scanning*. The name is optional. It says when the open session will be ended first. |
| Open session | Name, number of cards, start time, *Continue*, *End session*, *New session* |
| Loading | "…" |

### Live scanner (`LiveScanPage`, `components/scan/Camera`)

Purpose: scan a pile without touching the phone. How recognition works, and the timing of the camera, is in [the scanner page](08-scanner.md). What the user sees:

- A full-screen picture with a card outline, everything around it darkened. Top: a back arrow, the session's name and count. Bottom: the last 6 cards, light, take a picture, and *More*.
- Status texts: "Hold a card in the frame", "Hold still…", "Checking…", "Got it: next card", "No card seen: hold it in the frame", "Catching up…", "Couldn't take the picture, trying again…", "Can't reach the PC, trying again…".
- Rings in the strip: spinner while reading; green, sure; dashed orange, have a look; thick red, not recognised. "×2" marks the same printing as the card before when the card never clearly left the frame.
- *More*: lens (with two or more back cameras), *Take this picture now*, *Add scanned cards (n)*, *End session*.
- The back arrow leaves the session open. *End session* stops the camera at once, so the next pile does not end up in the old session.
- Without a camera there is a *Start camera* button and the reason. Over plain http it says that https is needed.

Results are only shown here. They are corrected on the next page.

### Add scanned cards (`ScanAddPage`)

Purpose: turn scans into copies, and into a deck if wanted. The steps can be opened in any order and show a count when there is something to look at.

1. **Scans.** Tick one or more sessions; the oldest is chosen at first. "Scanning now" marks the open one.
2. **Fix.** Scans that were not recognised, or whose printing Cardmarket does not sell: the photo, a search, and *Remove this scan*. Below that, the same card scanned twice in a row: keep 1 or keep all. The default is 1, except for cards a deck may hold any number of, such as basic lands.
3. **Finishes.** Every recognised card with its finishes. *Wrong card?* opens a search, the photo, and *Remove this scan*.
4. **Already owned.** Per card: *Skip*, *Add n new* (only the copies beyond those you have), or *Add all n*. The default is the new copies if there are any, else skip. *Skip all* and *Add all again* act on every card.
5. **Deck & add.** Optionally a new or an existing deck. The name starts as the session's name when one session is chosen. For commander formats the legendary creatures are offered, and any card can be found by typing. Skipped cards still go into the deck; removed repeats do not.

Card and finish corrections are saved at once. Everything else is only decided by the final button, and is forgotten when other sessions are chosen or the page is left. Scans that still need a fix stay on the list. Added copies get condition EX, today's date and no price. The result line says what was added, taken off the list and refused.

A scan the recogniser was unsure about looks the same here as a sure one. Only the ring in the live scanner told them apart.

Empty state: "Nothing waiting. Cards you scan with the scanner show up here."

### Import (`ImportPage`)

In order: drop area, scan a folder, progress, the question about new cards, data facts with two buttons, imported files. What each file type does is in [imports](03-import-pipelines.md).

- A dropped folder is walked with all its subfolders, and files keep their folder path as their name, so the log shows where they came from (`lib/files.ts`).
- Uploads go in batches of at most 20 files or 150 MB, all in one job (`api.uploadAll`).
- Progress is checked every 700 ms. Per file: Imported, Partly new, Already had it, Skipped or Failed, with a message.
- The question about new cards covers only the files of the current job. Without a job it covers every order line still undecided. It lists the first 12 lines. The total amount is only given when there are more than 12 and all of them were loaded. *Don't add these* means they are not asked about again.
- *Data* is refreshed every 5 seconds. Both download buttons are off while a download runs.

### Orders and one order (`OrdersPage`, `OrderPage`)

The list shows date, seller, country, articles, cards, shipping (with fees), total and source file. The total in the header leaves out refunded orders but keeps orders that never arrived, because those did cost money. Marked orders are muted, have a badge, and most of the row is struck through.

An order shows its lines and where each one is: "in collection", "set aside" (the order is marked), "not added", "removed later" or "not decided". Things that are not single cards are listed under *Other items*. *Undo* removes the mark, and the copies are back as they were. The note is cleared with it.

### Card data (`CardDataPage`)

Purpose: how every Cardmarket product was tied to a Scryfall card. Three figures, a bar and a table of methods, your own cards that are not certain, and the expansions (*You own cards from*, *Not fully exact*, *All*). Pressing an expansion opens its cards that are not certain. It shows 60 rows, then 200 more per press.

### Backup (`BackupPage`)

Before connecting: three numbered steps (make a private repository, add the app's key, paste the address). After connecting: the state, *Back up now*, *Disconnect*, and the versions. Details are in [backup](09-backup-and-restore.md).

| State shown | When |
|---|---|
| Waiting for your choice | The repository already had a backup |
| Syncing… | Running |
| Last sync failed | With the reason below |
| Changes not backed up yet | |
| Up to date | |

They are checked in this order. The state is refreshed every 15 seconds. *Restore…* on an old version asks once more. The newest version says "Current" and has no button.

### Scanner settings (`ScannerSettingsPage`)

The card index (always shown here), the number of photos kept as test data and their folder, the sleeve tag, and the certificate help.

## Main flows, step by step

### First start

1. `start.ps1` opens two windows and, 10 seconds later, the browser at `http://localhost:5173`.
2. While the backend starts, the banner waits and requests retry.
3. Home says "Your fort is empty" and leads to Settings → Import.
4. Card data and prices are fetched in the background. *Data* on the Import page shows how far that is.

### Import orders and add them to the collection

1. Settings → Import. Drop the files or a folder, in any order.
2. The panel "Importing…" shows a result per file and ends as "Import finished".
3. "Add 24 cards to your collection?" appears if the files had new cards. Sealed products, accessories and other games are left out.
4. *Add to collection* confirms "Added 20 entries to your collection." An entry is an order line, not a card.
5. If you leave before answering, the question is there the next time you open Import.

### Mark an order refunded

1. Settings → Orders, open the order. Or press the date of a copy on a card page.
2. Type a note if you want one, then *Mark refunded* or *Mark never received*.
3. Its copies stop counting in the collection, the value and the search. On the card page they appear under "Bought, but not in your collection".
4. *Undo* brings them back.

### Look up a card

1. Cards → *All cards*, type a name or a search such as `t:goblin c:r mv<=3`.
2. Press a card. Its printings and prices are there; the set name and the labels lead to more cards.
3. Back returns to the same search and place. The number of results is 60 again, even if *Show more* had been pressed.

### Add, change or remove a copy

1. Open the right printing first. The copy is added to the listing that is open.
2. *Your copies*: fill in the last row and press *Add*. On a phone: *+ Add a copy*, a sheet, *Add copy*.
3. To change a quantity, edit the number and leave the box (not on phones).
4. *Remove* deletes that row at once.

### Correct a wrong printing

1. On the card page press *Wrong printing?*, or *Pick the right printing* in the note.
2. The picker shows Scryfall's printings of that name, with the present one outlined.
3. Press the right one. It is saved as a pin, beats the automatic match from then on, and is part of the backup.
4. *Undo* next to "Printing pinned by you" returns to the automatic match.

### Build a deck

1. Decks → *New deck*. Press the name to rename it and pick the format.
2. Type in *Add a card* and press Enter for the first result. Repeat.
3. Choose a card and set its board to *Commander*.
4. Adjust printing, finish and copies in the side panel.
5. Look at the ! and ○ marks and at *Stats* for what breaks a rule and what is missing.

### Import and export a deck

1. New deck: Decks → *Import from Moxfield*, paste, *Import*, read the report, *Open the deck*.
2. Existing deck: ⋯ → *Import a list*. Untick *Replace the deck's cards* to add instead.
3. Export: ⋯ → *Export to Moxfield* → *Copy*. Pressing into the text selects all of it.

### Scan a pile into the collection and a deck

1. On the phone open Scan, press *Start session*, name it after the deck, *Start scanning*.
2. Hold each card in the frame until it ticks and flashes, then take the next. There is no need to wait for the reading.
3. When done: *More* → *End session*. The Scan page offers *Add its cards*.
4. Go through Fix, Finishes and Already owned.
5. In the last step tick *Also save these as a deck*, choose the commander, and press "Add 98 cards and save the deck".
6. The line at the top links to the deck.

### Set up a backup

1. Settings → Backup. Make a private repository on GitHub.
2. *Create key*, *Copy key*, and add it to the repository as a deploy key with write access.
3. Paste the repository's address and press *Connect*. From then on it backs up within a minute of a change.

### Restore on a new PC

1. Install and start the app. The collection is empty.
2. Go through the same backup steps with the same repository. The new PC makes its own key, so add that one on GitHub.
3. The page finds the old backup and asks. *Use the backup from …* takes it. *Keep this PC's data* overwrites it with what is on this PC, with the old version still in the history.
4. Prices and card data are not in the backup and are downloaded again. Scan photos are not in it either.

## Client state

### Talking to the backend

All requests go through `api/client.ts`. The rules are:

- Nothing answers, or the answer is 502 or 504: wait 0.5, 1, 2, 3, then 5 seconds between tries, for at most 180 seconds. This also applies to requests that change something. The code's reason is that such a request never arrived.
- After that: "Can't reach the backend. Is it running on port 8080?" A 503 gives the same text at once.
- Other errors show the backend's `message` or `detail`, else the status code. 413 says "Upload too large for one request".
- Scanner requests have a time limit: 4 seconds for "is there a card?" and 12 seconds for reading one.

react-query sits on top (`main.tsx`): data counts as fresh for 60 seconds, is not reloaded when the window gets focus, and a failed query is tried once more. So a search that cannot be read is sent twice, and an unreachable backend can take two rounds of 3 minutes before an error shows. Changes are not repeated by react-query.

There is no offline copy of any data and no optimistic update. A change is shown once the backend has answered and the data was loaded again.

### Query keys

| Key | Data | Reloads by itself |
|---|---|---|
| `status` | Counts, busy work, download state | 15 s, 3 s while busy, 5 s on Import |
| `collection`, `entries` / `summary` / `history` | The collection, its totals, value per day | |
| `owned-matches`, q | Owned product ids for a search | |
| `search`, {q, unique, sort, limit} | Catalogue results | |
| `card-tags` | `otag:` labels | Fresh for 1 hour |
| `card`, id | Card page | |
| `history`, id, days | Price history | |
| `candidates`, id | Printings to pin | |
| `movers`, foil, minimum, era | Market | |
| `decks`; `deck`, id | Deck list; one deck | |
| `deck-printings`, oracle id | Printings in the side panel | |
| `deck-add-search`, q | Add box | |
| `deck-export`, id | Deck text | Never counts as fresh |
| `orders`; `order`, id | Orders | |
| `pending`, `job` or `all`, file ids | Order lines not decided | |
| `files`; `job`, id; `ingest-config` | Imports | The job every 700 ms until done |
| `card-data`; + `mine`; + `expansion`, id | Card data page | |
| `backup`, `status` / `history` | Backup | Status every 15 s |
| `scan-session`; `scan-sessions`; `scans-to-add` | Scanning | |
| `scans`, 0 | Number of photos | |
| `scan-index` | Card index | 30 s, 5 s while running |
| `live-scan-search`, q | Card search for scans | |

### What each change refreshes

| Change | Marked out of date |
|---|---|
| Background work ended; printing pinned or unpinned; backup restored | Everything (for background work: all but `status`) |
| Order marked or unmarked | Everything but orders already opened. The order itself is filled from the answer. |
| Copy added, changed or removed | That `card`, `collection` |
| Order lines accepted or declined | `pending`, `collection`, `status` |
| Import finished | `collection`, `files`, `orders`, `pending`, `status` |
| Deck changed | That `deck`, `decks` |
| Deck created, imported or deleted | `decks` |
| Scans added | `collection`, `card`, `scan-sessions`, `scans-to-add`, and `decks` when a deck was made |
| Card read by the scanner | `scans`, `scans-to-add`, `scan-session` |
| Backup actions | `backup` |

Anything not listed can be up to 60 seconds old after a change. For example, adding a copy does not refresh a search in Owned or an open deck.

Some failures are not shown at all: removing a copy or changing its number, renaming a deck or changing its format, deleting a deck, undoing a pin, the buttons on Import, *Create key* and *Disconnect* on Backup, starting or pausing the card index, and copying text.

### Remembered in the browser

All of it is in `localStorage`, nothing in `sessionStorage`. It is kept per address, so `http://localhost:5173` on the PC and `https://…:5174` on the phone do not share it. None of it is backed up.

| Key | Values | Meaning |
|---|---|---|
| `fortmox.cards.view` | `grid`, `table` | View on Cards. Anything but `table` is grid. |
| `deck.groupBy` | `type`, `none` | Group on every deck. Default `type`. |
| `deck.sortBy` | `name`, `mana`, `price` | Sort on every deck. Default `name`. |
| `fortmox.scan.lens` | A camera's device id | Chosen lens. Missing = default. Cleared when that camera cannot be opened. |
| `vault.scan.live.sleeve` | `none`, `single`, `double` | Sleeve tag saved with new scans from this device. Default `none`. |
| `vault.scan.phoneLog` | A list of text lines, at most 3,000 | The scanner's log, kept until the PC has received it (sent every 4 s). |

Not remembered: Market's choices, the price line and range on a card, whether Stats is open, how far *Show more* went, the step in Add scanned cards.

### Text boxes tied to the address

The box keeps what you type, and hands it on after a pause (`SyncedInput`, `useUrlSyncedInput`). The address is only read back when it changed from outside, such as Back or a link. Tying the box directly to the address lost letters: late updates overwrote newer typing, and "doom" became "do".

### Scrolling

`useScrollPlace` keeps the scroll place per history entry, in memory:

- Another page, card or deck starts at the top.
- Back and forward return to the old place. If the page is still too short, it keeps trying for 3 seconds as the page grows, and stops when the user scrolls, touches, clicks or presses a key.
- A change of only the search part of the address does not scroll.

## Card images

Pictures from Scryfall are asked for through `/api/image?url=…`, which stores each one in `data/images` and lets the browser keep it for a year (`cachedImage`, `ImageCache`). This applies to `cards.scryfall.io`, `svgs.scryfall.io` and `backs.scryfall.io`. The backend refuses other hosts.

| Picture | Used for |
|---|---|
| `grid` | Tiles, printing rows, the picker, the deck side panel, scan rows, the scanner's strip. Back faces everywhere, also on the card page. |
| `display` | The front on the card page, else `grid`. The printed back is `large` from `backs.scryfall.io`. |
| `art` | Page art, deck tiles, table slivers (46 × 33 px), Market and the add box (4:3 thumbs, else the normal picture) |
| Symbols (`card-symbols/*.svg`) | Mana costs and rules text, 14 to 22 px |
| Scan photos | From `/api/scans/{id}/image`, not from Scryfall |

- Card pictures keep the shape 488:680 and rounded corners of 4.75% by 3.5%. They load only when scrolled near.
- **Double-faced cards** have a second picture. On tiles and in the deck panel a round button turns them. It sits at 38% of the height on the right edge, so it hides neither name, mana cost, type nor text. On the card page the whole picture turns: a drag of one card width is half a turn, and on release it settles on the nearer face. Movement under 8 px is a click; more than 8 px up or down first is a scroll.
- **Single-faced cards** turn to their printed back on the card page only. The back has no foil shine.
- **Foil** is a slow moving shimmer over the picture (6 seconds) and a pale blue star after the name. Picture and star are separate, so the star stays when the picture is missing.
- **Withdrawn cards** (seven, banned by Wizards in 2020) show no art.

### Page art

`PageArt` draws the art of what the page is about behind its top, at most one per page. A new picture fades in once it has loaded; the old one stays until then. Under it lies a plain gradient in the strongest colour of the art (`lib/artColor`). A faint paintbrush under the gear says who made it, in a bubble on hover, focus or tap: "Art: Nic Klein. © Wizards of the Coast" (`TipMark`, also used for the foil star). Scryfall asks for that credit wherever cropped art is shown without the whole card, and forbids blurring or recolouring its pictures.

| Page | Art |
|---|---|
| Home | The card added last |
| Cards | The first result |
| Card page | Only the gradient in its colour, because the whole card is already shown |
| Deck | Its commander, else its first card |
| Market | The first riser |
| Decks, import a deck | Arcane Encyclopedia (Nic Klein) |
| Scan, add scanned cards | Abhorrent Oculus (Diana Franco) |
| Settings | Cogwork Librarian (Dan Murayama Scott) |

## Formatting rules

All in `lib/format.ts` unless noted. The interface is in English, with Danish number and date formats fixed in code for most things.

| What | Rule | Example |
|---|---|---|
| Money | Cents in, Danish format | 1247 → `12,47 €` |
| No amount | An en dash | `–` |
| Short money (deck tiles, chart axis) | No decimals from 100 € up | `1.235 €`, but `12,47 €` |
| Change in money | Plus or a true minus sign (−), nothing for 0 | `+3,20 €`, `−3,20 €` |
| Percentage | 1 decimal with a dot, signed. Market uses 0 decimals. | `+20.0%` |
| Change that rounds to 0 | No sign, so it does not read as a loss | `0.0%` |
| Percentage from 0 or from nothing | Not shown, or `–` | |
| Arrow | ▲ for up, ▼ for down, none under 0.05 | `▲ +20.0%` |
| Date | Danish: day, short month, year | `10. jan. 2026` |
| Chart date | Without the year | `10. jan.` |
| Date and time | The browser's own language (scan sessions, backup versions) | |
| Counts | Import and labels: Danish. Card data, Cards, scanner: the browser's language. | |
| Average mana value | 2 decimals with a dot | `2.45` |
| File size | B, KB, MB in steps of 1,024, 1 decimal | `3.4 KB` |
| Plural | "s" is added unless the number is 1 | `1 card`, `3 cards` |
| Money boxes | Comma or dot | `12,50` or `12.50` |

A date without a time is read as local midnight, so it never shifts a day. "Today" is the local calendar day (`isoDay`).

## The look

The direction is called Ember: a quiet, warm, near-black interface with few boxes, where colour comes from the cards. The owner chose it after versions with textures and panels felt heavy. The tokens are at the top of `styles.css`.

### Colours

| Token | Value | Use |
|---|---|---|
| `--bg` | `rgb(18 14 12)` | Page |
| `--panel`, `--panel-2` | `#211915`, `#30241d` | Sheets; menus, tooltips and picture placeholders |
| `--box` | `rgb(28 21 17 / .6)` with an 18 px blur | The one see-through box, for things you work in |
| `--control`, `--control-hover` | `rgb(56 42 34 / .94)`, `rgb(74 55 43 / .96)` | Buttons and selects |
| `--field` | `rgb(36 27 22 / .86)` | What you type in |
| `--chosen`, `--on-chosen` | `rgb(98 57 33 / .96)`, `#ffe6d0` | The tab, option, filter or row that is on |
| `--accent`, `--on-accent` | `#e08a4a`, `#1b0f07` | Main action, links, charts, "look at this" |
| `--text`, `--text-2`, `--muted` | `#f5ebe0`, `#bcab9b`, `#a08f80` | Text, labels, side notes |
| `--up`, `--down` | `#6dbf85`, `#e07a62` | Gain and loss, success and failure, legal and banned |
| `--foil` | `#b9c8e8` | Foil only |
| `--restricted`, `--game-changer` | `#e6d36a`, `#7db4f0` | Standing in a format only |
| `--ink` | `255 226 200` | Mixed at low strength for lines, fills and hover |

There is only a dark theme.

### Sizes and type

- Spacing: 4, 8, 12, 16, 24, 32, 48 px.
- Text: 12, 13, 14 (base), 16, 20, 26, 42 px.
- Controls: 36 px high; small 28; large 44. Large buttons are only large on touch screens.
- Corners: 6, 8, 14 px, or fully round. The top bar is 56 px, 52 on phones. Pages are at most 1,480 px wide, card and deck pages 2,000.
- Fonts, both served by the app (`public/fonts`, SIL Open Font License, Latin characters only): Geist for everything including numbers, with figures of equal width; Grenze 500 for the wordmark, page titles, card and deck names. A monospace system font is used for text you copy.

### Rules

- One primary button per screen.
- A control never gets its own style for one page.
- No uppercase labels, no ornaments, no plain grey, black or white. The camera screen is the exception.
- No badges on card pictures.
- Questions before deleting are asked in the page, never in a browser dialog.

## Phone and desktop

| Width | What changes |
|---|---|
| From 1,600 px | Deck side panel 420 px instead of 352, larger picture in it |
| Up to 1,099 px | Card facts go under the card text; deck side panel 320 px |
| Up to 960 px | Settings menu becomes a row; Market in one column; the tabs can scroll sideways; the banner no longer sticks |
| Up to 700 px | Page art spans the full width and is fainter |
| Up to 699 px | Card page and deck page switch to their phone layouts (`PHONE` in `lib/useMedia.ts`, which must match the stylesheet) |
| Up to 640 px | Logo without its name; panel tables scroll sideways; only the current step in the scan flow shows its label |
| Up to 520 px | Scan buttons fill the width; the photo stands above the search in Fix; deck name and format stand below each other |

The number of deck columns and the set code in deck rows follow the width of the list itself, not of the window. The set code disappears at 420 px and below. Card tiles are at least 170 px wide and fill the row; by that width, a phone screen narrower than 388 px gets one card per row.

**Card page on a phone:** one column; artist and "Wrong printing?" are hidden unless the match is unsure; facts shrink to playable formats and links; copies are a list; adding opens a sheet.

**Deck page on a phone:** *Cards* and *Stats* are tabs; the ⋯ menu moves to the title's line; the side panel becomes a sheet of at most 88% of the height that is only there while a card is open. It closes with the X, the area behind it, or Escape.

**Touch, whatever the width** (`pointer: coarse`): text fields are 16 px, deck rows 44 px instead of 30, large buttons and quantity buttons 44 px, and the foil star has a larger press area.

## Accessibility

Present today:

- Every icon button, mark and switch has a name for screen readers. Marks that are only a symbol also have a tooltip.
- Switches and price lines say which option is on (`aria-pressed`), and step buttons which step is current.
- Keyboard focus is outlined in the accent colour. Fields show it on their own border.
- The banner and the result of adding scans are announced (`role="status"`).
- Table rows open on click, but the card name in them is a real link for the keyboard. Rows in Orders have no link.
- With "reduce motion" on, the spinner, the fading page art, the card turning and the zoom on deck tiles stand still. The foil shimmer, the search line and the scanner's animations keep moving.
- Arrows from the stylesheet are hidden from screen readers; the sign is in the text.

Not there today: bottom sheets do not take or hold the focus and are not marked as dialogs, and the sheet for adding a copy does not close with Escape. Errors and loading are not announced. The drop area on Import can be focused but not opened with a key. The window title is always "Fort Mox", and there is no web app manifest or phone icon. An error while drawing a page leaves the window empty, because nothing catches it.

### Keys

| Where | Key | Does |
|---|---|---|
| Card picture | Enter, Space | Turns it over |
| Foil star | Enter, Space; Escape | Shows the name; hides it |
| Deck list | ↑ ↓ | Previous and next card, across columns |
| | + or =, − | One copy more or fewer, not below 1 |
| | Delete | Removes the card at once and moves on |
| Deck | Escape | Closes the open card or the menu, or cancels renaming |
| Add box | Enter | Adds the first result |
| Copies in the deck panel | Enter | Saves the number. 0 removes the card. |

Deck list keys act on the chosen (highlighted) card, not on the one that merely has the focus. They do nothing together with Ctrl, Alt or the Windows key.

### Dragging

Rows of printings (`Carousel`) have arrows instead of a scrollbar, which move by 80% of the width. With a mouse they can be dragged and thrown, and a drag of 5 px or more never opens the card under it. Touch and trackpad scroll them normally. The current printing is brought into view at first.

## Browser workarounds and why they exist

| Workaround | Why | Where |
|---|---|---|
| Text fields are 16 px on touch screens | iPhones zoom into smaller ones and stay zoomed | `styles.css` |
| The scanner fixes the page's scale to 1 while open | It undoes a zoom left from the previous page, which had pushed buttons off the screen | `LiveScanPage.useFitScreen` |
| https with the app's own certificate authority | A phone gives the camera only to https pages. Accepting a warning by hand works for about a minute on an iPhone, so the app offers its own authority to install. | `phoneCert.ts`, `TrustHelp` |
| The press on Start or Continue switches sound on | Phones allow sound only after a press | `lib/scanAudio.ts` |
| Picture memory is freed by hand after each shot | iPhone Safari frees it late, and after about 30 cards no picture could be taken | `lib/canvas.ts`, `Camera` |
| Lens names are read after the camera opens | They are hidden before permission is given | `Camera` |
| Falls back to the default lens | A saved lens may be gone or renamed | `Camera` |
| Scanner requests time out, and a lost picture is sent once more | A phone can lose a request without any error | `api/client.ts`, `LiveScanPage` |
| A card turns only on a sideways drag | So that the page can still scroll up and down over it (`touch-action: pan-y`) | `lib/useFlip.ts` |
| Turn-over control on tiles is not a real button | A button cannot sit inside a link | `FlipButton` |
| The add row's fields join a form by its id | A form cannot wrap a table row | `CopiesPanel` |
| Own arrow on selects, own list in Chrome | The system's list is white and blue. iPhones keep their own picker. | `styles.css` |
| The deck side panel moves up instead of having a scrollbar | An inner scrollbar appeared at high screen scaling | `CardInspector.useStickyTop` |
| No isolated layer for the page | On a very tall Cards page Chrome stopped blurring under the top bar | `styles.css`, `.shell` |
| Masks do not repeat | A faint line appeared at fractional widths | `styles.css`, `.page-art` |
| Folder drops are read in rounds | The browser returns about 100 entries at a time | `lib/files.ts` |

## Where it is in the code

| File | What |
|---|---|
| `App.tsx`, `main.tsx` | Routes and redirects; query defaults |
| `components/Layout`, `SettingsLayout`, `BackendBanner` | Frame, settings menu, banner |
| `pages/*.tsx` | One file per page |
| `components/ui/*` | Button, Panel, PageHeader, Badge, Segmented, Field, Carousel |
| `components/card/*`, `deck/*`, `scan/*` | Parts of the card, deck and scan pages |
| `components/CardTile`, `CardImage`, `FlipCard`, `FlipButton`, `FoilMark` | Card pictures and marks |
| `components/PageArt`, `lib/pageArt.ts` | Page art |
| `components/PriceChart` | Both charts |
| `components/SearchFilters`, `CollectionFilters`, `SearchSyntax` | Filter panels and syntax help |
| `lib/cardsView.ts`, `collectionFilter.ts`, `searchQuery.ts` | Sorts, grouping, copy filters, filters in the text |
| `lib/deck.ts` | Groups, columns, curve, ownership |
| `lib/scanImport.ts` | Repeats, owned scans, sessions, deck choice |
| `lib/listings.ts`, `value.ts`, `linkMethod.ts`, `formats.ts` | Finishes, value of a copy, match wording, legality |
| `lib/format.ts` | Money, dates, percentages, plurals |
| `lib/useScrollPlace.ts`, `useUrlSyncedInput.ts`, `useStoredChoice.ts`, `useMedia.ts` | Scrolling, text boxes, remembered choices, phone layout |
| `api/client.ts`, `api/types.ts` | Every request, retries, data shapes |
| `styles.css` | All styling |

## Tests that pin this behaviour

Page tests open the whole app on a made-up backend (`test/app.tsx`, `test/data.ts`). The live camera, drag and drop, the charts' drawing and the stylesheet are not covered.

| File | Tests |
|---|---|
| `App.test.tsx` | "%s shows the right page", "old address %s redirects under Settings", "opens Cards with every card in scope, keeping the query and mapping the sort" |
| `pages/cards.test.tsx` | "lists the collection with the value of one copy of the printing shown", "marks a foil with a star that names the foil when tapped, without opening the card", "shows the same as a table, and remembers that", "shows the filters for your copies as chips, and a chip removes its filter", "writes the search filters into the query", "searches the catalogue and marks what you own", "lists the printings you own first, with how many", "starts at the top when you switch printing, but not when a filter changes the address", "lists your copies, and the order lines that are not in the collection with the reason", "adds a copy by hand", "on a phone, the copies are a list and adding one opens a sheet", "lets you pin another printing" |
| `pages/decks.test.tsx` | "groups the cards by type, marks them, and shows the commander in the side panel", "remembers how you group the cards", "changes copies, finish and printing of the card you open", "puts the old commander back in the deck when you pick a new one", "works from the keyboard: arrows move, + adds a copy, Delete removes, Escape closes", "asks before deleting the deck", "exports the deck as text to copy", "imports a list and says which lines it could not read" |
| `pages/scans.test.tsx` | "starts a named session and opens the scanner", "ends the open session and offers to add its cards", "goes through the steps and adds what was decided, as a deck too", "keeps every copy when you say so", "fixes a scan that was not recognised, and says why a save failed", "asks before deleting a session" |
| `pages/other.test.tsx` | "helps you start when there is nothing yet", "leaves refunded orders out of what you spent", "marks an order refunded", "asks whether the cards from orders should go into the collection", "connects a repository", "asks before restoring an earlier version" |
| `lib/cardsView.test.ts` | "keeps a sort the view has, else falls back to the view default", "goes by the price on the tile, not by all copies together", "goes by the day you got the copy, newest first, then the one added later" |
| `lib/collectionFilter.test.ts` | "narrows rows to copies bought in the date range and recomputes totals", "round-trips through the URL" |
| `lib/searchQuery.test.ts` | "replaces the filter terms and keeps the rest as typed", "wraps a top-level or before adding filters", "writes only complete years" |
| `lib/useUrlSyncedInput.test.tsx` | "never loses letters when URL updates arrive late" |
| `lib/deck.test.ts` | "keeps the group order and evens out the columns", "counts the other face of double-faced cards on top", "counts copies in any printing and in the deck's printing, each copy once" |
| `lib/scanImport.test.ts` | "keeps one of a repeated card, every basic land", "adds new cards, and per duplicate group none, only the extra copies, or all" |
| `lib/formats.test.ts`, `listings.test.ts`, `value.test.ts`, `format.test.ts`, `images.test.ts` | Legality wording, choice of listing, value of a copy, formats, image cache |
| `api/client.test.ts` | "waits and retries until the backend answers", "gives up with a clear message after a while", "does not retry real errors" |
