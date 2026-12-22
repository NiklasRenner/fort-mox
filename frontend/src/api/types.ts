// Mirrors the backend's JSON. Money is always euro cents (integers).

export interface CardSummary {
  idProduct: number
  name: string
  setName: string | null
  setCode: string | null
  collectorNumber: string | null
  rarity: string | null
  releasedAt: string | null
  oracleId: string | null
  /** EXACT: Scryfall knows this Cardmarket product. NAME: matched by name, art may be another printing. */
  matchType: 'EXACT' | 'NAME' | 'NONE'
  imageNormal: string | null
  imageArtCrop: string | null
  trend: number | null
  trendFoil: number | null
  low: number | null
  lowFoil: number | null
  avg7: number | null
  avg7Foil: number | null
  /** About a month before the latest price guide. */
  trendPrev: number | null
  trendFoilPrev: number | null
  /** What a copy is worth: the higher of trend and low (trend lags spikes; low alone includes bad and foreign
   *  copies). Null when there is no trend. *Prev is about a month earlier. */
  value: number | null
  valueFoil: number | null
  valuePrev: number | null
  valueFoilPrev: number | null
  /** How the Cardmarket product was tied to a Scryfall printing (see CardLinker on the backend). */
  linkMethod: LinkMethod
  /** We know which card this is (backend LinkMethod.certain); otherwise the art may be another version. */
  linkCertain: boolean
  /** Plain-language reason for the link, e.g. which anchor set and collector number were used. */
  linkNote: string | null
  /** The Scryfall printing this listing is; null when it only borrows the art of one. */
  printingId: string | null
  /** What this listing sells when Cardmarket split its printing by finish: nonfoil, foil, etched or a special foil
   *  by Scryfall's name (surgefoil, silverfoil, ...); null = every finish. */
  finish: string | null
  /** Scryfall's name for this listing's special foil, when we know its foil is one (see lib/listings.ts). */
  foilTreatment: string | null
  /** Back face of a double-faced card, else null. */
  imageBack: string | null
  /** Who drew the art shown. */
  artist: string | null
}

export type LinkMethod = 'CARDMARKET_ID' | 'MANUAL' | 'SAME_NUMBER' | 'FREED_PRINTING' | 'OTHER_LISTING' | 'SPECIAL_FOIL' | 'WITHDRAWN' | 'SAME_SET' | 'TWIN_SET' | 'NAME_ONLY' | 'NONE'

export interface LinkCandidate {
  id: string
  name: string
  setName: string
  setCode: string
  collectorNumber: string
  releasedAt: string | null
  imageNormal: string | null
  promo: boolean
  borderColor: string | null
  cardmarketId: number | null
}

export interface MethodCount { method: LinkMethod; certain: boolean; products: number; owned: number }

export interface CardExpansion {
  idExpansion: number
  name: string | null
  anchorSetCode: string | null
  anchorSetName: string | null
  /** LINKED: Scryfall gives Cardmarket ids for this set. SAME_CARDS: a reprint with the same card list (e.g. foreign white-bordered). */
  anchorMethod: 'LINKED' | 'SAME_CARDS' | null
  coverage: number | null
  products: number
  exact: number
  manual: number
  sameNumber: number
  sameSet: number
  twinSet: number
  nameOnly: number
  none: number
  owned: number
  ownedUncertain: number
}

export interface CardDataOverview { methods: MethodCount[]; expansions: CardExpansion[] }

export interface CardDetails {
  manaCost?: string
  typeLine?: string
  /** Power/toughness, loyalty or defense, per face like typeLine (" // 9/7" when only the back has one). */
  stats?: string
  oracleText?: string
  flavorText?: string
  /** the other name a crossover printing carries (Secret Lair Marvel etc.), e.g. "Earth's Mightiest Emblem" */
  flavorName?: string
  artist?: string
  imageLarge?: string
  imageBack?: string
  /** A single-faced card's printed back (the Magic back, or e.g. Collector's Edition's own). */
  cardBack?: string
  finishes?: string
  frameEffects?: string
  promo?: number
  fullArt?: number
  scryfallUri?: string
  cardmarketUri?: string
  /** Scryfall's legalities for the formats search knows, as JSON: {"modern":"banned","commander":"legal",...} */
  legalities?: string
  /** 1 when the card is on Commander's game changer list */
  gameChanger?: number
}

export interface OrderLine {
  id: number
  orderId: string
  lineNo: number
  idProduct: number
  quantity: number
  name: string
  expansion: string | null
  collectorNumber: string | null
  rarity: string | null
  condition: string | null
  language: string | null
  foil: boolean
  unitPriceCents: number
  kind: 'SINGLE' | 'OTHER'
  collectionStatus: string | null
  purchasedAt: string
  /** Set when the whole order was refunded or never arrived. */
  orderStatus: OrderStatus | null
  /** Copies from this line in your collection (not counted as owned while the order is marked). */
  inCollection: number
}

