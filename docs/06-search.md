# Search

This page covers the search language, how it becomes SQL, the `card_search` index, result ranking, and the Cards page that uses it all.

A rebuild must not get these wrong:

- Filters apply to **printings**, and only then are results collapsed to one row per card. `is:owned` therefore shows a card by a printing you own, and `!is:owned` still finds cards you own in another printing.
- `!` means not. A leading minus is ordinary text, because minus is used for ranges (`p:1-5`).
- A negated condition keeps cards the app knows nothing about. A positive condition never matches them.
- A set code finds that set only. Any other text finds sets by the start of a word in their name.
- An unknown key is an error for the whole query. An unknown tag label, set or deck is not: it just finds nothing.
- Your own cards are filtered by the backend but sorted, grouped and totalled in the browser, by partly different rules from the full catalogue.

## Parts and flow

```mermaid
flowchart LR
  T[Search text] --> P[CardQuery.parse: tree of terms]
  P --> S[CatalogRepository.termsSql: one SQL condition]
  S -->|All cards| A[search: collapse, sort, page, count]
  S -->|Owned| O[ownedMatches: product ids]
  A --> C[Cards page]
  O --> B[Browser: own filters, grouping, sorting, totals]
  B --> C
```

The text is the whole filter state. The filter panel only edits the text. The exceptions are three filters that only make sense for copies you own (finish, bought between, gained or lost); they are URL parameters.

| Endpoint | Parameters (default) | Answer |
|---|---|---|
| `GET /api/cards/search` | `q` (empty), `unique` (`true`), `sort` (`NAME`), `limit` (60, capped at 200), `offset` (0, never below 0) | `{cards: CardSummary[], count}` |
| `GET /api/cards/owned-matches` | `q` (empty) | `{ids: int[], preferred: int[]}` |
| `GET /api/cards/tags` | none | `[{name, cards}]`, in the order of `card-tags.txt` |

`sort` is one of `NAME`, `PRICE_DESC`, `PRICE_ASC`, `NEWEST`, `SET`. A query that cannot be read gives status 400 and `{"message": "..."}`, with text meant for the user (`CardController.answer`).

## Grammar

Parsing has two stages: a tokeniser (`CardQuery.TOKEN`, a regular expression applied with "find next") and a small recursive descent parser (`CardQuery.Parser`).

### Tokens

```ebnf
token    = open | ")" | "&" | "|" | term ;
open     = "(" | "!(" ;                         (* no space between ! and ( *)
term     = [ "!" ] , [ key , op ] , value ;     (* no spaces between the parts *)
key      = letter , { letter } ;                (* A-Z a-z, any case *)
op       = "<=" | ">=" | "!=" | ":" | "=" | "<" | ">" ;
value    = quoted | bare ;
quoted   = '"' , { any character except '"' } , [ '"' ] ;
bare     = char , { char } ;                    (* char: not whitespace ( ) " & | *)
```

A bare word that is exactly `and` or `or` (any case, no `!`, no key, no quotes) is an operator, not a term.

### Structure

```ebnf
query    = or ;
or       = and , { ( "or" | "|" ) , and } ;
and      = { unit , [ "and" | "&" ] } ;         (* side by side means and *)
unit     = term | ( "(" | "!(" ) , or , ")" ;
```

`and` binds tighter than `or`: `a b or c` means `(a and b) or c`. The tokeniser throws `and` and `&` away, since terms side by side already mean and.

The result is a tree of `Term`, `All` (and), `Any` (or) and `Not`. `CardQuery.simplify` removes empty groups, unwraps groups of one, and flattens nested groups of the same kind. A `!` on a term is stored on the term (`negated`); a `!` on a group becomes `Not`.

### Kind reading of half-typed text

Search runs while you type, so unfinished structure is not an error.

| Input | Read as |
|---|---|
| `(t:goblin or t:elf` | The missing `)` is added at the end. |
| `t:goblin) t:elf` | The stray `)` is skipped, and the rest is combined with and. |
| `t:goblin or`, `or bolt`, `a or or b` | Empty sides are dropped. |
| `()`, `!()`, `!`, `""`, empty text | No condition: everything matches. |
| `t:"leg` | A missing end quote is accepted. |
| `t:` or `t: goblin` | The key needs its value directly after it. `t:` becomes a **name** word, so this normally finds nothing. |
| `t:(goblin or elf)` | The same: a name word `t:` and then a group of name words. Write `(t:goblin or t:elf)`. |
| `! bolt`, `! (a)` | A `!` followed by a space says nothing and is dropped. The search is **not** negated. |
| `!!bolt` | Not a name containing `!bolt`. Double negation does not exist. |
| `life and limb` | Name words `life` and `limb`. |
| `fight or flight` | Either word. Use quotes for the phrase. |
| `R&D's` | Name words `r` and `d's`. |
| `Protection: red` | Name words `protection:` and `red`, because of the space. |
| `1:2` | A name word: a key has letters only. |

