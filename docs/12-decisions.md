# Design choices and the reasons for them

This page lists the choices that shaped Fort Mox and why they were made, with the date where it is known (all in December 2026). It exists because reasons are the first thing lost when code is rewritten.

The code decides what the app does. This page only explains why. "Owner" marks a choice made by the app's owner. "Measured" means it was tried on real data.

## Foundations

| Choice | Why |
|---|---|
| The app runs locally on the owner's PC, with no server and no account (15 Dec, owner) | The owner asked for it. A hosted version or an app was left for later. |
| Backend and frontend are separate programs that talk over HTTP (15 Dec, owner) | So another platform's interface can be added later without touching the logic. |
| Java and Spring Boot for the backend (15 Dec, owner) | Well proven. The predecessor was a Java command line tool. |
| React, Vite and TypeScript for the frontend (15 Dec) | The owner left this choice open. |
| SQLite, parsed once and stored (15 Dec, owner) | The owner asked to parse each file once and store the result. |
| Plain SQL, no ORM | The reason was not written down. |
| Money is whole euro cents everywhere | One format from database to screen. The reason was not written down. |
| The name changed from Vault to Fort Mox on 17 Dec, but code, folders, database file and environment variables kept "vault" | The reason was not written down. |

## Importing

| Choice | Why |
|---|---|
| Any file can be dropped in, in any order, as often as you like (15 Dec, owner) | The owner wanted to "dump everything" in without thinking. So files are recognised by content, and nothing counts twice. |
| Every imported order and price guide points to the file it came from (15 Dec, owner) | To be able to trace a number back. Order lines and prices are traced through their order or guide date. Product list and Scryfall rows carry no file. |
| Seller names and addresses are never stored, only the seller's username and country | They are in Cardmarket's CSV files but the app has no use for them. |
| Importing orders asks whether the cards go into the collection (owner) | An order is not proof that you still own the card. |
| Orders can be marked refunded or never received (16 Dec) | Their cards must stop counting as owned, while the order stays on record. |
| Every copy has a condition and a date: EX and today unless said otherwise (22 Dec, owner) | So lists and sorting never meet an empty value. |

## Which card is this? (linking Cardmarket to Scryfall)

| Choice | Why |
|---|---|
| Printing first: several Cardmarket listings can be the same Scryfall printing, told apart by finish (16 Dec) | Cardmarket sometimes splits one printing into separate non-foil, foil or etched listings. |
| Every link records its method and a sentence saying why (16 Dec) | The owner can judge a doubtful match, and "certain" is a property of the method, not a guess per card. In practice the sentence is missing on about 2,000 listings, nearly all second listings and special foils. |
| Rules for particular sets are data in `linking-rules.yaml`, not code (16 Dec, owner) | They grow with every odd set, and the owner can read them. |
| Corrections by hand are stored apart (`link_override`) and backed up | Derived data can be rebuilt at any time without losing them. |
| Confirmed by the owner (16 Dec): twin sets and second listings count as certain; seven cards withdrawn in 2020 show no art; oversized cards, tokens and non-cards are hidden unless owned or bought; The List cards under other expansions are second listings; the four versions of Mystical Archive listings are English, Japanese, English etched, Japanese etched; the second LotR Holiday scroll version is the silver foil | Cardmarket's product list does not say these things. |
| Stray Scryfall ids are dropped (18 Dec) | Scryfall gives some Revised, 4th Edition Foreign Black Border, 30th Anniversary and The List printings the Cardmarket id of a gold-bordered World Championship listing. |
| Two 4bb Forests are pinned by a migration (18 Dec, owner checked them) | There the product order is the reverse of the collector number order. |
| Links are rebuilt only when their inputs really changed (18 Dec, owner) | A card does not change once published. Before this, a duplicate price download after midnight caused a full rebuild. |
| When they are rebuilt, everything is rebuilt, not single rows (18 Dec) | The rules compare neighbouring listings, and Scryfall does revise cards. It takes 10 to 15 seconds. |
| Special foil names come from Scryfall's `promo_types` and stay one list (16 Dec, owner) | One vocabulary for surge, ripple, silver foil and so on. |

## What a card is worth

| Choice | Why |
|---|---|
| Value is the higher of Cardmarket's trend and low price, per finish (17 Dec, owner) | Trend lags behind a price spike. Low alone includes played and foreign copies. |
| No trend means no value (17 Dec) | A lone listing before release once made the value chart jump by an absurd amount. |
| A low above 10 times the trend is ignored (18 Dec, owner chose 10) | Single joke listings topped the market page. Real spikes, such as a card being unbanned, stayed between 2 and 5 times trend. |
| The value is defined in one SQL view and one fallback function (17 Dec, owner) | Market movers and collection had drifted apart by using different formulas. |
| Collection change looks back 30 days, market movers 7 (17 Dec) | A month suits a collection; a week suits a market page. |
| Market filter by era, not by legality (17 Dec) | Legality is per card, not per printing, and would hide Commander staples. The modern era starts with 8th Edition, 28 July 2003. |
| Gaps in price history are filled with a straight line between known days (15 Dec, owner) | Guides are missing for days the downloader did not run. |
| The card page's trend and low boxes show Cardmarket's raw numbers (17 Dec) | There you want the source, not the app's own figure. |

## Searching

