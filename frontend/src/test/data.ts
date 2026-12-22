import type {
  CardDetail, CardSummary, CollectionEntry, CollectionItem, Deck, DeckCard, DeckView, OrderLine, OrderSummary, ScanPhoto,
  ScanSession, ScanToAdd,
} from '../api/types'

// Made-up data for the page tests, in the backend's shape. Each builder takes the fields a test cares about.

export function card(over: Partial<CardSummary> = {}): CardSummary {
  return {
    idProduct: 1, name: 'Sol Ring', setName: 'Commander Masters', setCode: 'cmm', collectorNumber: '410', rarity: 'uncommon',
    releasedAt: '2023-08-04', oracleId: 'oracle-ring', matchType: 'EXACT', imageNormal: null, imageArtCrop: null,
    trend: 120, trendFoil: 300, low: 100, lowFoil: 250, avg7: 118, avg7Foil: 290, trendPrev: 100, trendFoilPrev: 300,
    value: 120, valueFoil: 300, valuePrev: 100, valueFoilPrev: 300, linkMethod: 'CARDMARKET_ID', linkCertain: true,
    linkNote: 'Scryfall lists this exact Cardmarket product.', printingId: 'ring-cmm', finish: null, foilTreatment: null,
    imageBack: null, artist: 'Test Artist', ...over,
  }
}

export function entry(c: CardSummary, over: Partial<CollectionEntry> = {}): CollectionEntry {
  const quantity = over.quantity ?? 1
  return {
    card: c, foil: false, quantity, unitValueCents: c.value, valueCents: (c.value ?? 0) * quantity, paidCents: 50 * quantity,
    pricedQuantity: quantity, unitValuePrevCents: c.valuePrev, itemIds: [c.idProduct],
    copies: [{ id: c.idProduct, quantity, unitPriceCents: 50, acquiredOn: '2026-01-10', addedAt: '2026-01-11T10:00:00Z' }],
    ...over,
  }
}

export function item(over: Partial<CollectionItem> = {}): CollectionItem {
  return {
    id: 7, idProduct: 1, quantity: 2, foil: false, condition: 'NM', language: 'English', unitPriceCents: 80,
    acquiredOn: '2026-01-10', sourceOrderLine: null, note: null, addedAt: '2026-01-11T10:00:00Z', ...over,
  }
}

export function orderLine(over: Partial<OrderLine> = {}): OrderLine {
  return {
    id: 31, orderId: '9001', lineNo: 1, idProduct: 1, quantity: 1, name: 'Sol Ring', expansion: 'Commander Masters',
    collectorNumber: '410', rarity: 'Uncommon', condition: 'NM', language: 'English', foil: false, unitPriceCents: 80,
    kind: 'SINGLE', collectionStatus: 'ADDED', purchasedAt: '2026-01-10', orderStatus: null, inCollection: 1, ...over,
  }
}

export function order(over: Partial<OrderSummary> = {}): OrderSummary {
  return {
    orderId: '9001', purchasedAt: '2026-01-10', sellerUsername: 'test-seller', sellerCountry: 'Denmark', articleCount: 2,
    merchandiseCents: 400, shippingCents: 150, feeCents: 10, totalCents: 560, sourceFile: 'orders.csv', status: null,
    statusNote: null, statusAt: null, collectionCards: 2, ...over,
  }
}

export function cardDetail(over: Partial<CardDetail> = {}): CardDetail {
  const c = over.card ?? card()
  return {
    card: c, listings: [c], printings: [c], purchases: [], owned: [], tags: ['ramp'], ownedPrintings: {},
    details: {
      manaCost: '{1}', typeLine: 'Artifact', oracleText: '{T}: Add {C}{C}.', artist: 'Test Artist', finishes: 'nonfoil,foil',
      scryfallUri: 'https://scryfall.com/card/cmm/410', gameChanger: 0,
      legalities: '{"standard":"not_legal","pioneer":"not_legal","modern":"not_legal","pauper":"not_legal","commander":"legal","legacy":"banned","vintage":"restricted","duel":"banned"}',
    },
    ...over,
  }
}

export function deckCard(over: Partial<DeckCard> = {}): DeckCard {
  return {
    id: 11, board: 'main', quantity: 1, finish: 'nonfoil', scryfallId: 'ring-cmm', oracleId: 'oracle-ring', name: 'Sol Ring',
    setCode: 'cmm', setName: 'Commander Masters', collectorNumber: '410', manaCost: '{1}', typeLine: 'Artifact', cmc: 1,
    colorIdentity: '', finishes: ['nonfoil', 'foil'], imageNormal: null, imageArtCrop: null, imageBack: null, artist: 'Test Artist', gameChanger: false,
    canBeCommander: false, idProduct: 1, unitValueCents: 120, owned: 1, ownedPrinting: 1, legal: true, bannedAsCommander: false,
    outsideIdentity: false, tooMany: false, ...over,
  }
}

export function deckView(cards: DeckCard[], deck: Partial<Deck> = {}): DeckView {
  const played = cards.filter((c) => c.board !== 'maybe')
  return {
    deck: {
      id: 5, name: 'Test deck', format: 'commander', description: null, createdAt: '2026-01-01T00:00:00Z',
      updatedAt: '2026-02-03T00:00:00Z', ...deck,
    },
    summary: {
      cards: played.reduce((n, c) => n + c.quantity, 0), maybe: cards.length - played.length, valueCents: 1234, ownedCards: 1,
      missingValueCents: 99, colorIdentity: 'B', gameChangers: 1, commanderArt: null, commanderArtist: null,
      commanders: cards.filter((c) => c.board === 'commander').map((c) => c.name),
    },
    cards,
  }
}

export function session(over: Partial<ScanSession> = {}): ScanSession {
  return { id: 3, name: 'Gix deck', startedAt: '2026-12-01T10:00:00Z', endedAt: null, scanned: 3, pending: 3, ...over }
}

/** A scan waiting to be added; `printingId: null` is one that wasn't recognised. */
export function scan(id: number, over: Partial<ScanPhoto> = {}, toAdd: Partial<ScanToAdd> = {}): ScanToAdd {
  const photo: ScanPhoto = {
    id, file: `2026-12-01/${id}.jpg`, sha256: `${id}`.padStart(8, '0'), contentType: 'image/jpeg', bytes: 1, originalName: null,
    takenAt: `2026-12-01T10:00:${String(id).padStart(2, '0')}Z`, idProduct: null, printingId: `printing-${id}`, finish: null,
    sleeve: 'none', lighting: null, notes: null, name: `Card ${id}`, setCode: 'tst', setName: 'Test Set', collectorNumber: `${id}`,
    imageNormal: null, source: 'live', guide: null, guessPrintingId: null, guessInliers: 100, guessMs: 1000, confirmed: false,
    importState: 'pending', finishes: 'nonfoil,foil', sessionId: 3, versionOptions: null, ...over,
  }
  const known = photo.printingId !== null
  return {
    photo, finish: known ? 'nonfoil' : null, idProduct: known ? 100 + id : null, foil: false, owned: 0,
    problem: known ? null : 'Pick the card', canBeCommander: false, anyNumber: false, versions: [], ...toAdd,
  }
}
