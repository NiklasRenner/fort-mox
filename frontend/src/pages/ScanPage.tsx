import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { api } from '../api/client'
import type { CardSummary, ScanPhoto } from '../api/types'
import CardImage from '../components/CardImage'
import { ErrorBox, Loading } from '../components/Loading'
import { Badge, Button, ButtonLink, Field, PageHeader, Panel, Segmented } from '../components/ui'
import { bytes } from '../lib/format'
import {
  FINISHES, LIGHTING, SLEEVES, cardLabel, conditionsLabel, loadSettings, saveSettings, tagsFrom, tagsOf,
  type ScanSettings,
} from '../lib/scanLabel'
import { useDebounced } from '../lib/useDebounced'

/**
 * Takes photos of cards to build a labelled dataset for card recognition later. Made for a phone: the file input
 * opens the camera app (works over plain http, unlike a live camera feed). Card, finish, sleeve and lighting stay
 * set between photos, so a series is one tap per photo.
 */
export default function ScanPage() {
  const [settings, setSettingsState] = useState<ScanSettings>(() => loadSettings())
  const setSettings = (patch: Partial<ScanSettings>) => setSettingsState((s) => {
    const next = { ...s, ...patch }
    saveSettings(next)
    return next
  })
  const overview = useQuery({ queryKey: ['scans'], queryFn: () => api.scans(30) })
  const queryClient = useQueryClient()
  const refresh = () => queryClient.invalidateQueries({ queryKey: ['scans'] })

  const camera = useRef<HTMLInputElement>(null)
  const gallery = useRef<HTMLInputElement>(null)
  const [queue, setQueue] = useState(0)
  const [last, setLast] = useState<{ text: string; tone: 'up' | 'down' | 'neutral' } | null>(null)

  async function upload(files: FileList | null) {
    if (!files?.length) return
    const list = Array.from(files)
    const tags = tagsFrom(settings)
    setQueue((n) => n + list.length)
    for (const f of list) {
      try {
        const r = await api.uploadScan(f, tags)
        setLast(r.duplicate
          ? { text: `Already saved as #${r.photo.id}`, tone: 'neutral' }
          : { text: `Saved #${r.photo.id} · ${cardLabel(r.photo)} · ${bytes(r.photo.bytes)}`, tone: 'up' })
      } catch (e) {
        setLast({ text: `${f.name}: ${e instanceof Error ? e.message : String(e)}`, tone: 'down' })
      } finally {
        setQueue((n) => n - 1)
        refresh()
      }
    }
  }

  const data = overview.data
  return (
    <div className="stack scan-page">
      <PageHeader title="Scan"
                  actions={<ButtonLink to="/scan/live">Live scanner</ButtonLink>}
                  subtitle={data
                    ? <>Photos of your cards, kept as test data for card recognition. {data.total} photos, {data.labelled} labelled.</>
                    : 'Photos of your cards, kept as test data for card recognition.'} />

      <div className="scan-grid">
        <div className="stack">
          <Panel title="In the photo">
            <CardPicker settings={settings} setSettings={setSettings} />
          </Panel>

          <Panel title="How it's taken">
            <Field label="Sleeve">
              <Segmented label="Sleeve" value={settings.sleeve} onChange={(v) => setSettings({ sleeve: v })} options={SLEEVES} />
            </Field>
            <Field label="Light">
              <Segmented label="Light" value={settings.lighting} onChange={(v) => setSettings({ lighting: v })} options={LIGHTING} />
            </Field>
            <Field label="Notes" as="label" hint="Anything else worth knowing later: glare, angle, background…">
              <input value={settings.notes} onChange={(e) => setSettings({ notes: e.target.value })} placeholder="Optional" />
            </Field>
          </Panel>

          <div className="scan-shoot">
            <Button variant="primary" size="lg" onClick={() => camera.current?.click()}>
              <CameraIcon /> Take photo
            </Button>
            <Button onClick={() => gallery.current?.click()}>Choose photos</Button>
            <input ref={camera} type="file" accept="image/*" capture="environment" hidden
                   onChange={(e) => { void upload(e.target.files); e.target.value = '' }} />
            <input ref={gallery} type="file" accept="image/*" multiple hidden
                   onChange={(e) => { void upload(e.target.files); e.target.value = '' }} />
          </div>
          {(queue > 0 || last) && (
            <p className="scan-status" aria-live="polite">
              {queue > 0 ? <><span className="spinner" /> Uploading {queue}…</> : last && <Badge tone={last.tone}>{last.text}</Badge>}
            </p>
          )}
        </div>

        <Panel title="Recent photos" count={data?.total}>
          {overview.isLoading && <Loading />}
          {overview.error && <ErrorBox error={overview.error} />}
          {data && data.recent.length === 0 && <p className="muted">No photos yet. Pick a card (or don't) and take one.</p>}
          {data && data.recent.length > 0 && (
            <ul className="scan-list">
              {data.recent.map((p) => <PhotoRow key={p.id} photo={p} settings={settings} onChange={refresh} />)}
            </ul>
          )}
          {data && <p className="muted small">Stored on the PC in <code>{data.folder}</code>, with every label in <code>labels.jsonl</code>.</p>}
        </Panel>
      </div>
    </div>
  )
}

function CardPicker({ settings, setSettings }: { settings: ScanSettings; setSettings: (p: Partial<ScanSettings>) => void }) {
  const [q, setQ] = useState('')
  const typed = useDebounced(q.trim())
  const results = useQuery({
    queryKey: ['scan-search', typed],
    // Listings that only borrow another printing's art can't label a photo
    queryFn: async () => (await api.search({ q: typed, unique: false, limit: 16 })).filter((c) => c.printingId),
    enabled: typed.length >= 2,
  })

  function pick(c: CardSummary) {
    setSettings({
      card: { idProduct: c.idProduct, printingId: c.printingId, name: c.name, setCode: c.setCode, setName: c.setName,
        collectorNumber: c.collectorNumber, imageNormal: c.imageNormal, imageArtCrop: c.imageArtCrop },
      // A listing that sells one finish only says which; otherwise keep the last choice
      finish: c.finish === 'nonfoil' || c.finish === 'foil' || c.finish === 'etched' ? c.finish : settings.finish,
    })
    setQ('')
  }

  const card = settings.card
  return (
    <>
      {card ? (
        <div className="scan-card">
          <CardImage card={{ name: card.name, imageNormal: card.imageNormal, setName: card.setName }} src={card.imageArtCrop ?? card.imageNormal} className="thumb" />
          <div className="grow">
            <div>{card.name}</div>
            <div className="muted small">{card.setName} · {card.setCode?.toUpperCase()} #{card.collectorNumber}</div>
          </div>
          <Button variant="ghost" size="sm" onClick={() => setSettings({ card: null })}>Clear</Button>
        </div>
      ) : (
        <p className="muted small">No card picked: photos are saved unlabelled, and you can label them below later.</p>
      )}
      <input type="search" value={q} onChange={(e) => setQ(e.target.value)} enterKeyHint="search"
             placeholder={card ? 'Next card…' : 'Find the card in the photo…'} aria-label="Find the card in the photo" />
      {results.isFetching && <div className="searching" />}
      {typed.length >= 2 && results.data && (
        results.data.length === 0 ? <p className="muted small">No card matches “{typed}”.</p> : (
          <ul className="scan-results">
            {results.data.slice(0, 12).map((c) => (
              <li key={c.idProduct}>
                <button type="button" onClick={() => pick(c)}>
                  <CardImage card={c} src={c.imageArtCrop ?? c.imageNormal} className="thumb" />
                  <span className="grow">
                    <span>{c.name}</span>
                    <span className="muted small"> {c.setCode?.toUpperCase()} #{c.collectorNumber}</span>
                    <span className="muted small block">{c.setName}{c.finish ? ` · ${c.finish}` : ''}</span>
                  </span>
                </button>
              </li>
            ))}
          </ul>
        )
      )}
      {card && (
        <Field label="Finish">
          <Segmented label="Finish" value={settings.finish} onChange={(v) => setSettings({ finish: v })} options={FINISHES} />
        </Field>
      )}
    </>
  )
}

function PhotoRow({ photo, settings, onChange }: { photo: ScanPhoto; settings: ScanSettings; onChange: () => void }) {
  const [confirm, setConfirm] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  useEffect(() => { if (!confirm) return; const t = setTimeout(() => setConfirm(false), 4000); return () => clearTimeout(t) }, [confirm])

  async function run(action: () => Promise<unknown>) {
    setBusy(true)
    setError(null)
    try { await action(); onChange() } catch (e) { setError(e instanceof Error ? e.message : String(e)) } finally { setBusy(false) }
  }

  const card = settings.card
  const canLabel = card && (card.printingId !== photo.printingId || (settings.finish || null) !== photo.finish)
  return (
    <li className="scan-row">
      <a href={api.scanImageUrl(photo)} target="_blank" rel="noreferrer" className="scan-thumb">
        <img src={api.scanImageUrl(photo)} alt={`Photo ${photo.id}`} loading="lazy" />
      </a>
      <div className="grow">
        <div className={photo.printingId ? '' : 'muted'}>#{photo.id} · {cardLabel(photo)}</div>
        <div className="muted small">{conditionsLabel(photo) || 'No notes'}</div>
        {error && <div className="down small">{error}</div>}
        <div className="scan-row-actions">
          {canLabel && (
            <Button size="sm" disabled={busy} title={`Label as ${card.name}`}
                    onClick={() => run(() => api.updateScan(photo.id, {
                      ...tagsOf(photo), idProduct: card.idProduct, printingId: card.printingId, finish: settings.finish || null,
                    }))}>
              Label as {card.name}
            </Button>
          )}
          {confirm
            ? <Button size="sm" variant="ghost" disabled={busy} onClick={() => run(() => api.deleteScan(photo.id))}>Delete for good?</Button>
            : <Button size="sm" variant="ghost" disabled={busy} onClick={() => setConfirm(true)}>Delete</Button>}
        </div>
      </div>
    </li>
  )
}

function CameraIcon() {
  return (
    <svg viewBox="0 0 24 24" width="20" height="20" aria-hidden fill="none" stroke="currentColor" strokeWidth="1.8"
         strokeLinecap="round" strokeLinejoin="round">
      <path d="M4 8h3l2-3h6l2 3h3a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1z" />
      <circle cx="12" cy="13.5" r="3.5" />
    </svg>
  )
}