| Choice | Why |
|---|---|
| Search keys follow Scryfall where both have the idea (18 Dec, owner) | People already know them. `d:` stays as an alias because it was the first choice for rules text. |
| `!` means not, and minus does not (18 Dec, owner) | Minus is used for ranges such as `p:1-5`. |
| Collection and search are one page with an Owned / All switch (18 Dec, owner) | They had grown into two versions of the same browser. |
| Search reads a narrow copy of the data, `card_search` (18 Dec) | Joining to the wide Scryfall table cost about 0.35 s per query. Measured: `t:` went from 0.40 s to 0.04 s. |
| Name search also finds flavour names (20 Dec, owner) | A card such as a crossover Arcane Signet is printed with another name. |
| "What a card does" labels come from Scryfall's tags, not from AI or text rules (18 Dec, owner) | Compared on 150 cards. Scryfall's daily tag file needs no rate limiting. Paging their search for it got the app blocked with HTTP 429. |

## Decks

| Choice | Why |
|---|---|
| A deck card is a Scryfall printing plus finish, not a Cardmarket listing (18 Dec) | A deck is about cards. The listing is only needed for its price. |
| Text import and export follow Moxfield's format (18 Dec, owner) | The owner's decks were there. An exported deck gives back the same text, though the commander is not always recognised when it is imported again ([Decks](07-decks.md)). |
| Adding a card on the deck page always adds to the main board; setting a commander moves the old one to main (21 Dec, owner) | Fewer switches. As a result a second partner commander can only come from a text import or from saving scans as a deck. |
| Which listing prices a deck card prefers an exact printing over a listing that only borrows its art (20 Dec) | A Great Furnace from The List was priced as a foil-only listing. |

## Scanning

| Choice | Why |
|---|---|
| Working in poor light, glare and double sleeves comes first, speed second (17 Dec, owner) | That is how the cards are really scanned. |
| Image match first, text second (17 Dec) | Measured on phone photos: keypoint matching found 9 of 9 cards, reading text alone 6 of 9. Cards before 2020 often lack a readable set code line. |
| A shortlist by fingerprint, then a check by keypoints | The fingerprint is fast but unsure; the check is sure but too slow for 100,000 images. |
| All recognition in Java, no Python (17 Dec) | The scanner needs nothing installed besides the backend. |
| Models with MIT and Apache 2.0 licences were picked, Ultralytics (AGPL) avoided (17 Dec) | Licence. |
| A live viewfinder in the phone's browser, over https with the app's own small certificate authority (17 and 18 Dec, owner) | iPhones give a page the camera only over https. Accepting a self-signed certificate by hand works for about a minute, then new connections fail silently. |
| Ports 5173 and 5174, not 80 and 443 | Those were tried and could not be reached from the phone. |
| The app asks about a doubtful card instead of guessing | A wrong card in the collection is worse than one question. |
| No scan is ever dropped as a double (18 Dec, owner) | An earlier guard refused the next card when it looked like the last one. Now repeats are only marked. |
| Only the quick check blocks the user; reading happens in the background (18 Dec, owner) | Waiting for each read made the rhythm hard to find. |
| Scans wait in sessions and are added in a separate step (18 Dec, owner) | You scan a whole deck, then sort out doubts once. |
| Every frame with a card is kept with its guess and the final answer (17 Dec) | It is the test data for changing recognition. The photos are too big for the git backup. |
| The finish defaults to normal, or to the printing's first finish when it has no normal one (18 Dec, owner) | The camera cannot reliably see foil. |

Findings that cost time and are easy to repeat:

- 1,000 keypoints per reference image were too few for grainy, dim frames. 2,500 made right cards score 150 to 600 where they had scored 16 to 29.
- Removing noise or blur from frames did not help, and neither did grey, contrast or crop changes before fingerprinting.
- Hard frames failed because the fingerprint ranked the right card 18th to 1,400th, so it was never checked. Reading the name to add candidates fixed that.
- General text recognition on the collector line was unreliable. Comparing that corner with each candidate's image works.
- Finding "no card" by learning the background failed for dark cards on dark tables. The corner model's score is used instead.

## Backup

| Choice | Why |
|---|---|
| Backup is a git repository the owner controls, reached with a deploy key (16 Dec) | Private, free, with history, and no service to run. |
| It holds only what cannot be downloaded again (16 and 18 Dec, owner). The collection, decks and card corrections name cards by id; order lines keep the name and text from the order file | Small files, and names would only go stale. |
| Files are fully deterministic: fixed order, no moving timestamps (18 Dec, owner) | A backup's diff should show what the owner changed. Decks used to be one long line that changed every time. |
| It never force-pushes | History is the safety net. |

## Running

| Choice | Why |
|---|---|
| Write transactions take the lock at the start and wait up to 10 minutes; reads never wait (16 Dec) | Page loads failed while a big import ran. |
| The interface retries and shows a banner while the backend is busy or starting | Same reason. |
| Images are fetched from Scryfall once, then served from the local cache | Faster, and gentle on Scryfall. |

## Look

| Choice | Why |
|---|---|
| "Ember" (21 Dec, owner): a quiet warm near-black interface where colour comes from the card art | Earlier versions with textures and panels felt heavy. The owner wanted modern and simple, with the fantasy coming from the art. |
| Differences are never shown by colour alone | Changes in value also carry a sign and an arrow. |
| No badges on card pictures (22 Dec, owner) | They hid the name and mana cost. |
| The Decks list, card page and deck page have separate phone layouts | One layout made the phone page wider than the screen. |
| Text fields are at least 16 px on touch screens | Smaller ones make iPhones zoom in and stay zoomed. |

## Ideas that were considered and left

- Matching other people's collections through their backup repositories, with a share button (asked for on 16 Dec, not built).
- A picture view of a deck (mock-up only).
- A legality filter on the market page (judged not useful).
