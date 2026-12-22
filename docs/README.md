# Fort Mox: how the current system works

These documents describe the app as it was on 22 December 2026 (commit `db7d381`, plus the uncommitted change that keeps scroll positions). They are written for two readers: the owner, and whoever rebuilds the app on another platform. They describe what is there. They do not recommend what to build next.

The code decides. If a page and the code differ, the page is wrong.

## Where to start

| If you want to know | Read |
|---|---|
| What runs, what talks to what, what happens at startup | [01 Architecture](01-architecture.md) |
| Every table and column | [02 Data model](02-data-model.md) |
| How files and downloads become data, and how nothing is counted twice | [03 Import pipelines](03-import-pipelines.md) |
| How a Cardmarket product is matched to a Scryfall printing | [04 Card linking](04-card-linking.md) |
| How a card's value, gains and changes are worked out | [05 Prices and collection value](05-prices-and-collection-value.md) |
| The search language and its results | [06 Search](06-search.md) |
| Decks, deck text and deck checks | [07 Decks](07-decks.md) |
| How scanning works, with every constant | [08 Scanner](08-scanner.md) |
| What is backed up, in what format, and how it is restored | [09 Backup and restore](09-backup-and-restore.md) |
| Every page, feature and user flow | [10 Features and interface](10-features-and-interface.md) |
| Every HTTP endpoint | [11 API](11-api.md) |
| Why things are the way they are | [12 Decisions](12-decisions.md) |
| Bugs, weak spots and surprises | [13 Known issues](13-known-issues.md) |

Each page starts with what a rebuild must not get wrong, and ends with where the code and its tests are.

## The app in one picture

```mermaid
flowchart LR
  subgraph Sources
    CSV[Cardmarket order CSVs]
    PG[Cardmarket price guide, daily]
    PL[Cardmarket product list]
    SF[Scryfall cards and tags]
    IMG[Scryfall images]
    CAM[Phone camera]
  end
  subgraph Stored[Stored as imported]
    ORD[orders]
    PP[price per product and day]
    CM[products]
    SC[printings]
  end
  subgraph Derived[Derived, can be rebuilt]
    PROD[product: listing tied to a printing]
    CUR[current price and value]
    IDX[search index]
  end
  subgraph Own[User data]
    COL[collection]
    DECK[decks]
    PIN[corrected links]
  end
  CSV --> ORD
  PG --> PP
  PL --> CM
  SF --> SC
  ORD & CM & SC & PP & PIN --> PROD
  PP & PROD --> CUR
  PROD --> IDX
  ORD -- you say yes --> COL
  CAM --> REC[recognition on the PC] --> COL
  IMG --> REC
  REC --> DECK
  COL & DECK & PIN & ORD --> GIT[(backup in a git repository)]
```

## Ten rules that carry the app

1. A Cardmarket **listing** is not a Scryfall **printing**. Prices, orders and copies belong to listings. Decks, scans and corrections belong to printings. The `product` table connects them. ([04](04-card-linking.md))
2. A value is the higher of trend and low, per finish. There is no value without a trend, and a low above 10 times the trend is ignored. It is defined in one place. ([05](05-prices-and-collection-value.md))
3. Files are recognised by content. The same file, the same order and the same guide day are each counted once. ([03](03-import-pipelines.md))
4. Past price days cannot be downloaded again and are not in the backup. ([03](03-import-pipelines.md), [09](09-backup-and-restore.md))
5. Derived data is rebuilt as a whole, only when its inputs changed, and never edited by hand. ([01](01-architecture.md))
6. The user's corrections are kept apart from derived data. ([04](04-card-linking.md))
7. A backup file is the same, byte for byte, for the same data. A restore replaces everything. ([09](09-backup-and-restore.md))
8. In search, `!` means not, and conditions apply to printings before results are grouped by card. ([06](06-search.md))
9. The scanner's thresholds only fit its exact models, image sizes and steps. ([08](08-scanner.md))
10. Money is whole euro cents everywhere. ([02](02-data-model.md))

## Words used

| Word | Meaning |
|---|---|
| Product, listing | One item in Cardmarket's catalogue, with a numeric id (`idProduct`). Prices are per listing. |
| Printing | One version of a card in Scryfall: set, collector number and art, with a text id. |
| Oracle card | The card as a rules object, shared by all its printings (`oracle_id`). |
| Finish | Non-foil, foil or etched. A listing can also have a special foil such as surge or silver foil. |
| Treatment | The name of a special foil pattern. |
| Expansion, anchor | Cardmarket's name for a set, and the Scryfall set it was matched to. |
| Copy | One row in the collection: a listing, finish, quantity, condition and date. |
| Pin | A link corrected by hand (`link_override`). |
| Price guide, guide day | Cardmarket's daily price file, and the date in it. |
| Trend, low | Cardmarket's own trend price and its lowest offer. |
| Era | Before or after 28 July 2003 (8th Edition). Used on the market page. |
| Session | One sitting of scanning, for example one deck. |
| Vault | The app's old name, still used in code, folders and settings. |