export type OrderStatus = 'REFUNDED' | 'NOT_RECEIVED'

export interface OrderDetail {
  order: OrderSummary
  lines: OrderLine[]
}

export interface CollectionItem {
  id: number
  idProduct: number
  quantity: number
  foil: boolean
  condition: string
  language: string | null
  unitPriceCents: number | null
  acquiredOn: string
  sourceOrderLine: number | null
  note: string | null
  addedAt: string
}

export interface CardDetail {
  card: CardSummary
  details: CardDetails
  /** Every Cardmarket listing of this card's printing, itself included (usually just one). */
  listings: CardSummary[]
  printings: CardSummary[]
  purchases: OrderLine[]
  owned: CollectionItem[]
  /** What the card does (removal, ramp ...), from Scryfall Tagger; search with f:<tag>. */
  tags: string[]
  /** Copies you own of each printing of this card, keyed by Scryfall printing id (or "product:<id>" for a listing
   *  that only borrows its art); see printingKey in lib/listings. */
  ownedPrintings: Record<string, number>
}

/** One f: label and how many cards have it (backend ScryfallTags). */
export interface CardTag {
  name: string
  cards: number
}

export interface PricePoint {
  date: string
  estimated: boolean
  low: number | null
  trend: number | null
  avg: number | null
  avg1: number | null
  avg7: number | null
  avg30: number | null
  lowFoil: number | null
  trendFoil: number | null
  avgFoil: number | null
  avg1Foil: number | null
  avg7Foil: number | null
  avg30Foil: number | null
}

export interface CollectionEntry {
  card: CardSummary
  foil: boolean
  quantity: number
  unitValueCents: number | null
  valueCents: number | null
  paidCents: number
  pricedQuantity: number
  unitValuePrevCents: number | null
  itemIds: number[]
  copies: CollectionCopy[]
}

/** One collection item behind a row. acquiredOn is yyyy-MM-dd (the order date for cards from orders). */
export interface CollectionCopy {
  id: number
  quantity: number
  unitPriceCents: number | null
  acquiredOn: string
  /** when it went into the collection (ISO instant) */
  addedAt: string
}

export interface CollectionSummary {
  cards: number
  uniquePrintings: number
  valueCents: number
  /** Paid for the copies with a known purchase price (and a value today). */
  paidCents: number
  /** Today's value of those same copies: gain = pricedValueCents - paidCents. */
  pricedValueCents: number
  /** Value of every copy on previousPriceDate, about a month back. */
  valuePrevCents: number
  priceDate: string
  previousPriceDate: string
}

export interface ValuePoint {
  date: string
  valueCents: number
  estimated: boolean
}

export type ImportStatus = 'IMPORTED' | 'PARTLY_DUPLICATE' | 'DUPLICATE' | 'SKIPPED' | 'FAILED'

export interface ImportResult {
  fileName: string
  kind: 'ORDER_CSV' | 'PRICE_GUIDE' | 'PRODUCT_CATALOG' | 'UNKNOWN'
  status: ImportStatus
  message: string
  sourceFileId: number | null
  newRecords: number
  duplicateRecords: number
}

export interface IngestJob {
  id: string
  startedAt: string
  total: number
  processed: number
  current: string | null
  done: boolean
  results: ImportResult[]
}

export interface PendingLine {
  id: number
  idProduct: number
  name: string
  expansion: string | null
  quantity: number
  foil: boolean
  unitPriceCents: number
  purchasedAt: string
}

export interface PendingView {
  lines: number
  cards: number
  preview: PendingLine[]
}

export interface SourceFile {
  id: number
  sha256: string
  fileName: string
  kind: string
  sizeBytes: number
  importedAt: string
  summary: string | null
}

export interface Status {
  products: number
  cardmarketProducts: number
  scryfallCards: number
  orders: number
  orderLines: number
  collectionCards: number
  prices: { snapshots: number; first: string | null; last: string | null }
  sync: { autoDownload: boolean; running: boolean; lastMessage: string; scryfallSyncedAt: string | null; tagsSyncedAt: string | null }
  /** What the backend is doing right now (imports, rebuilds), oldest first. Pages still work meanwhile. */
  busy: string[]
}

export interface Mover {
  card: CardSummary
  foil: boolean
  fromCents: number
  toCents: number
  changePct: number
}

/** Period of a printing's set release; MODERN = 8th Edition (28 Jul 2003) onward. */
export type Era = 'ALL' | 'MODERN' | 'PRE_MODERN'

export interface MoversView {
  from: string
  to: string
  risers: Mover[]
  fallers: Mover[]
}

