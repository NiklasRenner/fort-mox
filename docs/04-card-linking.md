# Linking Cardmarket products to Scryfall printings

This page explains how each Cardmarket product gets its Scryfall printing: the art, the set, the finishes, and how sure the app is. The result is the table `product`, one row per Cardmarket product. It is derived data and is always rebuilt as a whole.

A rebuild of the app must not get these things wrong:

- The steps run in a fixed order, and later steps read what earlier steps wrote.
- "We know which card this is" (`certain`), "this listing is that printing" (`samePrinting`) and "Scryfall's finishes apply to this listing" (`finishesKnown`) are three different facts. Each belongs to the link method.
- A listing that only borrows art must not get a `printing_id`. Its Cardmarket prices are still its own.
- User pins live in their own table and are backed up. They are never stored only in `product`.
- Prices are used only as yes/no evidence ("ever had a foil trend"), never as amounts.
- Owned or bought products are never hidden, except Art Series cards.

## The problem

Cardmarket sells products. Scryfall describes printings. Scryfall gives many printings a `cardmarket_id`, which settles most products exactly, but not all. Cardmarket's product list has only a product id, a name, an expansion number, a metacard number and a date. It has no expansion name, collector number, finish or picture.

A made-up example. Scryfall has one printing, "Ember Fox" in set `abc`, number 12, finishes `nonfoil,foil`, `cardmarket_id` 1001.

| Cardmarket product | Name | Expansion | Ever priced in | What it is | Result |
|---|---|---|---|---|---|
| 1001 | Ember Fox | 50 | non-foil | The printing Scryfall names | `CARDMARKET_ID` |
| 1002 | Ember Fox | 50 | foil | The same printing, foil sold as its own listing | `OTHER_LISTING`, finish not set (see below) |
| 1003 | Ember Fox | 51 | both | A foreign edition with the same card list, which Scryfall does not have | `TWIN_SET`, art borrowed |
| 1004 | Ember Fox | 52 | non-foil | From a small expansion that matches no set | `NAME_ONLY`, art borrowed |