### Errors

These throw `IllegalArgumentException`, and the whole search answers 400, also when the rest of the query is fine:

- An unknown key: `x:draw`, `type:goblin`, and also `a!=b`. The message lists the short keys.
- A key with an empty quoted value: `t:""`. The half-typed `t:"` gives the same error.
- An operator the key does not have: `s>mh3`, `c<r`, `i:m`.
- A bad value: unknown rarity, format, colour or `is:` word, a non-number, a negative number, or a single price such as `p:5`.

The frontend's query client retries a failed query once (`main.tsx`), so the message appears after a short delay.

## Keys

"Plain" means `:` and `=`, which are the same unless noted. Keys, and the values of formats, rarities, colours and tags, ignore case.

| Keys | Operators | Value | Meaning | SQL idea (`CatalogRepository.termSql`) | Example |
|---|---|---|---|---|---|
| none, `n` | plain | text | Card name or flavour name contains the text | `name LIKE %v% OR flavor_name LIKE %v%` | `bolt`, `n:"sol ring"` |
| `t` | plain | text | Type line contains | `type_line LIKE %v%` | `t:"legendary creature"` |
| `o`, `oracle`, `d` | plain | text | Rules text contains, reminder text included | `oracle_text LIKE %v%` | `o:"draw a card"` |
| `s` | `:` or `=`, different | code or name | See [Sets](#sets) | `CASE WHEN EXISTS(code) ...` | `s:mh3`, `s=kaladesh` |
| `r` | plain | `c u r m s b` or common, uncommon, rare, mythic, special, bonus | Rarity of the printing, always exact | `rarity = v` | `r:m` |
| `mv`, `m`, `cmc` | all | number or range | Mana value | compare `cmc` | `mv:2-4` |
| `c` | `:` `=` `<=` `>=` | colours | See [Colours](#colours) | `instr` per letter | `c:rg` |
| `i`, `id`, `identity` | `:` `=` `<=` `>=` | colours | Commander colour identity | `instr` per letter | `i:wub` |
| `p` | all, but a single value needs `<` `<=` `>` `>=` or `!=` | euro | Value of the listing | compare `current_price.price` in cents | `p:1-10`, `p<0.5` |
| `y` | all | whole year | Release year of the printing | first 4 characters of `released_at` | `y:2010-2015` |
| `is:owned` (also `own`, `collection`) | plain | | This Cardmarket listing is in your collection | `EXISTS` in `owned_item` | `!is:owned` |
| `is:ownedcard` (also `owncard`) | plain | | You own the card in some printing | `oracle_id IN (owned oracle ids)` | `!is:ownedcard f:edh` |
| `is:gamechanger` (also `gc`) | plain | | On the Commander Game Changers list | `game_changer = 1` | `f:edh !is:gc` |
| `own`, `owned` | all | whole number or range | Copies you own of this listing, all finishes together | sum of quantity in `owned_item` | `own>=4`, `own:0` |
| `deck` | plain | deck name or id | The card is in that deck | `oracle_id IN (deck's oracle ids)` | `deck:"Test deck"` |
| `otag`, `tag`, `function` | plain | a label | What the card does | `oracle_id IN (card_tag rows)` | `otag:removal` |
| `f`, `format`, `l`, `legal` | plain | a format | Legal **or restricted** there | `json_extract(legalities)` | `f:modern` |
| `banned` | plain | a format | Banned there | the same, `= 'banned'` | `banned:legacy` |
| `restricted` | plain | a format | Restricted there | the same, `= 'restricted'` | `restricted:vintage` |

`is:` words may contain `-` or `_`: `is:game-changer` works.

There are no long forms such as `name:`, `type:`, `set:`, `rarity:`, `color:`, `price:` or `year:`.

### Numbers and ranges

- After `:` or `=` the value may be a range `low-high`. Either end may be left out: `mv:-2` is up to 2, `mv:5-` is 5 or more. Both ends are included. A lone `-` is an error.
- With other operators the value must be one number. `mv<=2-4` is an error.
- `mv:3` and `own:2` are exact. `y:2020` is stored as the range 2020 to 2020.
- `p:5` and `p=5` are errors, because an exact price is rarely what someone means. `p!=5` is accepted.
- A decimal point or comma both work: `p:2,5-`. `y` and `own` need whole numbers. Fractions work for `mv` (`mv=0.5`).
- Prices are typed in euro and compared in cents. The conversion uses floating point, so some amounts lose their own end point: `p:1.1-` leaves out a card at exactly 1.10, and `p:-1.15` one at exactly 1.15.
- `p:` uses `current_price.price`: the non-foil value, or the foil value when there is no non-foil one. It never means "the foil copy costs this much".

### Text matching

- Matching is SQL `LIKE`: contains, ignoring case for A to Z only.
- Accents are not folded. `lim-dul` does not find Lim-Dûl. Because typed text is lower-cased first and SQLite does not lower-case accented letters, a stored capital such as `É` cannot be matched at all.
- Punctuation counts. `jaces` does not find `Jace's`, and a curly apostrophe or curly quotes are not treated as straight ones.
- `%` and `_` are not escaped, so they work as wildcards. `_____` finds every name of five or more characters.
- Several words must each appear, in any order and anywhere. Quotes keep a phrase together.
- The name is `product.name` (`Products.buildProducts`). That is Scryfall's name when the listing is tied by Cardmarket id, pinned, a printing freed from a stray id, a starred or silver special foil, or the normal version next to a silver foil. Every other listing keeps Cardmarket's name: the one from your order file if you bought it, else the one from the product list. Names from order files can end in `(V.2)`; in the product list that ending is only found on 25 tokens.
- `flavor_name` is the other name printed on a crossover card. Such names belong to one printing, so the search finds and shows that printing.
- Cards with two faces have both type lines joined with ` // `. If Scryfall gives no top-level rules text, the stored text is `Face name: text` per face, separated by a line with a dash (`ScryfallCardMapper.toRow`), so `o:` also finds a face's name there. A reversible card with the same card on both sides stores only the front face's type and text, without the face name.

### Sets

`CatalogRepository.setSql` decides per value:

1. **Some indexed listing has the value as its set code** (any case): find listings with that code, plus listings whose set name equals that set's name. The second part is needed because some listings have a set name but no code.
2. **Otherwise, with `:`**: find sets with a word in the name that starts with the text. The value may be several words (`s:"kaladesh inv"`). Before comparing, `(`, `-` and `/` become spaces in both, so `s:con` finds a Comic-Con set.
3. **Otherwise, with `=`**: the whole name must be equal, ignoring case.

| Query | Finds | Not |
|---|---|---|
| `s:mps` | Kaladesh Inventions (its code) | Jumpstart, Champs and States |
| `s:war` | War of the Spark (its code) | The Brothers' War |
| `s:kaladesh` | Kaladesh, Kaladesh Inventions | |
| `s=kaladesh` | Kaladesh | Kaladesh Inventions |
| `s:start` | nothing | Jumpstart (middle of a word) |

`!s:kaladesh` keeps listings with no set at all.

### Colours

Values are letters `w u b r g` in any order, one colour word (`red`), `c` / `colorless` / `colourless`, or `m` / `multi` / `multicolor` / `multicolour`. Guild and shard names are not known. Stored colours are letters in WUBRG order; empty means colourless, and NULL means unknown.

| Query | Meaning |
|---|---|
| `c:rg`, `c>=rg` | Has red and green, maybe more |
| `c=rg` | Exactly red and green |
| `c<=rg` | Only red, green, both or colourless |
| `c:c` (any allowed operator) | Colourless exactly |
| `c:m` | Two or more colours; `:` only |
| `i:wub`, `i<=wub` | Identity fits within white, blue and black, colourless included |
| `i=wub`, `i>=wub` | Identity exactly these / at least these |
| `i:c` | Colourless identity |

So `:` means "at least" for colours but "at most" for identity. The reason: `i:` asks what fits in a deck, which is Commander's rule. `i:m` is not supported. `<`, `>` and `!=` are not supported for either; use `!c:r`. When Scryfall gives colours only per face, both faces' colours count together (`ScryfallCardMapper.colors`).

### Formats

`standard`, `pioneer`, `modern`, `legacy`, `vintage`, `commander`, `duel`, `pauper` (`CardQuery.FORMATS`).

Aliases: `edh` is commander, `std` is standard, and `dc`, `duelcommander` and `"duel commander"` are duel.

In Duel Commander, "restricted" means banned as commander but fine in the deck. So `f:duel` includes those cards and `restricted:duel` lists them. When importing, a card that Scryfall calls legal in duel, but "not legal" in vintage and also in commander, is stored as not legal in duel, because Scryfall marks a few digital-only and acorn cards wrongly (`ScryfallCardMapper.legalities`).

`f:removal` fails with a hint to use `otag:removal`, since `f:` once meant function.

### Tag labels

Labels come from Scryfall's daily oracle tags file, mapped by `card-tags.txt`. A label covers its tags and all their child tags. Spaces and underscores become hyphens, so `otag:"card advantage"` works. Only labels in `card-tags.txt` exist; any other label silently finds nothing. Labels attach to the card (`oracle_id`), not the printing. The app refreshes them weekly and when the list of labels changes (`ScryfallTags.isStale`), without rebuilding the search index.

### Ownership and decks

- `is:owned` and `own:` look at one Cardmarket **listing**. `is:ownedcard` looks at the **card** in any printing.
- "Owned" means the `owned_item` view, which leaves out copies from orders marked refunded or never received.
- Old links used `o:y`, `o:n` and `o:a` for owned, not owned and all. They still do: unquoted, with the key `o` only, any case. To search rules text for a single letter, write `o:"y"` or `oracle:y`. `o:a` is dropped, not searched.
- `deck:` matches the deck's name (any case, A to Z only) or its id. If both fit, or two decks share a name, all those decks count. Cards on the maybeboard do not match.
- A deck's own printing is shown when the query **requires** a deck, meaning the term is not negated and not inside an `or`. If several are required, only the first typed decides the printing (`CardQuery.requiredDecks`). This printing preference does not leave out the maybeboard.

### Not, and missing data

A negation is `NOT COALESCE((condition), 0)`, so a card with a missing value counts as "does not match" and is kept by the negation.

| Query | A listing without a price or mana value |
|---|---|
| `p:1-`, `mv:3`, `mv!=3` | left out |
| `!p:1-`, `!mv:3` | kept |

`mv!=3` and `!mv:3` therefore differ.

## From matches to results

`CatalogRepository.searchSql` builds one statement with these steps.

1. **Filter** listings in `card_search`. Hidden products are not in that table.
2. **One listing per printing.** Always done, also for "every printing". Listings share a `printing_key` when they are the same Scryfall printing.
3. **One printing per card** when `unique` is true. Cards are grouped by `oracle_id`, or by name when there is none.
4. **Count, sort, page.** The page is chosen on the narrow table, and only those rows get their full `CardSummary`.

### Which listing shows a printing (`listing_rank`)

Computed when the index is built (`CatalogRepository.listingOrder`):

1. Listings that Scryfall itself names (`link_method = CARDMARKET_ID`).
2. Listings that are not split by finish.
3. The lowest product id.

Normally only listings with `listing_rank` 1 are searched. All listings are searched when the query uses `p:`, `is:owned` or `own:`, or sorts by price, because these differ between listings of one printing. Then the best listing **among those that matched** is taken: the cheapest first for a price sort, then the lowest `listing_rank`.

### Which printing shows a card (`card_rank`)

The order in `CatalogRepository.representativeOrder`, among the printings that matched:

1. For a required `deck:`, the deck's own printing.
2. Has an image.
3. Newest release date; no date comes last.
4. A link the app is certain of.
5. Lowest product id.

For **both** price sorts the order is instead: the deck's printing, the lowest price, newest, certain link, lowest id. "Value: high to low" therefore ranks each card by its *cheapest* printing.

**Shortcut.** `card_rank` 1 stores this choice for a search with no conditions. If every term is about the card and not the printing (type, text, mana value, colour, identity, tag, legality, game changer, `is:ownedcard`), the search filters those rows directly. It does not use the shortcut for names (flavour names differ), set, rarity, year, price, `is:owned`, `own:`, `deck:` or price sorts. The code assumes that such fields are equal for every printing of a card. In the data today no card's printings differ in legalities or in the game changer mark, but nothing enforces it.

### Sorts

| Sort | Order | Missing values |
|---|---|---|
| `NAME` | Best match (below), then name ignoring A to Z case, then newest | |
| `PRICE_DESC`, `PRICE_ASC` | Price | Cards without a price are **left out**, and are not in the count |
| `NEWEST` | Release date, newest first; unreleased cards come first | Last |
| `SET` | Set name, then card name | Last |

Every sort ends with the lowest product id, so results never move between calls.

**Best match**, only for `NAME`, and only when the query has name words that must match:

1. The name equals the words.
2. The name starts with the words.
3. A word in the name starts with the words.
4. Everything else.

"The words" are all required name words joined with one space, in the order typed (`CardQuery.requiredName`). Words under `or` or `!` do not count. Consequences:

- `bolt lightning` finds Lightning Bolt but gives it no boost.
- `life and limb` compares with "life limb", so the exact card gets no boost. `"life and limb"` does.
- Flavour names are searched but never boosted.
- `Sol Ring (V.2)` does not equal `sol ring`; it counts as "starts with".

### Paging and count

The count is of rows after collapsing: cards when `unique`, else printings. It comes with the page in the same statement. A page past the end has no rows to carry it, so a second statement counts.

The interface never uses `offset`. *Show more* asks again from the start with 60 more. The server caps a page at 200, and the button disappears when fewer rows come back than were asked for, so the Cards page shows at most 200 results even when the count is higher.

### What is hidden

`card_search` holds products with `is_mtg = 1` and `hidden = 0`. Hidden are Art Series cards always, and unless you own or bought them: oversized cards, tokens, emblems, counters, code, filler and summary cards, and names no Scryfall card has (`Visibility`). No search key shows hidden products.

A listing with no Scryfall card can still be in the index: one you own or bought, or one of the seven cards withdrawn in 2020. It has no type, text, mana value, colours or legalities, so only name, set, rarity, price and `is:owned`/`own:` can find it. The withdrawn cards keep their `oracle_id` and release date, so `y:`, `otag:` and `is:ownedcard` work for them too.

## The index table

`card_search` has one narrow row per visible listing. It exists because joining every product to the wide Scryfall table was most of the search time.

| Columns | From |
|---|---|
| `id_product`, `oracle_id`, `name`, `set_code`, `set_name`, `rarity`, `released_at`, `link_certain`, `has_image` | `product` |
| `printing_key` | Scryfall printing id, or the product id when the listing only borrows its art |
| `listing_rank`, `card_rank` | Computed, see above |
| `type_line`, `oracle_text`, `cmc`, `colors`, `color_identity`, `game_changer`, `legalities`, `flavor_name` | The linked `scryfall_card`, also when only its art is borrowed |

Prices, ownership, decks and tags are not in it. They are read live, so changing them needs no rebuild. There is one extra index, on `oracle_id`.

**When it is rebuilt** (`SearchIndex`):

- Always after the product table is rebuilt (`ProductsRebuiltEvent`).
- At startup (order 5, after the linker's check at order 0) and after a Scryfall import, only if stale.

Stale means the stored stamp differs: `VERSION` (now `3`), the link fingerprint, and the time of the last Scryfall import, joined with `;` under `app_state` key `search.index`. A change to what the columns mean needs a higher `VERSION`. The rebuild deletes and refills the table and writes the stamp in one transaction, so searches see the old contents until it is done.

| Migration | Adds |
|---|---|
| V21 | `scryfall_card.cmc`, `colors` |
| V22 | `card_tag` |
| V23 | `game_changer`, `legalities` |
| V24 | `color_identity` |
| V25 | `card_search` |
| V30 | `flavor_name` in both tables |
| V31 | Index on `card_search(oracle_id)` |
| V32 | `card_rank` |

New Scryfall columns are filled by re-reading the bulk file already on disk (`ScryfallSync.SCHEMA`).

### Performance lessons

These numbers come from comments and the design notes. They were measured on the owner's PC with about 100,000 rows.

| Lesson | Effect |
|---|---|
| Search the narrow table, not the join | The join cost about 0.35 s per query. A `t:` search went from 0.40 s to 0.04 s. |
| Give SQLite a 64 MB page cache; its default is 2 MB (`DatabaseConfig`) | Searches 3 to 4 times faster |
| Rebuild the index as a whole when the data changes | About 1.5 s, never during a search |
| Read lists of card ids once (`IN (SELECT ...)`), not once per row, with an index on `oracle_id` | `deck:`, `is:ownedcard` and `otag:` look up a few rows instead of reading all |
| Store the representative row | Card-only searches skip ranking about 100,000 rows on every keystroke |
| Fetch the full summary only for the page, and the count in the same pass | One request per search |

## The Cards page

### Owned and All compared

| | Owned (default) | All cards (`scope=all`) |
|---|---|---|
| A row is | Listing + finish of your copies | A printing |
| Filtering | Backend gives matching product ids; browser keeps those rows | Backend |
| Filters outside the text | Finish, bought between, gained or lost | None |
| Sorting, grouping, totals | Browser | Backend |
| One per card shows | The deck's printing if you own it, else your most valuable copy | The newest matching printing with art, or the cheapest for price sorts |
| Best match first for names | No | Yes |
| Cards without a price in a value sort | Kept: counted as 0 or placed last | Left out |
| Default sort | Value, high to low | Newest; Name as soon as there is a query |
| Number of rows | All of them | At most 200 |

Further points:

- `p:` in Owned still tests the listing's price, not your copy's. A foil worth 30.00 of a card whose non-foil costs 1.00 is found by `p:-2` and not by `p:10-`, although its tile says 30.00.
- With an empty query the browser keeps every row and does not ask the backend. With any query, products that search does not index drop out.
- `!is:owned` or `!is:ownedcard` in Owned finds nothing.
- In All, the "owned" marker counts copies of the printing (all listings and finishes), or of the card when showing one per card (`cardsView.ownedCounts`).

### Browser filters, in order

`collectionFilter.applyFilter` runs for each row:

1. Drop it if the query did not match its product id.
2. Narrow it to copies acquired within the dates, both ends included, and recompute quantity, value and paid. Drop it if none are left.
3. Finish.
4. Gained or lost: needs a known purchase price and a value today. Exactly zero is neither.

Then `cardsView.groupByCard` merges rows per card if asked. Quantities, value and paid add up. The value of one copy is the average over copies that have a value. The month-ago value is given only if every valued row has one. The merged row counts as foil only when every copy is.

### Browser sorts

| Sort (URL id) | Order | In All |
|---|---|---|
| `value` | Table: value of all copies in the row. Grid: the price on the tile | yes |
| `valueAsc` | Table: value of one copy. Grid: the price on the tile. No value is last | yes |
| `name` | Browser's alphabetical order | yes |
| `newest`, `set` | Then name | yes |
| `gain`, `gainPct`, `change` | Highest first. No gain counts as 0 for `gain` and is last for the others | no |
| `copies` | Then name | no |
| `added` | Newest acquired day, then the copy added last, then name | no |

Rows that tie elsewhere keep the order of the collection, which is total value from high to low.

### URL parameters

| Parameter | Values | Default (absent) |
|---|---|---|
| `q` | The query text | empty |
| `scope` | `all` | your cards |
| `all` | `1` = every printing | one per card |
| `sort` | An id above | by view, see the table |
| `finish` | `foil`, `nonfoil` | any |
| `from`, `to` | `yyyy-MM-dd` | open |
| `gain` | `up`, `down` | any |

Changes replace the current history entry. A sort the current view does not have is ignored but stays in the URL, so it works again after switching back. *Clear* removes `q` and the copy filters, and keeps scope, sort and printings. Grid or table is not in the URL; it is kept in `localStorage` as `fortmox.cards.view`.

Old addresses:

- `/search?...` goes to `/cards` with `scope=all`. Server sort names become ids (`PRICE_DESC` to `value`); an unknown sort is dropped (`cardsView.searchToCards`). The deck page still links to `/search`, so this redirect is in daily use.
- `sort=bought` means `added`.

### The text box

`useUrlSyncedInput` keeps the typed text locally and writes it to the URL, trimmed, 300 ms after the last keystroke. It takes a URL value back only when that value is not one of its own late writes. Binding the box directly to the URL lost letters ("doom" became "do").

### Filter panel and text

The panel has price, year and rarity. `searchQuery.readFilters` reads them from the text, and `writeFilters` puts them back. The file has its own copy of the backend's token pattern, and the two must stay in step.

Read into the panel are only top-level, not negated terms with `:` or `=`: `r:`, a `p:` range, `y:` with four-digit years, and a group holding only `r:` terms. Everything else is left as text. `p>=5` works as a search but does not show in the panel.

When the panel changes:

1. All top-level terms it understands are removed, wherever they stand in the text.
2. A dangling `and` or `&` is removed. Other pieces are kept as typed, joined by single spaces.
3. The panel's values go at the end, always in this order: rarity, price, year. Example: `bolt (r:rare | r:mythic) p:1-10 y:2020`.

If the text has a top-level `or`, the panel shows nothing, and a new filter wraps the text: `(t:goblin or t:elf) r:rare`. Without the wrapping the filter would only bind to the last part. Incomplete years are not written. If the text has the same filter twice, the panel shows the last one, and a change replaces both.

The panel does not repair brackets the way the backend does. With an unclosed bracket the new filter lands inside the open group: `(t:goblin or t:elf` plus Rare becomes `(t:goblin or t:elf r:rare`, which means goblins of any rarity or rare elves, and the panel then shows no filter. A stray `)` is dropped by a panel change, which does no harm.

The *Syntax* panel lists the keys and the labels that at least one card has, with the count in the tooltip. Clicking an example replaces the whole query and keeps the scope.

## Other places that search

| Place | Request | Notes |
|---|---|---|
| Deck, add a card (`AddCard`) | `unique=true`, limit 8, name order | Full language. From 2 characters, 250 ms pause. Enter adds the first result, only when the results belong to the current text. Errors are shown. |
| Scan correction (`ScanPicker`) | `unique=false`, limit 24, name order | Starts with the recognised name. From 2 characters, 300 ms pause. Listings without their own Scryfall printing are dropped **after** the limit. The component can show the recogniser's suggestions first (24 in all), but both callers pass an empty list, so none are shown. Errors are not shown. |
| Card page | Link | `s:<code>`, or `s="<name>"` without a code; `otag:<label>` |
| Deck page | Link | `deck:<name> !is:ownedcard`. `deck.deckTerm` quotes the name when it has spaces or operators, and uses the id when it contains a quote, is empty, or has outer spaces |

The query's format list and aliases (`CardQuery.FORMATS`, `formatKey`) are also used by decks and by the Scryfall import.

## Surprises for a Scryfall user

The left column is general knowledge of Scryfall's syntax. It is not taken from this repository.

| On Scryfall | Here |
|---|---|
| `-t:creature` is not | `!t:creature`. `-t:creature` looks for a name with that text |
| `!"Lightning Bolt"` is the exact name | It means names **without** that phrase. There is no exact name operator |
| `m:` is the mana cost | `m:` is the mana value |
| Long keys: `type:`, `set:`, `name:`, `color:`, `rarity:` | Errors |
| `e:`, `usd`, `eur`, `pow`, `tou`, `a:`, `ft:`, `kw:`, `cn:`, `date:`, `lang:`, `in:`, `order:`, `unique:`, `prefer:` | Errors. Sort and unique are controls on the page |
| `r>=rare` | Not supported; use `(r:rare or r:mythic)` |
| `c<rg`, `c!=r`, `c>=2`, `c:azorius` | Not supported |
| `is:foil`, `is:commander` and many more | Only owned, ownedcard and gamechanger |
| Any Tagger tag in `otag:` | Only the labels in `card-tags.txt` |
| Regular expressions `/.../` and `~` | Plain text |
| Accents and most punctuation can be left out | They must match |
| Bad terms give a warning and the rest runs | The whole search fails |
| Every card in the database | Only what Cardmarket lists and the app does not hide |
| `o:` leaves out reminder text | Reminder text is searched |

## Queries as a specification

These are the cases in `CardQueryTest`.

| Query | Meaning |
|---|---|
| `Lightning  Bolt` | Name has `lightning` and name has `bolt` |
| `"lightning bolt"` | Name has the phrase |
| spaces only, `!`, `()`, `o:a` | No condition |
| `lightning t:instant bolt` | Words used for ranking: `lightning bolt` |
| `bolt !shock` | Ranking words: `bolt` |
| `bolt or shock`, `t:goblin` | Ranking words: none |
| `Protection: red` | Name words `protection:` and `red` |
| `t:"legendary creature" d:draw s:MH3 n:bolt` | Type phrase, rules text, set `mh3`, name |
| `T:goblin` | Keys ignore case |
| `s:Kaladesh` / `s="Born of the Gods"` | Set by code or words / exactly |
| `s>mh3` | Error: isn't supported |
| `r:m r:Rare` | Rarity mythic; rarity rare |
| `r:x` | Error: unknown rarity |
| `m:3 m<=2 m>5 m!=1 m=0.5` | Mana value 3; at most 2; over 5; not 1; one half |
| `m:x` | Error: must be a number |
| `m:2-4 m:-2 m:5-` | 2 to 4; up to 2; 5 or more |
| `p:0-10 p:-1 p:2,5-` | Euro 0 to 10; up to 1; 2.5 or more |
| `y:2020 y:2010-2015 y:-2002` | That year; the range; up to 2002 |
| `p<0.5 y>=2020` | Under 0.50 euro; 2020 or later |
| `p:5` | Error: price is a range |
| `m:-` | Error: needs at least one end |
| `y:20x` | Error: year must be a year |
| `is:owned !is:owned own:2 own>=1` | Owned; not owned; exactly 2; at least 1 |
| `o:y o:n o:a` | Owned; not owned; nothing |
| `o:draw oracle:flying o:"y"` | Rules text, three times |
| `own:1.5` | Error: whole number |
| `p:-1.5` as SQL | `cp.price <= 150` |
| `c:gr c=UW c<=rg` | At least RG; exactly WU; at most RG |
| `c:c c:m c:red` | Colourless; multicoloured; at least R |
| `c:rx` / `c<r` | Error: unknown colour / isn't supported |
| `!t:creature !bolt` | Type lacks creature; name lacks bolt |
| `-bolt` | Name has `-bolt` |
| `Ach! Hans` | Name words `ach!` and `hans` |
| `x:draw` / `t:""` | Error: unknown filter / needs a value |
| `t:goblin OR t:elf` | Either |
| `a b or c` | (a and b) or c |
| `a and b`, `a&b` | Both |
| `a\|b` | Either |
| `c:r (t:goblin or t:dragon)` | Red, and either type |
| `!(t:goblin \| t:elf)` | Neither |
| `"fight or flight"` | One phrase |
| `((bolt))` | Just `bolt` |
| `t:goblin or` | Just `t:goblin` |
| `(t:goblin or t:elf` | Either; the bracket is closed |
| `t:goblin) t:elf` | Both |
| `bolt & !(t:a\|t:b)` | Name, and not either type; missing data counts as no match |
| `i:buw id=wu identity>=b i:c` | Within WUB; exactly WU; at least B; colourless |
| `i:m` | Error: isn't supported |
| `i:wub` as SQL | No R, no G, identity known |
| `c<=rg` as SQL | No W, U or B, colours known |
| `!c:r` as SQL | `NOT COALESCE((has R), 0)` |
| `otag:Removal tag:"card advantage" otag:mana_rock !function:burn` | `removal`; `card-advantage`; `mana-rock`; not `burn` |
| `otag<removal` | Error: isn't supported |
| `f:removal` | Error that suggests `otag:removal` |
| `f:pauper mv:2 cmc:3` | Legal in Pauper; mana value 2; mana value 3 |
| `legal:Modern l:edh banned:legacy restricted:vintage` | Modern; Commander; banned; restricted |
| `is:gc !is:game-changer` | On the list; not on the list |
| `f:duel l:DC restricted:"duel commander"` | Duel Commander each time |
| `l:historic` / `is:foil` | Error: unknown format / names the words `is:` knows |
| `l:vintage` as SQL | Legal or restricted |
| `deck:Kefka !is:ownedcard` | In that deck, owned in no printing |
| `deck:"Edgar Markov"` | Deck name with a space |
| `deck:4 t:creature (deck:a \| deck:b) !deck:c` | Only `4` decides the shown printing |
| `deck>3` | Error |

## Where it is in the code

Backend, under `dk.renner.vault`:

- `catalog/CardQuery`: tokens, grammar, keys, value checks. No SQL.
- `catalog/CatalogRepository`: `search`, `searchSql`, `ownedMatches`, `termsSql`, `setSql`, `colorSql`, `listingOrder`, `representativeOrder`.
- `catalog/SearchQuery`: text, unique, sort, limit, offset.
- `catalog/SearchIndex`: fills `card_search`.
- `catalog/ScryfallCardMapper`: how type, text, colours, legalities and flavour names are stored.
- `catalog/ScryfallTags`, `card-tags.txt`: tag labels.
- `catalog/linking/Visibility`: what is hidden.
- `web/CardController`: the endpoints and the 400 answer.

Frontend, under `frontend/src`:

- `pages/CardsPage.tsx`: the page.
- `lib/cardsView.ts`: sorts, grouping, owned counts, old addresses.
- `lib/collectionFilter.ts`: filters for your copies, gain, totals, URL parameters.
- `lib/searchQuery.ts`: filter panel to text and back.
- `lib/useUrlSyncedInput.ts`, `components/SyncedInput.tsx`: the text box.
- `components/SearchFilters.tsx`, `CollectionFilters.tsx`, `SearchSyntax.tsx`: the panels.
- `components/deck/AddCard.tsx`, `components/ScanPicker.tsx`: the other search boxes.
- `lib/deck.ts` (`deckTerm`): a deck as a search term.

## Tests that pin this behaviour

- `CardQueryTest`: parsing and some SQL, listed above.
- `SetSearchTest`: `aSetCodeFindsOnlyThatSet`, `otherTextFindsSetsByTheWordsOfTheirName`, `equalsIsTheWholeName`, `notASetKeepsCardsWithoutOne`.
- `EndToEndTest`: `searchFindsMtgOnlyAndCollapsesPrintings`, `searchUnderstandsTheQueryLanguage`, `searchAndCardPageUseCardTags`, `searchFiltersByFormatAndGameChangers`, `searchFiltersByOwnedRarityPriceAndRelease`; the deck import test covers `deck:`.
- `ApiAnswersTest`: the 400 message for `r:x`.
- `ScryfallCardMapperTest`: `flavorNameOfACrossoverPrinting`.
- `searchQuery.test.ts`: reading and writing the panel's filters.
- `cardsView.test.ts`: sort defaults, old addresses, owned counts, one per card, grid value sort.
- `collectionFilter.test.ts`: dates, finish, gain, totals, URL parameters.
- `useUrlSyncedInput.test.tsx`: `never loses letters when URL updates arrive late`.
- `cards.test.tsx`: the Cards page in both scopes.

Not pinned by a test: best match order, searching a flavour name, the `card_rank` shortcut giving the same result as the full ranking, tie-breaks, the page cap of 200, and the index stamp. `tools/snapshot.py` compares real search results before and after a change, by hand.
