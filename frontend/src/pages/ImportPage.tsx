import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { api } from '../api/client'
import type { ImportStatus, IngestJob } from '../api/types'
import { ErrorBox } from '../components/Loading'
import { Badge, Button, PageHeader, Panel, type BadgeTone } from '../components/ui'
import { bytes, date, money } from '../lib/format'
import { filesFromDrop } from '../lib/files'

const STATUS_TONE: Record<ImportStatus, BadgeTone> = {
  IMPORTED: 'up', PARTLY_DUPLICATE: 'accent', DUPLICATE: 'neutral', SKIPPED: 'neutral', FAILED: 'down',
}

const STATUS_LABEL: Record<ImportStatus, string> = {
  IMPORTED: 'Imported',
  PARTLY_DUPLICATE: 'Partly new',
  DUPLICATE: 'Already had it',
  SKIPPED: 'Skipped',
  FAILED: 'Failed',
}

export default function ImportPage() {
  const qc = useQueryClient()
  const [jobId, setJobId] = useState<string | null>(null)
  const [dragging, setDragging] = useState(false)
  const [folder, setFolder] = useState('')
  const fileInput = useRef<HTMLInputElement>(null)
  const uploadingRef = useRef<{ sent: number; total: number } | null>(null)
  const [uploading, setUploadingState] = useState<{ sent: number; total: number } | null>(null)
  const setUploading = (u: { sent: number; total: number } | null) => { uploadingRef.current = u; setUploadingState(u) }

  const config = useQuery({ queryKey: ['ingest-config'], queryFn: api.ingestConfig })
  const status = useQuery({ queryKey: ['status'], queryFn: api.status, refetchInterval: 5000 })
  const files = useQuery({ queryKey: ['files'], queryFn: api.files })
  const job = useQuery({
    queryKey: ['job', jobId],
    queryFn: () => api.job(jobId!),
    enabled: !!jobId,
    refetchInterval: (q) => (q.state.data?.done && !uploadingRef.current ? false : 700),
  })

  // When a job finishes, everything derived from imports may have changed.
  const done = job.data?.done && !uploading
  useEffect(() => {
    if (done) {
      qc.invalidateQueries({ queryKey: ['collection'] })
      qc.invalidateQueries({ queryKey: ['files'] })
      qc.invalidateQueries({ queryKey: ['orders'] })
      qc.invalidateQueries({ queryKey: ['pending'] })
      qc.invalidateQueries({ queryKey: ['status'] })
    }
  }, [done, qc])

  const upload = useMutation({
    mutationFn: async (list: File[]) => {
      setUploading({ sent: 0, total: list.length })
      let sent = 0
      try {
        return await api.uploadAll(list, (j) => {
          setJobId(j.id)
          sent = j.total
          setUploading({ sent, total: list.length })
        })
      } finally {
        setUploading(null)
      }
    },
  })
  const scan = useMutation({ mutationFn: (p?: string) => api.scan(p), onSuccess: (j) => setJobId(j.id) })
  const sync = useMutation({ mutationFn: api.sync, onSuccess: () => qc.invalidateQueries({ queryKey: ['status'] }) })

  const onFiles = (list: File[] | FileList | null) => {
    if (list && list.length) upload.mutate([...list])
  }

  return (
    <div className="stack">
      <PageHeader title="Import"
                  subtitle={<>Drop anything: Cardmarket order exports (CSV), price guides and product lists (JSON, also .gz).
                    Files are recognised by their content and nothing is imported twice.</>} />

      <div
        className={`dropzone ${dragging ? 'over' : ''}`}
        onDragOver={(e) => { e.preventDefault(); setDragging(true) }}
        onDragLeave={() => setDragging(false)}
        onDrop={(e) => {
          e.preventDefault()
          setDragging(false)
          filesFromDrop(e.dataTransfer).then(onFiles)
        }}
        onClick={() => fileInput.current?.click()}
        role="button"
        tabIndex={0}
      >
        <input ref={fileInput} type="file" multiple hidden onChange={(e) => onFiles(e.target.files)} />
        <div className="dz-title">Drop files or folders here</div>
        <div className="muted">or click to choose files</div>
        {uploading && <div className="muted small">Uploading {uploading.sent} of {uploading.total} files…</div>}
      </div>

      <Panel title="Scan a folder">
        <p className="muted small panel-intro">You can drop a whole folder above, or have the backend read it directly
          (faster for gigabytes of price guides), e.g. <code>C:\Users\nikla\Documents\git\cardmarket-csv\src\main\resources</code>.</p>
        <form className="toolbar" onSubmit={(e) => { e.preventDefault(); scan.mutate(folder.trim() || undefined) }}>
          <input className="grow" value={folder} onChange={(e) => setFolder(e.target.value)} aria-label="Folder to scan"
                 placeholder={config.data ? `Folder to scan (default: ${config.data.inboxDir})` : 'Folder to scan'} />
          <Button type="submit">Scan folder</Button>
        </form>
      </Panel>

      {(upload.error || scan.error) && <ErrorBox error={upload.error ?? scan.error} />}
      {job.data && <JobPanel job={job.data} uploading={uploading} />}

      <PendingPrompt job={uploading ? undefined : job.data} waiting={!!uploading} />

      <Panel title="Data" actions={<>
        <Button disabled={sync.isPending || status.data?.sync.running} onClick={() => sync.mutate('prices')}>
          Download today's prices
        </Button>
        <Button disabled={sync.isPending || status.data?.sync.running} onClick={() => sync.mutate('catalog')}>
          Refresh card data
        </Button>
      </>}>
        {status.data && (
          <dl className="facts">
            <dt>Price guides</dt>
            <dd>{status.data.prices.snapshots} days{status.data.prices.first && <> · {date(status.data.prices.first)} → {date(status.data.prices.last)}</>}</dd>
            <dt>Cards known</dt><dd>{status.data.products.toLocaleString('da-DK')} Cardmarket products · {status.data.scryfallCards.toLocaleString('da-DK')} Scryfall printings</dd>
            <dt>Orders</dt><dd>{status.data.orders} orders · {status.data.orderLines} articles</dd>
            <dt>Collection</dt><dd>{status.data.collectionCards} cards</dd>
            <dt>Card data synced</dt><dd>{status.data.sync.scryfallSyncedAt ? date(status.data.sync.scryfallSyncedAt) : 'never'}</dd>
            <dt>Card tags synced</dt><dd>{status.data.sync.tagsSyncedAt ? date(status.data.sync.tagsSyncedAt) : 'never'}</dd>
            <dt>Background sync</dt><dd>{status.data.sync.running ? 'Running… ' : ''}{status.data.sync.lastMessage}</dd>
          </dl>
        )}
      </Panel>

      <Panel title="Imported files" count={files.data?.length}>
        {files.error && <ErrorBox error={files.error} />}
        <table className="table compact">
          <thead><tr><th>File</th><th>Type</th><th>Size</th><th>Imported</th><th>Result</th></tr></thead>
          <tbody>
            {files.data?.map((f) => (
              <tr key={f.id}>
                <td className="ellipsis" title={f.fileName}>{f.fileName}</td>
                <td className="muted">{kindLabel(f.kind)}</td>
                <td className="muted">{bytes(f.sizeBytes)}</td>
                <td className="muted">{date(f.importedAt)}</td>
                <td>{f.summary}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </Panel>
    </div>
  )
}

function kindLabel(kind: string) {
  return { ORDER_CSV: 'Orders', PRICE_GUIDE: 'Price guide', PRODUCT_CATALOG: 'Product list' }[kind] ?? kind
}

function JobPanel({ job, uploading }: { job: IngestJob; uploading: { sent: number; total: number } | null }) {
  const total = uploading ? uploading.total : job.total
  const finished = job.done && !uploading
  const pctDone = total ? Math.round((job.processed / total) * 100) : 100
  const counts = job.results.reduce<Record<string, number>>((m, r) => ({ ...m, [r.status]: (m[r.status] ?? 0) + 1 }), {})
  return (
    <Panel title={finished ? 'Import finished' : 'Importing…'} actions={<span className="muted">{job.processed} / {total} files</span>}>
      <div className="progress"><div style={{ width: `${pctDone}%` }} /></div>
      {job.current && <div className="muted small">Working on {job.current}</div>}
      <div className="badges">
        {Object.entries(counts).map(([s, n]) => <Badge key={s} tone={STATUS_TONE[s as ImportStatus]}>{STATUS_LABEL[s as ImportStatus]}: {n}</Badge>)}
      </div>
      <ul className="results">
        {job.results.map((r, i) => (
          <li key={i}>
            <Badge tone={STATUS_TONE[r.status]}>{STATUS_LABEL[r.status]}</Badge>
            <span className="ellipsis" title={r.fileName}>{r.fileName}</span>
            <span className="muted small">{r.message}</span>
          </li>
        ))}
      </ul>
    </Panel>
  )
}

/** After order files are imported, ask whether their cards should go into the collection. */
function PendingPrompt({ job, waiting }: { job?: IngestJob; waiting?: boolean }) {
  const qc = useQueryClient()
  // Only ask about the files from this job; with no job, ask about everything still undecided.
  const ids = job?.done
    ? job.results.filter((r) => r.kind === 'ORDER_CSV' && r.sourceFileId !== null && r.newRecords > 0).map((r) => r.sourceFileId!)
    : undefined
  const scope = job?.done ? 'job' : 'all'
  const pending = useQuery({
    queryKey: ['pending', scope, ids?.join(',')],
    queryFn: () => api.pending(ids),
    enabled: !waiting && (!job || job.done),
  })
  const after = () => {
    qc.invalidateQueries({ queryKey: ['pending'] })
    qc.invalidateQueries({ queryKey: ['collection'] })
    qc.invalidateQueries({ queryKey: ['status'] })
  }
  const accept = useMutation({ mutationFn: () => api.acceptPending(ids), onSuccess: after })
  const decline = useMutation({ mutationFn: () => api.declinePending(ids), onSuccess: after })

  if (waiting || (job && !job.done) || (job?.done && ids?.length === 0)) return null
  const p = pending.data
  if (!p || p.lines === 0) {
    return accept.data ? <div className="notice ok">Added {accept.data.added} entries to your collection.</div> : null
  }
  const value = p.preview.reduce((s, l) => s + l.unitPriceCents * l.quantity, 0)

  return (
    <Panel tone="attention" title={`Add ${p.cards} cards to your collection?`}>
      <p className="muted">{p.lines} order lines {scope === 'job' ? 'from these files' : 'from your imported orders'} aren't in your
        collection yet. Sealed products, accessories and non-Magic cards are left out.</p>
      <div className="pending-preview">
        {p.preview.slice(0, 12).map((l) => (
          <Badge key={l.id}>{l.quantity}× {l.name}{l.foil ? ' ✦' : ''}</Badge>
        ))}
        {p.lines > 12 && <span className="muted small">and {p.lines - 12} more{p.preview.length === p.lines ? ` (${money(value)})` : ''}</span>}
      </div>
      <div className="toolbar">
        <Button variant="primary" disabled={accept.isPending} onClick={() => accept.mutate()}>Add to collection</Button>
        <Button variant="ghost" disabled={decline.isPending} onClick={() => decline.mutate()}>Don't add these</Button>
      </div>
    </Panel>
  )
}