Listing 1002 would get `finish` = `foil`, and 1001 `nonfoil`, if they were the only two visible listings that point at the printing. Here 1003 and 1004 borrow its art, so four listings point at it and the split in [step 16](#how-finishes-are-set-step-16) does not happen.

In this example, expansion 51 has at least 10 different names and is close enough to `abc` to be a twin (see [Anchoring expansions](#step-4-anchoring-expansions)).

## Vocabulary

| Word | Meaning |
|---|---|
| Product, listing | One Cardmarket product, identified by `id_product`. The two words mean the same thing. |
| Printing | One row in `scryfall_card`: one card in one set with one collector number. A printing can come in several finishes. |
| Oracle card | The card regardless of printing. All its printings share `oracle_id`. |
| Expansion | Cardmarket's set. The product list gives only a number (`id_expansion`). |
| Expansion anchor | The one Scryfall set an expansion is compared with, stored in `cm_expansion`. The method is `LINKED`, `SAME_CARDS` or null. |
| Finishes | `product.finishes`: a comma-separated list such as `nonfoil,foil,etched`. Null means "not known for this listing". |
| Finish | `product.finish`: the one finish a listing sells when Cardmarket split the printing. Values are `nonfoil`, `foil`, `etched` or a treatment code such as `silverfoil`. Null means "not split". |
| Foil only | `product.foil_only`: `finishes` is known and does not contain `nonfoil`. |
| Treatment | A special kind of foil, named by Scryfall in `promo_types` (surge, ripple, silver and so on). |
| Special (foil) | A listing that sells only such a foil, an etched foil, or a separate starred foil printing. Method `SPECIAL_FOIL`. |
| Hidden | `product.hidden = 1`: left out of search and lists. |
| Certain | `product.link_certain`: the app shows no doubt about which card this is. |
| Same printing | The listing is that printing, so `product.printing_id` is set and it is shown together with the printing's other listings. |
| Finishes known | Scryfall's finish list is copied to the listing. |
| Stray id | A Scryfall `cardmarket_id` that points at a listing in the wrong expansion. |
| Pin | A user's correction, one row in `link_override`. |

`scryfall_id` and `printing_id` are not the same. `scryfall_id` is the printing whose art and text are shown. `printing_id` is set only when the listing really is that printing.

## The link methods

`LinkMethod` holds the three flags. They are properties of the method, never of a single card.

| Method | certain | finishesKnown | samePrinting | `match_type` | When |
|---|---|---|---|---|---|
| `CARDMARKET_ID` | yes | yes | yes | EXACT | Scryfall carries this product id |
| `MANUAL` | yes | yes | yes | EXACT | The user pinned it |
| `SAME_NUMBER` | yes | yes | yes | EXACT | Name plus the order's collector number give one printing |
| `FREED_PRINTING` | yes | yes | yes | EXACT | A printing left over after a stray id was dropped |
| `OTHER_LISTING` | yes | no | yes | EXACT | A second listing of a printing |
| `SPECIAL_FOIL` | yes | no | yes | EXACT | A special or etched foil sold on its own |
| `TWIN_SET` | yes | no | no | NAME | Same card in the twin set; art borrowed |
| `WITHDRAWN` | yes | no | no | NONE | One of seven cards banned in 2020 |
| `SAME_SET` | no | no | no | NAME | Same name in the anchor set; art borrowed |
| `NAME_ONLY` | no | no | no | NAME | Same name somewhere; art borrowed |
| `NONE` | no | no | no | NONE | Nothing matched |

Things that are easy to miss:

- `TWIN_SET` is certain, but it is not the same printing. We know the card, but Scryfall has no such edition.
- `finishesKnown` is no for `OTHER_LISTING` and `SPECIAL_FOIL` because such a listing may sell only one of the printing's finishes. Their own rules set `finishes` where they can.
- `FREED_PRINTING` counts as certain, although its own note says that which listing is which printing "is a best guess" when there is more than one.
- `match_type` is an older, coarser column. The matching step uses it to find unlinked products (`match_type = 'NONE'`).
- The order of the enum is the order the UI and counts use. It is not the exact order of the steps.

### Note texts

Every link should also store `link_note`, a sentence for the user. These are the templates. Parts in braces are filled in.

| Method or rule | Note |
|---|---|
| `CARDMARKET_ID` | Scryfall lists this exact Cardmarket product. |
| `MANUAL` | You picked this printing: {note} (or "You picked this printing." without a note) |
| `SAME_NUMBER` | Cardmarket numbers this #{order number}, and that is {set} #{number} on Scryfall. Cardmarket sells it as a separate product{reason} Prices are for this product. |
| ... reason, if the printing comes in etched | , most likely the etched foil (Scryfall keeps one printing with finishes: {finishes}). |
| ... reason, otherwise | (often a different foil treatment or a reprint run of the same card). |
| `FREED_PRINTING` | Scryfall gives the Cardmarket id of some {name} printings in {set} to listings in another expansion by mistake. The {n} listings of {name} here without an id take the {n} printings left over, in Cardmarket's product order (which listing is which printing is a best guess). The part in parentheses is left out when n is 1. |
| `SAME_SET` | Same card in {anchor set}, but Scryfall doesn't list this exact Cardmarket product (usually a promo or special version). Art from {set} #{number}. |
| `TWIN_SET` | Cardmarket set #{expansion id} has the same cards as {anchor set} ({coverage}% of its names) but Scryfall has no such set, so it's most likely a foreign-language or alternate-border printing. Art from {set} #{number}. |
| `NAME_ONLY` | Only the name matched: this Cardmarket expansion couldn't be tied to a Scryfall set. Art from the card's regular printing ({set} #{number}). |
| `NONE` (Magic only) | No Scryfall card has this name. |
| `OTHER_LISTING`, in the set | Scryfall has one {name} in {set} (#{product's number}) and it already belongs to another Cardmarket listing in this expansion. Cardmarket sells that printing more than once (a stamp, foil treatment or similar), so this is the same card and art. Prices are for this product. |
| `OTHER_LISTING`, across sets | Scryfall has one {name} in the sets this Cardmarket expansion covers ({set} #{number}), and it already belongs to another Cardmarket listing in this expansion. Then as above. |
| `OTHER_LISTING`, The List | Scryfall's The List has one {name} (#{number}), and another Cardmarket listing already carries its id. Cardmarket sells The List under more than one expansion (such as Mystery Booster 2 reprints), so this is the same card and art. Prices are for this product. |
| `OTHER_LISTING`, silver foil sibling | The non-foil of {set} #{number}: Cardmarket sells it as its own version next to the silver foil one, which Scryfall links. Prices are for this product. |
| `SPECIAL_FOIL`, treatment | The {treatment label} of {set} #{product's number}: Cardmarket sells it as its own listing (only ever priced as foil), next to the regular card's listing. Scryfall has one printing for both. Prices are for this product. |
| `SPECIAL_FOIL`, starred | Scryfall lists this special foil as its own printing, {set} #{number}, without a Cardmarket id; this is the only listing of the card that fits it (only ever priced as foil). Prices are for this product. |
| `SPECIAL_FOIL`, silver foil | The {treatment label} of {set} #{number}: Cardmarket sells it as its own version (only ever priced as foil) next to the non-foil one. Scryfall has one printing for both. Prices are for this product. |
| `SPECIAL_FOIL`, etched | The etched foil of {set} #{number}. Cardmarket sells it as its own listing; Scryfall has one printing with all three finishes. {rule note} Prices are for this product. |
| `WITHDRAWN` | One of the seven cards Wizards of the Coast banned in 2020 for racist and culturally offensive content. Kept in your collection and priced, but shown without art or a Scryfall link. |
| Added by the finish split | Cardmarket sells the non-foil and the foil of this printing as separate listings; this is the {non-foil or treatment label} one (the price guide only has {non-foil or foil} prices for it). |
| Added for a stray id | Scryfall gives this listing's Cardmarket id to {set} #{number}, but a gold-bordered tournament card can't be that printing. |

Two templates read the product's own `collector_number`: `OTHER_LISTING` in the set, and `SPECIAL_FOIL` treatment. After a `SAME_SET` match that column is null unless the user bought the card. In SQLite, joining text with null gives null, so the whole note becomes null and the UI falls back to a general explanation. In December 2026 this was the case for 1,198 of the 1,537 `OTHER_LISTING` rows and 865 of the 1,317 `SPECIAL_FOIL` rows. If a later rule adds its own sentence (finish split, stray id), only that sentence is stored. If the card was bought, the note shows the order's number, even if that number is not the printing's.

## The steps in order

`CardLinker.rebuildProducts` runs all of this in one write transaction. Readers see the old table until it commits. If a step fails, everything is rolled back and the old table and the old fingerprint stay.

```mermaid
flowchart TD
  A[1 Build product rows<br/>CARDMARKET_ID or NONE] --> B[2 Apply pins<br/>MANUAL]
  B --> C[3 Store compared names]
  C --> D[4 Anchor expansions]
  D --> E[5 Drop stray ids]
  E --> F[6a Same number<br/>SAME_NUMBER]
  F --> G[6b Name in anchor set<br/>SAME_SET or TWIN_SET]
  G --> H[6c Name anywhere<br/>NAME_ONLY]
  H --> I[7 Give back freed printings<br/>FREED_PRINTING]
  I --> J[8 Name the expansions]
  J --> K[9 Hide Art Series]
  K --> L[10 Second listings<br/>OTHER_LISTING]
  L --> M[11 Special foils<br/>SPECIAL_FOIL, some OTHER_LISTING]
  M --> N[12 The List<br/>OTHER_LISTING]
  N --> O[13 Etched listings<br/>SPECIAL_FOIL]
  O --> P[14 Withdrawn cards<br/>WITHDRAWN]
  P --> Q[15 Hide non-collectables]
  Q --> R[16 Finishes, split, flags]
  R --> S[17 Explain dropped ids]
  S --> T[Store fingerprint, commit]
  T --> U[Refresh current prices, search index,<br/>scanner index]
```

### Step 1: product rows

`Products.buildProducts` empties `product` and fills it again. The ids come from four places:

- every product in `cm_product`
- every `cardmarket_id` in `scryfall_card`
- every `order_line` with kind `SINGLE`
- every `collection_item`

A product that is only in the price guide gets no row.

`product.name` may not be null. If a collection entry has a product id that is in no order, not in `cm_product` and not on any Scryfall card, the insert fails and so does every rebuild, until the id becomes known or the entry is removed. This can happen when a backup is restored before the product list has been downloaded, because `UserDataSnapshot.restore` and `POST /api/collection/items` do not check the id. At the next start the same failure ends the backend, because the re-link runs in `CardLinker.onStartup`.

If two Scryfall printings carry the same `cardmarket_id`, the one with the smallest Scryfall id (as text) wins. The reason for that choice is not recorded; it makes the result repeatable.

| Column | Value |
|---|---|
| `name` | Scryfall's full name, else the name from the user's orders, else Cardmarket's name |
| `set_name` | Scryfall's, else the expansion name from orders |
| `collector_number` | Scryfall's, else the number from orders |
| `rarity` | Scryfall's, else the order's in lower case |
| `link_method` | `CARDMARKET_ID` when a printing was found, else `NONE` |
| `is_mtg` | 1 when the product has a Scryfall card, or is in `cm_product`, or is in `price_evidence`; else 0 |
| `id_expansion` | Only from `cm_product` |

Values from orders are the largest text value (`MAX`) over all order lines of that product, column by column.

`is_mtg = 0` marks things like Pokemon cards from mixed orders. They keep a row, but the matching steps skip them.

A product that is known only from an order has no expansion number, so it can never match by number or by set. It matches by name only if it also has price evidence; without that it is `is_mtg = 0` and is skipped.

### Step 2: user pins

`Products.applyOverrides` joins `link_override` to `scryfall_card`. It copies the whole identity: ids, name, set, number, rarity, date and art. The method becomes `MANUAL`.

- A pin also wins over an exact Cardmarket id.
- A pin whose Scryfall id no longer exists is skipped without a message. The row stays in `link_override`.
- A pin does not change `is_mtg`.
- A pin for a product that has no row does nothing.

### Step 3: compared names

`Products.storeNames` stores what `CardNames` makes of each name, so the SQL can compare plain columns.

- `scryfall_card`: `match_name`, `kind`, `foil_treatment`. Only rows where `match_name` is null are filled. A Scryfall import replaces all rows and so clears them.
- `product`: `match_name`, `base_name`, `version`, `token`, `kind`. All rows, every time. They come from `product.name` as it is after steps 1 and 2, so a product with a Scryfall link uses Scryfall's name. A bought product without one uses the order's name.

This matters for "(V.n)". In December 2026 the product list had only 25 names with "(V.", and all that were looked at are tokens. For normal cards the version comes only from order files, so in practice only bought listings have one.

The rules are in [Name rules](#name-rules).

### Step 4: anchoring expansions

`ExpansionAnchors.anchorExpansions` rebuilds `cm_expansion`. There is one row per `id_expansion` that has Magic products, with the number of products and how many are `CARDMARKET_ID` (`exact`).

**LINKED.** Count the expansion's `CARDMARKET_ID` products per Scryfall set. The set with the most wins.

- One single linked product is enough. There is no minimum share.
- `coverage` is that count divided by all Magic products of the expansion, rounded to 3 decimals. It is only information.
- There is no rule for ties.
- Pinned products do not vote, because their method is `MANUAL`.

**Expansion name.** Taken from the user's order lines: the most frequent expansion text for products of that expansion. A tie has no rule. Without orders the name is null, because the product list has no expansion names.

**SAME_CARDS.** Only for expansions with no linked product at all. Compare the set of different `base_name` values in the expansion with the set of different `match_name` values in each Scryfall set. On the Scryfall side, Art Series and digital printings are left out. On the Cardmarket side every name counts. A token there keeps its full name (`angel token (white 4/4)`), which never equals Scryfall's `angel`, so tokens make the expansion larger but are never shared. A set qualifies when all three hold:

| Test | Threshold |
|---|---|
| Different names in the expansion | at least 10 |
| Shared names / names in the expansion | at least 0.9 |
| Shared names / names in the Scryfall set | at least 0.3 |

The best set is chosen by highest coverage (shared names / expansion names), then the oldest release date, then the set code. The oldest wins because reprint variants copy the original (code comment).

Example: an expansion has 100 names, 95 of them are in set `leg`, and `leg` has 300 names. 95/100 passes 0.9 and 95/300 passes 0.3, so it is anchored. With 85 shared names it would fail the first of these.

The expansion side uses `base_name`, which keeps " // ". The Scryfall side uses the front face only. Names with " // " therefore never count as shared here.

Expansions that match neither way have a null anchor.

### Step 5: dropping stray ids

`StrayIds.dropStrayIds` handles a known Scryfall error: some Revised, Fourth Edition Foreign Black Border, 30th Anniversary and The List printings carry the Cardmarket id of a gold-bordered World Championship listing.

A link is dropped when all of these hold:

- the product is `CARDMARKET_ID`
- its expansion is `LINKED`
- the printing's set is not the anchor set
- the printing's border is not gold
- every card in the anchor set has a gold border

The product loses its Scryfall ids, set, date and art. The method goes back to `NONE`. Collector number and rarity fall back to the order values. The `exact` count of the expansion goes down. The anchors are not computed again.

The name and the compared names stay as they were, so they are still based on Scryfall's name. A "(V.2)" in Cardmarket's name is not recovered.

The dropped links stay in the temporary table `stray` for steps 7 and 17.

### Step 6: matching by name

`NameMatching.run` works on the waiting list `pend`: Magic products with `match_type = 'NONE'`. The Scryfall side leaves out Art Series but includes digital printings. Each part removes the products it settled.

In all parts, the name must be equal (`product.match_name` = `scryfall_card.match_name`) and tokens match only tokens (`product.token` = whether the printing's `kind` is `TOKEN`).

**6a. Same number.** Only for `LINKED` expansions and products with a collector number, which come from the user's orders. The candidates are printings in the anchor set or its token set (`'t'` plus the set code). The number must be equal to the order's number, or end in `-` plus that number, because The List numbers cards like `XLN-161`. If exactly one printing remains, the product becomes `SAME_NUMBER` and takes everything from Scryfall except the name.

**6b. In the anchor set.** For any anchored expansion. Candidates are printings of the name in the anchor set or its token set.

1. The candidates get a rank by collector number: first by its value as a whole number, then as text. A number that starts with a letter counts as 0.
2. If the product name has a "(V.n)", the candidate whose rank is closest to n wins. With 3 printings, "(V.7)" takes the third.
3. Without a version, or to break a tie, the regular-art order below decides.

If the anchor is `LINKED`, the method is `SAME_SET`, and set name, set code and date come from the printing. If it is `SAME_CARDS`, the method is `TWIN_SET`, set code and date are null, and the set name stays what the order said or null.

In both cases the product's collector number is not changed, and its rarity is filled only if it was empty.

**6c. By name alone.** The best printing of the name anywhere, by the regular-art order. The method is `NAME_ONLY`. Set code and date stay null.

This also catches products in an anchored expansion when the anchor set does not have the name. The note then still says the expansion could not be tied to a set, which is not accurate in that case.

What is left stays `NONE`.

**Regular art first** (`NameMatching.REGULAR_ART_FIRST`). The sort order is:

1. has a picture
2. not digital
3. not a promo
4. black border (a missing border counts as black)
5. no showcase, extended art, inverted or etched frame effect
6. not full art
7. newest release date

The reason is that a promo or special version must not be shown with the art of a pricier variant, or the other way round. There is no further tie-break, so for equal printings SQLite's row order decides.

### Step 7: giving back freed printings

`StrayIds.giveBackFreedPrintings` looks at the names and sets of the printings that lost their stray link.

- **Free printings**: printings of that name in that set, not Art Series, not digital, and not held by a `CARDMARKET_ID`, `MANUAL` or `SAME_NUMBER` product.
- **Waiting listings**: `SAME_SET` products of that name in expansions `LINKED` to that set, with no "(V.n)" and not a token.

They are paired only if all waiting listings are in one expansion, and there are as many of them as free printings. Listings go in product id order, printings in collector number order. The method is `FREED_PRINTING`.

A bought listing with "(V.n)" in its order name is not waiting. If its order number settled it (`SAME_NUMBER`), its printing is not free either and the rest still pairs. If not, the counts differ and nothing in the group is paired.

Example from the tests: Revised has Forests #304, #305 and #306. Listing 8001 holds #304 by id. Scryfall gave #305 and #306 to World Championship listings. Listings 8002 and 8003 then take #305 and #306.

Two Fourth Edition Foreign Black Border Forests are pinned by migration V28, because there the product order is the reverse of the number order: 251140 is #376 and 251139 is #377.

### Step 8: naming expansions

`ExpansionAnchors.nameExpansions` fills `set_name` where it is still null. It uses the expansion's name from orders, else the anchor set's name. For a `SAME_CARDS` expansion without its own name it is the anchor set's name plus " (other printing)".

### Step 9: hiding Art Series

See [What is hidden](#what-is-hidden). It runs here so that the next rules can skip these products. Until step 15, "hidden" therefore means only Art Series.

### Step 10: second listings

`SecondListings.linkOtherListingsInSet`: a `SAME_SET` product becomes `OTHER_LISTING` when

- its printing's set has exactly one printing of that name (digital ones and tokens count, Art Series does not), and
- a `CARDMARKET_ID` product in the same expansion holds that printing.

A pinned product does not count as the holder. This rule changes only the method, `match_type` and note. The collector number stays empty if it was empty.

`SecondListings.linkOtherListings`: the same idea across several sets, for expansions such as LotR Holiday Release. The sets considered are the expansion's `LINKED` anchor, plus every set it has at least 3 `CARDMARKET_ID` links to. A `SAME_SET` or `NAME_ONLY` product becomes `OTHER_LISTING` when

- exactly one non-digital printing in all those sets has its name (`base_name`), and
- the product that Scryfall names for that printing is `CARDMARKET_ID` and in the same expansion.

This rule copies the printing data, except that the name stays and the rarity is filled only if it was empty. Because it uses `base_name`, names with " // " never match here.

### Step 11: special foils

Four rules run in this order. All of them use price evidence, and a listing without any is never taken. They look only at listings that step 10 left as `SAME_SET` or `NAME_ONLY`.

**Special foil of a regular card** (`SpecialPrintings.linkSpecialFoils`, rule kind `SPECIAL_FOIL_LISTING`). A `SAME_SET` product becomes `SPECIAL_FOIL` when

- its set code is in the rule's sets
- it is not hidden
- it has had a foil trend and never a non-foil trend
- the printing it borrows from is held by a `CARDMARKET_ID` product in one of those sets (in any expansion)

It gets `finish` = the printing's treatment, or `foil`, and `finishes` = `foil`.

**Starred foils** (`SpecialPrintings.linkStarredFoils`). This rule is in code, for all sets, and has no entry in the YAML file. Scryfall gives some surge foils their own printing, `83★` next to `83`, often without a Cardmarket id. A `SAME_SET` or `NAME_ONLY` product takes the starred printing when

- it has only ever had foil trends
- it is the only unmatched (`SAME_SET` or `NAME_ONLY`) priced listing of its name in its expansion
- the anchor set (`LINKED` or `SAME_CARDS`) has exactly one printing of the name whose finishes are exactly `foil`, whose number ends in `★`, and that no better-matched product holds

It gets `finishes` = `foil` and `finish` = null, because the printing itself is not split.

**Silver foil next to a linked non-foil** (`SpecialPrintings.linkSilverFoils`, kind `SILVER_FOIL_VERSION`). Works in expansions anchored to the rule's sets. An unmatched product becomes `SPECIAL_FOIL` when

- it has only ever had foil trends, and is the only such unmatched listing of its name in the expansion
- exactly one `CARDMARKET_ID` product of the same name and expansion has only ever had non-foil trends, and its printing also comes in foil

It gets the printing's treatment (or `foil`) as `finish`, and `finishes` = `foil`. The linked product gets `finish` = `nonfoil`, but step 16 still gives it Scryfall's full `finishes`.

**Non-foil next to a linked silver foil** (`SpecialPrintings.linkSilverFoilSiblings`, same kind). The other way round. An unmatched product becomes `OTHER_LISTING` when

- it has had a non-foil trend, and is the only unmatched priced listing of its name in the expansion
- exactly one `CARDMARKET_ID` product of the same name and expansion has had a foil trend and holds a printing with treatment `silverfoil` that also comes in non-foil
- no other product points at that printing with `scryfall_id`. This includes listings that borrow its art, and the unmatched listing itself: if step 6 gave it this printing's art, the rule does not apply.

It gets `finish` and `finishes` = `nonfoil`. The linked product gets `finish` = `silverfoil`. It becomes foil-only only if the split in step 16 also applies, which needs the first listing to have had only non-foil trends and the second only foil trends.

### Step 12: The List

`SecondListings.linkListReprints`, kind `LIST_REPRINT`. A `SAME_SET` product with set code `plst` becomes `OTHER_LISTING` when The List has exactly one printing of the name, and Scryfall names another product id for it. Unlike step 10, the other listing may be in a different expansion. That is the point: Cardmarket sells The List under several expansions.

### Step 13: etched listings

`SpecialPrintings.linkEtchedListings`, kind `ETCHED_LISTING`, once per rule in file order. Per expansion and exact `name`:

- **Unmatched**: the `SAME_SET` products that are not hidden, in product id order.
- **Etched printings**: printings held by a `CARDMARKET_ID` product in the rule's sets, with `etched` in their finishes and no listing with `finish` = `etched` yet, in collector number order.

If the two counts are equal, they are paired one to one. The product becomes `SPECIAL_FOIL` with `finish` and `finishes` = `etched`.

Example: Mystical Archive listings 6001 (English #48) and 6002 (Japanese #111) are linked by id. The unmatched 6003 and 6004 become the etched foils of #48 and #111.

Two limits:

- The names must be equal, including case and any "(V.n)". Linked listings use Scryfall's name, which has no version. A bought listing named "(V.3)" that is not `SAME_NUMBER` therefore never pairs, and because one is then missing from the count, its siblings do not pair either.
- A listing already settled as `SAME_NUMBER` is not in the unmatched count, but its printing still counts as an etched printing, because `finish` = `etched` is set for it only in step 16. The counts then differ and the other etched listing stays `SAME_SET`.

### Step 14: withdrawn cards

`SpecialPrintings.withdrawBannedCards` finds the seven names by `base_name`, in every set and whatever the method was, pins included. It removes the Scryfall id and the art and sets `WITHDRAWN`. Oracle id, set, number and prices stay.

Because both Scryfall ids are then empty, decks and scans find no listing for these cards. A scanned one is shown as not sold on Cardmarket.

### Step 15: hiding the rest

See [What is hidden](#what-is-hidden).

### Step 16: finishes and flags

See [Finishes, foil-only and price evidence](#finishes-foil-only-and-price-evidence).

### Step 17: explaining dropped ids

`StrayIds.explainDroppedIds` adds the stray sentence to the note of every product that lost its link in step 5. It is last because later rules rewrite notes.

Then the fingerprint is stored in the same transaction, so only a finished rebuild counts. After the commit, `ProductsRebuiltEvent` refreshes `current_price` and `card_search`, and the scanner's image index looks for new printings if it is turned on.

## Name rules

All in `CardNames`. The functions are pure and have tests.

| Rule | Example |
|---|---|
| Lower case, independent of the computer's language | `Lightning Bolt` gives `lightning bolt` |
| Scryfall `match_name`: only the part before the first " // " | `Fire // Ice` gives `fire` |
| Cardmarket `version`: the number in " (V.n)" | `Swamp (V.12)` gives 12 |
| Cardmarket `base_name`: everything before " (V.n)"; what follows it is dropped too. Spaces at the ends are removed | `Swamp (V.2)` gives `swamp` |
| Cardmarket `match_name` of a token: the base name up to " token" | `Angel Token (White 4/4)` gives `angel` |
| Cardmarket `match_name` otherwise: the front face of the base name | `Fire // Ice (V.1)` gives `fire` |

`base_name` keeps the back face: `Fire // Ice (V.1)` gives `fire // ice`.

What is not done: accents, apostrophes, commas and hyphens are not normalised, and there is no fuzzy matching. If the two sites spell a name differently, it does not match.

### Tokens and things that are not cards

There are three separate tests.

**`CardNames.isToken`** decides which side of Scryfall to compare with. It is true when the base name ends in " token", or contains " token (" or " token //". `Tokenize` is not a token. Emblems and counters are not tokens in this test, so an emblem without an id does not find Scryfall's emblem and stays `NONE`.

**`CardNames.nameKind`** gives `product.kind`, checked in this order:

| Kind | Name |
|---|---|
| `ART_SERIES` | starts with "art series:" |
| `NON_CARD` | starts with "bounty:", or contains "online code", "arena code", "filler card", "summary card" or "puzzle card" |
| `TOKEN` | ends in " token", " emblem" or " counter"; contains " token (", " token //", " token) //" or " emblem ("; or starts with "emblem " |
| `CARD` | everything else |

A real card whose name starts with "Emblem ", such as Emblem of the Warmind, is therefore treated as a token.

**`CardNames.scryfallKind`** gives `scryfall_card.kind`: `ART_SERIES` for layout `art_series`; `TOKEN` for a type line that starts with "token" or layout `token`, `double_faced_token` or `emblem`; else `CARD`. It never gives `NON_CARD`.

## The rules file

`backend/src/main/resources/linking-rules.yaml` holds what is true for particular sets, so that it can be read and extended without code. `SetRules` loads it at startup. Unknown fields are errors. A rule needs `kind`, `sets` and `matchOn`, and `matchOn` must be the one that kind supports. A mistake in the file stops the app from starting.

`matchOn` only documents and checks the rule. It does not choose between code paths, because each kind supports exactly one value.

| Kind | Sets | matchOn | What it says |
|---|---|---|---|
| `SPECIAL_FOIL_LISTING` | `m3c`, `fic`, `msc` | `PRICES` | The Extras expansions of Commander Modern Horizons 3 (ripple foil), FINAL FANTASY and Marvel Super Heroes (surge foil) sell the special foil of a regular card as its own listing. |
| `SILVER_FOIL_VERSION` | `ltr` | `PRICES` | LotR Holiday Release sells a scroll showcase card's non-foil and silver foil as two listings. Scryfall links one of them; the other is the second finish. |
| `ETCHED_LISTING` | `mh2` | `PRODUCT_ID_ORDER` | Modern Horizons 2 sells the etched foil of its retro frame cards as its own listing. |
| `ETCHED_LISTING` | `sta` | `PRODUCT_ID_ORDER` | Mystical Archive: V.1 English, V.2 Japanese, V.3 English etched, V.4 Japanese etched. Has a `note` that is added to the link note. |
| `LIST_REPRINT` | `plst` | `ONLY_PRINTING` | The List is sold under several expansions. |

The `why` field says where a rule comes from and is not used by code. All five were confirmed by the owner on 16 December 2026.

`note` is used only by `ETCHED_LISTING`. The order of kinds in the file does not matter; the code fixes it.

`withdrawn` lists seven names in lower case: crusade, invoke prejudice, jihad, cleanse, stone-throwing devils, pradesh gypsies, imprison.

## Finishes, foil-only and price evidence

### Price evidence

`price_evidence` has one row per product in any price guide, with two flags: `has_nonfoil` (some guide had a non-foil trend) and `has_foil` (some guide had a foil trend). `PriceRepository.insertPoints` updates it with every guide, and the flags only turn on. A low price without a trend is not evidence. Cardmarket writes 0 for "no price", and that is stored as null.

The table exists so that linking does not read millions of price rows, and so that a normal price guide does not cause a re-link (migration V19). `PriceRepository.rebuildEvidence` recomputes it, which is needed only after stored prices were edited by hand.

Because flags never turn off, one wrong non-foil trend from Cardmarket keeps a listing out of the foil-only rules for good.

### How finishes are set (step 16)

1. `Finishes.setFinishes` copies Scryfall's finishes to every product whose method has `finishesKnown`.
2. A `SAME_NUMBER` product whose printing comes in etched and has a Cardmarket id gets `finish` = `etched`. Its `finishes` stay Scryfall's full list, so `foil_only` stays 0 if that list has `nonfoil`. The same listing found by the etched rule is foil-only.
3. `Finishes.splitFinishListings` handles a printing sold as two listings, one per finish. It applies to printings that at least one `OTHER_LISTING` points at, when
   - the printing comes in both `nonfoil` and `foil`
   - exactly two visible products point at it (`scryfall_id`), and both have price evidence. Listings that only borrow its art count too, so one twin or name-only listing stops the split
   - one has only ever had non-foil trends and the other only foil trends

   Each gets its own `finish` and `finishes`. The foil one's `finish` is the treatment code if the printing has one.
4. `Finishes.setFlags` derives the rest, in this order:

| Column | Rule |
|---|---|
| `foil_only` | `finishes` is known and has no `nonfoil` |
| `image_back` | The printing's back face, only if the product has a front picture |
| `link_certain` | From the method |
| `printing_id` | `scryfall_id` if the method has `samePrinting`, else null |
| `finish` | If still null, the printing has an etched listing, and exactly `foil` or `nonfoil` remains without etched: that one |
| `foil_treatment` | The printing's treatment, if this listing sells it: either its `finish` is that treatment, or no listing of the printing has that finish and this one's `finish` is null or `foil` |

### Why foil-only matters

Cardmarket's guide has non-foil numbers even for printings that exist only in foil. The view `product_price` hides non-foil numbers when `foil_only` is 1 (since migrations V6 and V7). A wrong `foil_only` therefore gives a wrong value.

`foil_only` is 0 whenever `finishes` is null. So a borrowed-art listing, or a second listing that was not split, may show a meaningless non-foil price.

### Treatments

`Treatments.FOILS` lists 25 Scryfall codes with labels, most specific first. A printing's treatment is the first code in that list that is among its `promo_types`. The frontend has the same labels in `lib/listings.ts`. A code missing from the list gives no treatment, and the listing is called just "foil".

The order is: doublerainbow, surgefoil, silverfoil, ripplefoil, galaxyfoil, rainbowfoil, halofoil, textured, stepandcompleat, fracturefoil, raisedfoil, manafoil, gilded, confettifoil, neonink, oilslick, invisibleink, facetfoil, dazzlefoil, dragonscalefoil, cosmicfoil, singularityfoil, chocobotrackfoil, firstplacefoil, embossed.

## What is hidden

| Step | Hidden | Exception |
|---|---|---|
| 9 | Art Series: by product name, by a set name containing "Art Series", or by the linked printing | None, even if owned. Lists leave out hidden products, so owned Art Series cards are not in the collection list either |
| 15 | Set name, expansion name or anchor set name containing "Oversized"; method `NONE`; product kind `TOKEN` or `NON_CARD`; or a linked printing of kind `TOKEN` | Products in `collection_item` or in any `order_line` |

The exception looks at the raw tables. Cards from refunded orders still count, so they stay visible.

`WITHDRAWN` cards are not hidden. Hidden products still have a card page if you open it by id. Search, card lists, printings, the listings panel and the counts on the Card data page leave them out.

## User pins

The user corrects a link on the card page. `PUT /api/cards/{id}/link` with `scryfallId` and an optional `note` stores the pin. `DELETE` on the same address, or a `PUT` without `scryfallId`, removes it. An unknown Scryfall id gives status 400, "Unknown Scryfall card". The UI never sends a note.

`CardLinks.override` runs on the import thread, always does a full rebuild without checking the fingerprint, and answers when it is done. A rebuild takes 10 to 15 seconds on the real data.

**The picker** (`CardLinks.candidates`) lists printings whose `match_name` equals the compared form of Cardmarket's own name, or of the product name if there is none.

- Art Series is left out. Digital printings are included. Tokens and cards of the same name are mixed.
- They are ordered by release date (oldest first), set code, then number.
- At most 300 are returned, and there is no search box. For basic lands with more printings than that, the newest cannot be picked.
- It needs `match_name` to be filled, which only a rebuild does.

**How a pin interacts with the rest**

- It is applied in step 2, so no name rule touches that product.
- It says which printing, not which finish. The product gets all of the printing's finishes. The split rule (step 16) can still narrow them.
- A pinned product does not vote for the anchor and does not count as the holder in the second listing, special foil and etched rules, which look for `CARDMARKET_ID` only. Pinning a listing can therefore turn a sibling from `OTHER_LISTING` into `SAME_SET`.
- Its printing does count as taken for freed printings.
- Two products may be pinned to the same printing.
- A pin on one of the seven withdrawn cards has no effect.

Pins are backed up as `card-links.jsonl` (product id, Scryfall id, note, created at), and only when there is at least one. A restore replaces all pins.

## When links are rebuilt

The stored fingerprint is `app_state` key `linker.fingerprint`, a SHA-256 made by `LinkFingerprint.compute`.

| Input | What is read | Triggers | Does not trigger |
|---|---|---|---|
| `cm_product` | count, largest id, sum of expansion ids | New products, a moved product | A changed name |
| Scryfall | `scryfall.contentHash` | Any change in the first 29 mapped fields of any card, a new or removed card | A new download with the same content; changes only in mana value, colours, legalities, game changer, colour identity, flavour name or stats |
| `price_evidence` | count, sum of each flag | A product's first row, or first trend in a finish | New prices for known finishes |
| `order_line` | count, largest id | Any new order | Order status, edited lines |
| `collection_item` | count and sum of different product ids | A product newly in or fully out of the collection | More copies of the same product |
| `link_override` | every product id and Scryfall id | A new, changed or removed pin | A changed note |
| `linking-rules.yaml` | the bytes | Any edit, comments included | |
| Code | compiled bytes of 15 classes: `CardLinker`, `CardNames`, `Treatments`, `LinkMethod`, all classes in `catalog/linking`, and the `Kind` and `MatchOn` enums of `SetRules` | A changed rule, or a different compiler output | `LinkFingerprint` itself, the enum `CardNames.Kind` |

The Scryfall hash is the sum of one hash per card, so the order of the file does not matter. The 29 fields are wider than what linking reads: they include rules text, artist and image addresses.

**When it is checked**

- at startup, before the price and search tables are checked
- after every batch of imported files, including each scheduled download and duplicates
- after a Scryfall import
- after restoring a backup

A pin rebuilds without a check. Adding or removing a copy by hand does not cause a check. The change counts at the next one.

A rebuild is always complete, because the rules compare neighbouring listings and Scryfall does revise cards.

One trap: a Scryfall import deletes and refills `scryfall_card`, which empties `match_name`, `kind` and `foil_treatment`. If the content hash is unchanged, no rebuild follows and they stay empty. The links are still right, but the picker finds nothing until the next rebuild. (On 22 December 2026 no row was in this state.) The opposite trap: after a change to `CardNames` or `Treatments`, the rebuild does not recompute those three columns for Scryfall rows that already have them. They change at the next Scryfall import that is followed by a rebuild.

## In the frontend

`lib/linkMethod.ts` gives each method a label, an explanation and a badge. It never decides whether a link is certain; that comes from the backend.

| Method | Label | Badge on tiles |
|---|---|---|
| `CARDMARKET_ID` | Exact | |
| `MANUAL` | Pinned by you | |
| `SAME_NUMBER` | Same number | |
| `FREED_PRINTING` | Left-over printing | |
| `OTHER_LISTING` | Same printing | |
| `SPECIAL_FOIL` | Special foil | |
| `TWIN_SET` | Other printing | |
| `WITHDRAWN` | Banned 2020 | Banned |
| `SAME_SET` | Same set | Variant |
| `NAME_ONLY` | Name only | ≈ Art |
| `NONE` | Not found | No art |

**`IdentityNote`** on the card page has four states:

| State | Shown |
|---|---|
| `WITHDRAWN` | Nothing |
| `MANUAL` | "Printing pinned by you", with Change and Undo |
| Certain | Only a quiet "Wrong printing?" link; the reason is in its tooltip |
| Not certain | The label, the note, a warning that the art may be another version, and a button "Pick the right printing" |

The reason shown is `linkNote`, or the general explanation if the note is null.

**`PrintingPicker`** outlines the current match by set code and collector number. A product without a set code or number (`TWIN_SET`, `NAME_ONLY`, most `SAME_SET`) has no outline. After a pin, all cached data is loaded again.

**`lib/listings.ts`** handles printings with several listings:

- `sells(listing, foil)`: a listing with `finish` null sells every finish. Otherwise `nonfoil` sells non-foil, and anything else counts as foil.
- `listingFor(card, listings, foil)`: which listing prices a finish. The card itself if it sells it; else the first other listing with finish null, `nonfoil` or `foil`; else any other that sells it; else the card itself.
- `samePrinting` and `printingKey`: compare by `printingId`, or by product when there is none (`product:1004`).
- `finishesOf`: which finish buttons to show. It uses Scryfall's list if there is one, else which trends exist. The card page passes the finishes of `scryfall_id`, so a listing with borrowed art gets the finishes of the borrowed printing.
- `tileFoilBadge`: the name of a special foil on a tile.

**Listings of one printing on the backend.** Search shows one listing per printing: `CARDMARKET_ID` first, then one that is not split, then the lowest product id (`CatalogRepository.listingOrder`). The listings panel appears when a printing has more than one, ordered by finish: null, nonfoil, foil, etched, others.

**Decks and scans** choose a listing for a printing and finish in `Printings.listings`, in this order: a listing split to exactly that finish; one that is the printing before one that borrows its art; one priced in that finish; a plain foil before a special one; visible before hidden; lowest id. Listings whose `finish` is a different one are left out. A treatment code such as `silverfoil` is not equal to `foil`, so when a printing is split into `nonfoil` and `silverfoil`, its foil has no listing in decks and scans, unless another listing borrows its art, which is then used. In December 2026, 358 printings were sold as a special foil without a plain foil listing (`finish` null or `foil`).

**The Card data page** (Settings) shows the counts per method, the user's uncertain cards and every expansion with its anchor. It counts only visible Magic products. In the expansion table, "Exact" adds up `CARDMARKET_ID`, `MANUAL`, `SAME_NUMBER`, `FREED_PRINTING`, `OTHER_LISTING`, `SPECIAL_FOIL` and `WITHDRAWN`.

## Measured result

All 125,608 rows of `product`, hidden ones included, December 2026. The Card data page shows lower numbers because it leaves hidden products out.

| Method | Products | Share |
|---|---|---|
| `CARDMARKET_ID` | 102,784 | 81.8% |
| `NAME_ONLY` | 8,024 | 6.4% |
| `NONE` | 6,947 | 5.5% |
| `SAME_SET` | 3,717 | 3.0% |
| `OTHER_LISTING` | 1,537 | 1.2% |
| `SPECIAL_FOIL` | 1,317 | 1.0% |
| `TWIN_SET` | 1,227 | 1.0% |
| `WITHDRAWN` | 33 | under 0.1% |
| `FREED_PRINTING` | 12 | under 0.1% |
| `SAME_NUMBER` | 8 | under 0.1% |
| `MANUAL` | 2 | under 0.1% |

Certain: 106,920 (85.1%). Not certain: 18,688 (14.9%), of which 6,947 are `NONE` and hidden unless owned or bought. Tied to a printing (`samePrinting`): 105,660 (84.1%).

`SAME_NUMBER` is small because collector numbers come only from the user's own orders. The two `MANUAL` rows match the two pins that migration V28 adds.

`product.finish`: null 123,804, `surgefoil` 571, `nonfoil` 365, `silverfoil` 350, `ripplefoil` 264, `etched` 208, `foil` 38, `galaxyfoil` 8.

## What is not solved

These groups follow from the rules. How many products are in each was not measured.

- **Versions Scryfall does not link** (`SAME_SET`): several printings of a name in one set, with no id, number or rule to tell the listings apart. The art is a guess.
- **Expansions without an anchor** (`NAME_ONLY`): fewer than 10 names, or a mixed content that is under 90% of any one set.
- **Names that are missing from the anchor set** (`NAME_ONLY`), for example in an expansion that covers several Scryfall sets.
- **Names with " // "**: they match by front face in step 6, but not for `SAME_CARDS` anchors, second listings across sets, or starred foils.
- **Emblems and counters without an id**: `NONE`.
- **Different spellings** between the two sites.
- **New sets that split finishes**: until a rule is added, such listings stay `SAME_SET`, or `OTHER_LISTING` if the set has one printing of the name and a linked listing in the same expansion holds it.
- **Split printings whose art is borrowed**: the finish split does not run, so both listings count as selling every finish.
- **Etched groups with unequal counts**: nothing is paired.
- **Freed printings with more than one listing**: paired by order, which was wrong for the two Forests pinned in V28.
- **Twin editions**: the art shown is from the other edition, with its border and language.

## Checking a change

`tools/snapshot.py` records what the running app shows and compares two recordings. It only reads.

```
python tools/snapshot.py take before/ --db data/vault.db
  ... change the rule, restart the backend, wait for the rebuild ...
python tools/snapshot.py take after/ --db data/vault.db
python tools/snapshot.py compare before/ after/
```

- Pass `--db`. Without it there is no `product-table.json`, which is the most useful file for linking, and no fixed sample of catalog cards.
- It records 14 searches with 5 sort orders, 2 grouping modes and 6 filters, the collection, market movers, card data, all owned cards, 400 random products (seed 42, the same ones as long as the product list has not changed) and 6 known tricky ones: 735313, 735332, 566519, 567741, 716208, 718045.
- `--ignore field1,field2` leaves out fields that were changed on purpose.
- `compare` prints at most 8 differences per file. For a rule change, compare the two `product-table.json` files directly to see every changed product.
- The product table section does not record `foil_treatment`, `image_back`, `match_type` or the compared names.
- The exit code is 0 when all is equal and 1 when something differs.

A refactor should show no differences. A rule change should show only the ones that were meant. Take both recordings on the same data: a price guide imported in between changes prices, and new orders or Scryfall data change links.

## Migrations

| Migration | What it added |
|---|---|
| V1 | `cm_product`, `scryfall_card`, `product` with `match_type` |
| V2 | Turned stored zero prices into null |
| V3 | Layout, digital and border on Scryfall cards; `product.hidden` |
| V5 | `link_method`, `link_note`, `id_expansion`, `cm_expansion`, `link_override` |
| V6, V7 | `finishes`, then `foil_only` as a plain column, because the first view was slow |
| V8 | `link_certain` |
| V10 | `printing_id` and `finish` |
| V11 | Compared names and kinds |
| V12 | Index on `product.scryfall_id` |
| V13 | `promo_types` and `foil_treatment` |
| V14 | `product.image_back` |
| V19 | `price_evidence`, filled from stored prices |
| V28 | The two pinned Forests |

V5's comment says a `LINKED` expansion has "most of its products" linked. The code needs only one.

## Where it is in the code

Backend, under `dk.renner.vault`:

- `catalog/CardLinker`: the order of the steps, when to rebuild
- `catalog/LinkFingerprint`: what makes the links stale
- `catalog/LinkMethod`: the methods and their three flags
- `catalog/CardNames`: name rules and kinds
- `catalog/Treatments`: special foil codes and labels
- `catalog/CardLinks`: counts, expansions, picker, pins
- `catalog/linking/Products`: rows, pins, stored names
- `catalog/linking/ExpansionAnchors`: anchors and expansion names
- `catalog/linking/StrayIds`: wrong Scryfall ids and freed printings
- `catalog/linking/NameMatching`: number, set and name matching
- `catalog/linking/SecondListings`: second listings and The List
- `catalog/linking/SpecialPrintings`: special, starred, silver and etched foils, withdrawn cards
- `catalog/linking/Visibility`: what is hidden
- `catalog/linking/Finishes`: finishes and derived flags
- `catalog/linking/SetRules`: reads `resources/linking-rules.yaml`
- `catalog/ScryfallSync`, `catalog/ScryfallCardMapper`: the content hash and its 29 fields
- `prices/PriceRepository`: price evidence
- `decks/Printings`: which listing prices a printing in a finish
- `sync/UserDataSnapshot`: backup and restore of pins
- `web/CardDataController`: the endpoints

Frontend, under `src`:

- `lib/linkMethod.ts`: labels, badges, explanations
- `lib/listings.ts`: finish labels, which listing to price by
- `components/card/IdentityNote.tsx`: the note, "Wrong printing?", undo
- `components/card/PrintingPicker.tsx`: the picker
- `components/card/ListingsPanel.tsx`: listings of one printing
- `pages/CardDataPage.tsx`: the overview

## Tests that pin this behaviour

- `CardNamesTest`: `scryfallNamesByFrontFace`, `cardmarketVersionsAndTokens`, `kinds`
- `TreatmentsTest`: `picksTheFoilTreatmentFromScryfallPromoTypes`, `labelsInSql`
- `SetRulesTest`: `bundledRulesLoad`, `aRuleMustMatchOnDataItsKindSupports`, `typosAreErrorsNotSilentlyIgnored`
- `EndToEndTest`:
  - `pinnedPrintingsOverrideTheLinkerAndAreBackedUp`
  - `cardmarketsCollectorNumberSettlesSplitListings` (`SAME_NUMBER`, then `OTHER_LISTING`)
  - `foilOnlyPrintingsShowNoNonFoilPrice`
  - `bannedCardsTokensAndNonCards`
  - `finishSplitListingsGetOneFinishEach`
  - `mysticalArchiveEtchedListingsFollowVersionOrder`
  - `modernHorizons2EtchedListingsGoUnderTheirRetroPrinting`
  - `scryfallIdsPointingAtAWorldChampionshipCardAreIgnored`
  - `startupSkipsTheRebuildWhenNothingChanged`
  - `onlyNewCardDataMakesTheLinksStale`
- `ScanImportTest`: `theListingThatIsThePrintingWinsOverOneThatBorrowsItsArt`, `aListingPricedInTheFinishWinsAmongArtBorrowers`
- Frontend: `lib/listings.test.ts`, and "lets you pin another printing" in `pages/cards.test.tsx`

No test covers `SAME_CARDS` anchors and `TWIN_SET`, `SPECIAL_FOIL_LISTING`, starred foils, both silver foil rules, The List, second listings across several sets, "(V.n)" ranking, or the regular-art order.