export interface OrderSummary {
  orderId: string
  purchasedAt: string
  sellerUsername: string
  sellerCountry: string
  articleCount: number
  merchandiseCents: number
  shippingCents: number
  feeCents: number
  totalCents: number
  sourceFile: string
  status: OrderStatus | null
  statusNote: string | null
  statusAt: string | null
  /** Collection cards that came from this order. */
  collectionCards: number
}

export type SearchSort = 'NAME' | 'PRICE_DESC' | 'PRICE_ASC' | 'NEWEST' | 'SET'

/** catalog/CatalogRepository.SearchResult: one page, and how many rows the search finds in all */
export interface SearchResult {
  cards: CardSummary[]
  count: number
}

/** Backup & sync to a git repository. */
export interface BackupStatus {
  keyReady: boolean
  /** "ecdsa-sha2-nistp256 AAAA… vault-backup", to paste into GitHub's deploy keys */
  publicKey: string | null
  remoteUrl: string | null
  /** The repository already had a backup when connecting: restore it or replace it. */
  awaitingChoice: boolean
  changesPending: boolean
  running: boolean
  lastSyncAt: string | null
  lastError: string | null
  lastErrorAt: string | null
}

export interface BackupVersion {
  id: string
  message: string
  time: string
}

export interface BackupResult {
  changed: boolean
  version?: BackupVersion
}

// ----- Scan page (backend scans package) -----

export type ScanFinish = 'nonfoil' | 'foil' | 'etched'
export type ScanSleeve = 'none' | 'single' | 'double'

/** What a photo shows and how it was taken. Every field is optional. */
export interface ScanTags {
  idProduct?: number | null
  printingId?: string | null
  finish?: ScanFinish | null
  sleeve?: ScanSleeve | null
  lighting?: string | null
  notes?: string | null
  /** live scanner: the user accepted or fixed the label (left as is when not sent) */
  confirmed?: boolean
  /** this printing answers "which version?" (another printing does so by itself) */
  versionPicked?: boolean
}

export interface ScanPhoto {
  id: number
  /** path under data/scans */
  file: string
  sha256: string
  contentType: string
  bytes: number
  originalName: string | null
  takenAt: string
  idProduct: number | null
  printingId: string | null
  finish: ScanFinish | null
  sleeve: ScanSleeve | null
  lighting: string | null
  notes: string | null
  /** from the labelled printing, null when unlabelled */
  name: string | null
  setCode: string | null
  setName: string | null
  collectorNumber: string | null
  imageNormal: string | null
  /** photo = Scan page upload, live = the live scanner */
  source: 'photo' | 'live'
  /** the scanner's on-screen guide as fractions of the frame, "x,y,w,h" */
  guide: string | null
  /** what the recogniser said (scryfall id) and its score */
  guessPrintingId: string | null
  guessInliers: number | null
  guessMs: number | null
  /** the user accepted or fixed the label */
  confirmed: boolean
  /** on the add-to-collection list: pending; then added or skipped. null = never on it */
  importState: 'pending' | 'added' | 'skipped' | null
  /** the finishes the labelled printing comes in, e.g. "nonfoil,foil" (Scryfall) */
  finishes: string | null
  /** the scan session it was scanned in (null: scanned before sessions existed) */
  sessionId: number | null
  /** printing ids it could be, comma-separated, while the version is still to be picked; see ScanToAdd.versions */
  versionOptions: string | null
}

// ----- Live scanner -----

/** A Scryfall printing as the recogniser returns it. finishes: Scryfall's list, e.g. "nonfoil,foil". */
export interface ScanCard {
  id: string
  oracleId: string | null
  name: string
  setCode: string
  setName: string
  collectorNumber: string
  imageNormal: string | null
  finishes: string | null
}

export interface ScanCandidate {
  card: ScanCard
  /** SIFT matches that fit one card outline: 60+ sure, 30-59 probably, below that not found */
  inliers: number
  similarity: number
  /** the card's corners in the frame as fractions [x0,y0,…,x3,y3], or null */
  corners: number[] | null
}

/** NO_CARD: nothing card-shaped in the frame; the photo isn't saved */
export type ScanVerdict = 'SURE' | 'MAYBE' | 'NONE' | 'NO_CARD' | 'NO_INDEX'

export interface LiveScanResult {
  /** null when no card was found (NO_CARD) */
  photo: ScanPhoto | null
  result: {
    verdict: ScanVerdict
    best: ScanCandidate | null
    /** other versions it could be (same art, or its stamped promos) */
    printings: ScanCandidate[]
    /** the photo itself settled which of those versions it is; when not, it's asked on Add scanned cards */
    printingRead: boolean
    /** other cards from the shortlist that scored something, for "not this card" */
    others: ScanCandidate[]
    indexed: number
    millis: number
  }
}

