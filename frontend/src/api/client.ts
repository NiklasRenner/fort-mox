import type {
  CardDetail, Era, CardSummary, CollectionEntry, CollectionSummary, IngestJob, MoversView, OrderLine, OrderSummary,
  PendingView, PricePoint, SearchSort, ScanOverview, ScanPhoto, ScanTags, LiveScanResult, ScanIndexStatus,
  CardDataOverview, LinkCandidate, OwnedFilter, OrderDetail, OrderStatus, BackupStatus, BackupVersion, BackupResult, SourceFile, Status, ValuePoint,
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
    } catch { /* connection refused */ }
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

  search: (p: {
    q: string; set?: string; unique?: boolean; sort?: SearchSort; limit?: number; offset?: number
    /** comma list of rarities */ rarity?: string; owned?: OwnedFilter; minPrice?: number; maxPrice?: number
    releasedFrom?: string; releasedTo?: string
  }) =>
    request<CardSummary[]>(`/cards/search${qs(p)}`),
  card: (id: number) => request<CardDetail>(`/cards/${id}`),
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
  orderLines: (orderId: string) => request<OrderLine[]>(`/orders/${orderId}/lines`),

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
  /** One photo with its tags. A photo uploaded before comes back as that one, with duplicate set. */
  uploadScan: (file: File, tags: ScanTags) => {
    const form = new FormData()
    form.append('file', file, file.name)
    for (const [k, v] of Object.entries(tags)) if (v !== undefined && v !== null && v !== '') form.append(k, String(v))
    return request<{ photo: ScanPhoto; duplicate: boolean }>('/scans', { method: 'POST', body: form })
  },
  /** Replaces all tags of a photo. */
  updateScan: (id: number, tags: ScanTags) => request<ScanPhoto>(`/scans/${id}`, json('PUT', tags)),
  deleteScan: (id: number) => request<void>(`/scans/${id}`, { method: 'DELETE' }),
  liveScan: (frame: Blob, guide: string, sleeve: string, force = false) => {
    const form = new FormData()
    form.append('file', frame, 'frame.jpg')
    form.append('guide', guide)
    form.append('sleeve', sleeve)
    form.append('force', String(force))
    return request<LiveScanResult>('/scans/live', { method: 'POST', body: form })
  },
  scanIndex: () => request<ScanIndexStatus>('/scans/index'),
  startScanIndex: () => request<ScanIndexStatus>('/scans/index/start', { method: 'POST' }),
  pauseScanIndex: () => request<ScanIndexStatus>('/scans/index/pause', { method: 'POST' }),
  scanImageUrl: (p: Pick<ScanPhoto, 'id' | 'sha256'>) => `/api/scans/${p.id}/image?v=${p.sha256.slice(0, 8)}`,
}
