import type {
  BackupResult, BackupStatus, BackupVersion, CardDataOverview, CardDetail, CardSummary, CardTag, CollectionEntry,
  CollectionSummary, DeckBoard, DeckFinish, DeckImportReport, DeckPrinting, DeckView, Era, IngestJob, LinkCandidate,
  LiveScanResult, MoversView, OrderDetail, OrderStatus, OrderSummary, OwnedMatches, PendingView, PricePoint,
  ScanDeckTarget, ScanImportOutcome, ScanIndexStatus, ScanOverview, ScanPhoto, ScanProbe, ScanSession, ScanTags,
  ScanToAdd, SearchResult, SearchSort, SourceFile, Status, ValuePoint,
} from './types'

/** The only place that knows URLs. Pages call these functions through react-query. */

/**
 * Whether the backend answers. While it starts (database migrations) it doesn't listen yet, and the dev proxy
 * answers 502: requests then wait and retry instead of failing, and the layout shows a banner.
 */
export type Connection = 'ok' | 'waiting'
let connection: Connection = 'ok'
const listeners = new Set<() => void>()
const setConnection = (c: Connection) => {
  if (c === connection) return
  connection = c
  listeners.forEach((l) => l())
}
export const connectionState = {
  get: () => connection,
  subscribe: (l: () => void) => { listeners.add(l); return () => { listeners.delete(l) } },
}

export const RETRY = { delaysMs: [500, 1000, 2000, 3000, 5000], giveUpAfterMs: 180_000 }
const UNREACHABLE = "Can't reach the backend. Is it running on port 8080?"
const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms))