export interface ScanIndexStatus {
  enabled: boolean
  running: boolean
  phase: string
  indexed: number
  total: number
  failed: number
  etaMinutes: number | null
  error: string | null
}

export interface ScanOverview {
  total: number
  labelled: number
  /** where the photos are stored, on the PC */
  folder: string
  recent: ScanPhoto[]
}

/** One sitting at the live scanner, e.g. one deck. endedAt null: the open one, new scans join it. */
export interface ScanSession {
  id: number
  name: string
  startedAt: string
  endedAt: string | null
  /** cards the scanner kept in it */
  scanned: number
  /** of those, still waiting on Add scanned cards */
  pending: number
}

/** A scanned card waiting to be added to the collection (Scan > Add scanned cards). */
export interface ScanToAdd {
  photo: ScanPhoto
  /** the finish it will be added in: the one picked, else normal (or the printing's only finish) */
  finish: ScanFinish | null
  /** the Cardmarket listing it would be added as; null when it can't be added yet */
  idProduct: number | null
  foil: boolean
  /** copies of this printing in this finish already in the collection */
  owned: number
  /** why it can't be added yet, or null */
  problem: string | null
  /** could lead a Commander deck: offered first when picking the commander */
  canBeCommander: boolean
  /** a basic land or the like: copies scanned one after the other are expected, not a repeat */
  anyNumber: boolean
  /** the printings it could be when the scanner couldn't tell, the suggested one first; else empty */
  versions: ScanCard[]
}

export interface ScanImportOutcome {
  added: number
  skipped: number
  /** scans that couldn't be added (no card, no finish, not sold on Cardmarket) */
  notAdded: number[]
  /** the deck the scans also went into, when asked */
  deckId: number | null
  deckCards: number
}

/** Also register the scans as a deck: an existing one (deckId) or a new one (newName). */
export interface ScanDeckTarget {
  deckId?: number
  newName?: string
  format?: string
  /** scans that go on the commander board */
  commanders?: number[]
}

/** Is there a card in a frame? (score: the corner model's, a logit) */
export interface ScanProbe {
  card: boolean
  score: number
}

// ----- decks (backend decks.DeckService, decks.DeckImporter) -----

export type DeckBoard = 'commander' | 'main' | 'maybe'
export type DeckFinish = 'nonfoil' | 'foil' | 'etched'

export interface Deck {
  id: number
  name: string
  /** a search format key: commander, modern, ... */
  format: string
  description: string | null
  createdAt: string
  updatedAt: string
}

export interface DeckCard {
  id: number
  board: DeckBoard
  quantity: number
  finish: DeckFinish
  scryfallId: string
  oracleId: string | null
  name: string
  setCode: string | null
  setName: string | null
  collectorNumber: string | null
  manaCost: string | null
  typeLine: string | null
  cmc: number | null
  /** WUBRG letters */
  colorIdentity: string | null
  finishes: DeckFinish[]
  imageNormal: string | null
  imageArtCrop: string | null
  imageBack: string | null
  artist: string | null
  gameChanger: boolean
  canBeCommander: boolean
  /** the Cardmarket listing that prices it (card page link); null when Cardmarket doesn't sell this printing */
  idProduct: number | null
  unitValueCents: number | null
  /** copies in your collection, any printing */
  owned: number
  /** copies of this very printing */
  ownedPrinting: number
  /** false: not legal in the deck's format; null: unknown */
  legal: boolean | null
  /** it is this deck's commander, and the format allows it only in the deck (Duel Commander) */
  bannedAsCommander: boolean
  outsideIdentity: boolean
  tooMany: boolean
}

export interface DeckSummary {
  /** commander + main deck */
  cards: number
  maybe: number
  valueCents: number
  ownedCards: number
  missingValueCents: number
  colorIdentity: string | null
  gameChangers: number
  /** the first commander's art (Scryfall art crop) */
  commanderArt: string | null
  /** Who drew it. */
  commanderArtist: string | null
  commanders: string[]
}

export interface DeckView {
  deck: Deck
  summary: DeckSummary
  cards: DeckCard[]
}

export interface DeckLineProblem {
  lineNo: number
  raw: string
  message: string
}

export interface DeckImportReport {
  deckId: number
  cards: number
  problems: DeckLineProblem[]
  notes: DeckLineProblem[]
}

/** A Scryfall printing (backend decks.Printings.Printing), for "change printing" */
export interface DeckPrinting {
  id: string
  oracleId: string
  name: string
  setCode: string
  setName: string
  collectorNumber: string
  releasedAt: string | null
  finishes: string | null
  imageNormal: string | null
}

/** The Cards page's Owned view: owned listings matching the query, and those in the printing a deck: term names. */
export interface OwnedMatches {
  ids: number[]
  preferred: number[]
}