/** fetch, retried while the backend can't be reached. Safe for any method: such a request never got there. */
async function fetchWhenUp(url: string, init?: RequestInit): Promise<Response> {
  const started = Date.now()
  for (let attempt = 0; ; attempt++) {
    let res: Response | undefined
    try {
      res = await fetch(url, init)
    } catch (e) {
      if (init?.signal?.aborted) throw e // timed out or cancelled: don't retry
      /* connection refused */
    }
    if (res && res.status !== 502 && res.status !== 504) {
      setConnection('ok')
      return res
    }
    if (Date.now() - started >= RETRY.giveUpAfterMs) {
      setConnection('ok')
      throw new Error(UNREACHABLE)
    }
    setConnection('waiting')
    await sleep(RETRY.delaysMs[Math.min(attempt, RETRY.delaysMs.length - 1)])
    init?.signal?.throwIfAborted()
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetchWhenUp(`/api${path}`, init)
  if (res.status === 503) throw new Error(UNREACHABLE)
  if (!res.ok) {
    let message = res.status === 413 ? 'Upload too large for one request' : `${res.status} ${res.statusText}`
    try {
      const body = await res.json()
      if (body?.message) message = body.message
      else if (body?.detail) message = body.detail
    } catch { /* not json */ }
    throw new Error(message)
  }
  if (res.status === 204) return undefined as T
  const text = await res.text()
  return (text ? JSON.parse(text) : undefined) as T
}

/** A plain-text answer (deck export). */
async function requestText(path: string): Promise<string> {
  const res = await fetchWhenUp(`/api${path}`)
  if (!res.ok) throw new Error(`${res.status} ${res.statusText}`)
  return res.text()
}

/** How long the live scanner waits for the PC: the quick "is there a card?" check, and reading a card. */
// a card is read in about 2 s on the PC; a request that takes far longer is lost, and is better sent again
export const PROBE_TIMEOUT_MS = 4_000
export const LIVE_TIMEOUT_MS = 12_000

function timeout(ms: number): AbortSignal {
  const c = new AbortController()
  setTimeout(() => c.abort(new DOMException('The PC took too long to answer', 'TimeoutError')), ms)
  return c.signal
}

const json = (method: string, body?: unknown): RequestInit => ({
  method,
  headers: { 'Content-Type': 'application/json' },
  body: body === undefined ? undefined : JSON.stringify(body),
})

const qs = (params: Record<string, string | number | boolean | undefined | null>) => {
  const s = new URLSearchParams()
  for (const [k, v] of Object.entries(params)) if (v !== undefined && v !== null && v !== '') s.set(k, String(v))
  const out = s.toString()
  return out ? `?${out}` : ''
}

export const api = {
  status: () => request<Status>('/status'),

  /**
   * One page of cards, and how many cards (or printings, with unique false) the search finds in all. q carries every
   * filter, in the search box's query language (backend catalog/CardQuery).
   */
  search: (p: { q: string; unique?: boolean; sort?: SearchSort; limit?: number; offset?: number }) =>
    request<SearchResult>(`/cards/search${qs(p)}`),
  /** Product ids of owned listings matching a query, for the Cards page's Owned view. */
  ownedMatches: (q: string) => request<OwnedMatches>(`/cards/owned-matches${qs({ q })}`),
  card: (id: number) => request<CardDetail>(`/cards/${id}`),
  cardTags: () => request<CardTag[]>('/cards/tags'),
  history: (id: number, days = 0) => request<PricePoint[]>(`/cards/${id}/history${qs({ days })}`),
  movers: (p: { minCents?: number; era?: Era; foil?: boolean; limit?: number }) => request<MoversView>(`/market/movers${qs(p)}`),

  collection: () => request<CollectionEntry[]>('/collection'),
  collectionSummary: () => request<CollectionSummary>('/collection/summary'),
  valueHistory: () => request<ValuePoint[]>('/collection/value-history'),
  pending: (sourceFileIds?: number[]) =>
    request<PendingView>(`/collection/pending${qs({ sourceFileIds: sourceFileIds?.join(',') })}`),
  acceptPending: (sourceFileIds?: number[]) =>
    request<{ added: number }>('/collection/pending/accept', json('POST', { sourceFileIds })),
  declinePending: (sourceFileIds?: number[]) =>
    request<{ declined: number }>('/collection/pending/decline', json('POST', { sourceFileIds })),
  addItem: (item: { idProduct: number; quantity: number; foil: boolean; condition?: string; unitPriceCents?: number | null; acquiredOn?: string; note?: string }) =>
    request<{ id: number }>('/collection/items', json('POST', item)),
  updateItem: (id: number, item: { quantity: number; condition?: string | null; note?: string | null }) =>
    request<void>(`/collection/items/${id}`, json('PUT', item)),
  deleteItem: (id: number) => request<void>(`/collection/items/${id}`, { method: 'DELETE' }),

  /** One request. Use {@link uploadAll} for user selections, which can be any size. */
  upload: (files: File[], jobId?: string) => {
    const form = new FormData()
    files.forEach((f) => form.append('files', f, f.name))
    return request<IngestJob>(`/ingest/upload${qs({ jobId })}`, { method: 'POST', body: form })
  },

  /**
   * Uploads in batches (max 20 files / ~150 MB per request) so huge drops, like a folder of 100+ price guides,
   * stay under server limits. All batches land in one import job. Reports the job after the first batch.
   */
  uploadAll: async (files: File[], onJob: (job: IngestJob) => void) => {
    const batches: File[][] = []
    let current: File[] = []
    let size = 0
    for (const f of files) {
      if (current.length && (current.length >= 20 || size + f.size > 150 * 1024 * 1024)) {
        batches.push(current)
        current = []
        size = 0
      }
      current.push(f)
      size += f.size
    }
    if (current.length) batches.push(current)

    let job: IngestJob | undefined
    for (const batch of batches) {
      job = await api.upload(batch, job?.id)
      onJob(job)
    }
    return job
  },
  scan: (path?: string) => request<IngestJob>('/ingest/scan', json('POST', { path })),
  job: (id: string) => request<IngestJob>(`/ingest/jobs/${id}`),
  files: () => request<SourceFile[]>('/ingest/files'),
  ingestConfig: () => request<{ inboxDir: string }>('/ingest/config'),
  sync: (what: 'prices' | 'catalog') => request<Status['sync']>(`/sync/${what}`, json('POST')),

  orders: () => request<OrderSummary[]>('/orders'),
  order: (orderId: string) => request<OrderDetail>(`/orders/${encodeURIComponent(orderId)}`),
  setOrderStatus: (orderId: string, status: OrderStatus | null, note?: string) =>
    request<OrderDetail>(`/orders/${encodeURIComponent(orderId)}/status`, json('PUT', { status, note })),

  cardData: () => request<CardDataOverview>('/card-data'),
  cardDataProducts: (expansion?: number, uncertain = true) =>
    request<CardSummary[]>(`/card-data/products${qs({ expansion, uncertain })}`),
  linkCandidates: (id: number) => request<LinkCandidate[]>(`/cards/${id}/candidates`),
  pinLink: (id: number, scryfallId: string, note?: string) =>
    request<void>(`/cards/${id}/link`, json('PUT', { scryfallId, note })),
  unpinLink: (id: number) => request<void>(`/cards/${id}/link`, { method: 'DELETE' }),

  backupStatus: () => request<BackupStatus>('/backup/status'),
  backupCreateKey: (replace = false) => request<BackupStatus>(`/backup/key${qs({ replace })}`, json('POST')),
  backupConnect: (url: string) => request<BackupStatus>('/backup/connect', json('POST', { url })),
  backupDisconnect: () => request<BackupStatus>('/backup/disconnect', json('POST')),
  backupSync: () => request<BackupResult>('/backup/sync', json('POST')),
  backupHistory: () => request<BackupVersion[]>('/backup/history'),
  backupRestore: (id: string) => request<BackupResult>(`/backup/restore/${id}`, json('POST')),
  backupReplace: () => request<BackupResult>('/backup/replace', json('POST')),

  scans: (limit = 30) => request<ScanOverview>(`/scans${qs({ limit })}`),
  /** Replaces all tags of a photo. */
  updateScan: (id: number, tags: ScanTags) => request<ScanPhoto>(`/scans/${id}`, json('PUT', tags)),
  liveScan: (frame: Blob, guide: string, sleeve: string, force = false) => {
    const form = new FormData()
    form.append('file', frame, 'frame.jpg')
    form.append('guide', guide)
    form.append('sleeve', sleeve)
    form.append('force', String(force))
    // a phone can lose a request without an error (Wi-Fi dozing): give up rather than wait forever
    return request<LiveScanResult>('/scans/live', { method: 'POST', body: form, signal: timeout(LIVE_TIMEOUT_MS) })
  },
  probeFrame: (frame: Blob) => {
    const form = new FormData()
    form.append('file', frame, 'probe.jpg')
    return request<ScanProbe>('/scans/live/probe', { method: 'POST', body: form, signal: timeout(PROBE_TIMEOUT_MS) })
  },
  scansToAdd: () => request<ScanToAdd[]>('/scans/to-add'),
  scanSessions: () => request<ScanSession[]>('/scans/sessions'),
  /** the open session, or null (the next card scanned starts one) */
  currentScanSession: async () => (await request<ScanSession | undefined>('/scans/sessions/current')) ?? null,
  /** ends the open session and starts a new one */
  startScanSession: (name?: string) => request<ScanSession>('/scans/sessions', json('POST', { name: name ?? null })),
  updateScanSession: (id: number, patch: { name?: string; ended?: boolean }) =>
    request<ScanSession>(`/scans/sessions/${id}`, json('PATCH', patch)),
  /** Deletes a session (or "earlier"): its waiting cards leave the list; added cards and the photos stay. */
  deleteScanSession: (key: string) =>
    request<{ dropped: number }>(`/scans/sessions/${encodeURIComponent(key)}`, { method: 'DELETE' }),
  /** add: into the collection; skip: off the list (still in the deck); remove: off the list and not in the deck */
  acceptScans: (add: number[], skip: number[], deck?: ScanDeckTarget, remove: number[] = []) =>
    request<ScanImportOutcome>('/scans/to-add/accept', json('POST', { add, skip, remove, deck })),
  skipScan: (id: number) => request<void>(`/scans/to-add/${id}/skip`, { method: 'POST' }),
  scanIndex: () => request<ScanIndexStatus>('/scans/index'),
  startScanIndex: () => request<ScanIndexStatus>('/scans/index/start', { method: 'POST' }),
  pauseScanIndex: () => request<ScanIndexStatus>('/scans/index/pause', { method: 'POST' }),
  scanImageUrl: (p: Pick<ScanPhoto, 'id' | 'sha256'>) => `/api/scans/${p.id}/image?v=${p.sha256.slice(0, 8)}`,

  decks: () => request<DeckView[]>('/decks'),
  deck: (id: number) => request<DeckView>(`/decks/${id}`),
  createDeck: (d: { name: string; format?: string }) => request<{ id: number }>('/decks', json('POST', d)),
  updateDeck: (id: number, d: { name: string; format: string; description: string | null }) =>
    request<void>(`/decks/${id}`, json('PUT', d)),
  deleteDeck: (id: number) => request<void>(`/decks/${id}`, { method: 'DELETE' }),
  /** A new deck from pasted deck text (Moxfield's export and the like). */
  importDeck: (d: { name: string; format?: string; text: string }) => request<DeckImportReport>('/decks/import', json('POST', d)),
  /** Pasted text into a deck; replace empties it first. */
  importIntoDeck: (id: number, text: string, replace: boolean) =>
    request<DeckImportReport>(`/decks/${id}/import`, json('POST', { text, replace })),
  exportDeck: (id: number) => requestText(`/decks/${id}/export`),
  /** Add copies of a printing (scryfallId) or of a search result (idProduct); no finish = the printing's first. */
  addDeckCard: (id: number, c: { scryfallId?: string; idProduct?: number; finish?: DeckFinish; board?: DeckBoard; quantity?: number }) =>
    request<{ id: number }>(`/decks/${id}/cards`, json('POST', c)),
  /** Quantity 0 removes the row. */
  changeDeckCard: (id: number, cardId: number, c: { quantity?: number; board?: DeckBoard; scryfallId?: string; finish?: DeckFinish }) =>
    request<void>(`/decks/${id}/cards/${cardId}`, json('PATCH', c)),
  deckPrintings: (oracleId: string) => request<DeckPrinting[]>(`/decks/printings/${oracleId}`),
}
