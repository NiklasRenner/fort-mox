import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useCallback, useEffect, useRef, useState } from 'react'
import { api } from '../api/client'
import type { LiveScanResult, ScanCandidate, ScanCard, ScanFinish, ScanIndexStatus, ScanPhoto, ScanSleeve, ScanVerdict } from '../api/types'
import CardImage from '../components/CardImage'
import { Badge, Button, Field, PageHeader, Panel, Segmented } from '../components/ui'
import { FINISH_LABEL, SteadyDetector, finishesOf, formatGuide, guideInFrame, toGray, type Phase } from '../lib/liveScan'
import { SLEEVES, tagsOf } from '../lib/scanLabel'
import { useDebounced } from '../lib/useDebounced'

/**
 * Live scanner: point the phone at a card inside the guide and hold still; the frame is captured by itself, sent to
 * the PC, and the card shows up in the list below with a beep. Every frame with a card is saved as test data (data/scans) with
 * what the recogniser guessed and what you confirmed. The finish is always asked, not guessed, unless the printing
 * only comes in one. Needs https on a phone (the dev server's :5174 address).
 */
export default function LiveScanPage() {
  const [rows, setRows] = useState<Row[]>([])
  const [sleeve, setSleeve] = useState<ScanSleeve>(() => (localStorage.getItem(SLEEVE_KEY) as ScanSleeve) || 'none')
  const queryClient = useQueryClient()

  const update = useCallback((key: number, patch: Partial<Row>) =>
    setRows((rs) => rs.map((r) => (r.key === key ? { ...r, ...patch } : r))), [])

  const onFrame = useCallback(async (frame: Blob, guide: string, force: boolean, beep: Beeper): Promise<ScanVerdict | null> => {
    const thumb = URL.createObjectURL(frame)
    try {
      const r = await api.liveScan(frame, guide, sleeve, force)
      const v = r.result.verdict
      if (v === 'NO_CARD') {
        // Nothing card-shaped in the frame (the table between cards): not saved, not listed, no beep.
        URL.revokeObjectURL(thumb)
        return v
      }
      void queryClient.invalidateQueries({ queryKey: ['scans'] })
      beep(v === 'SURE' ? 'good' : v === 'MAYBE' ? 'check' : 'bad')
      setRows((rs) => [{ key: ++rowKey, thumb, state: 'done', live: r, photo: r.photo ?? undefined,
        card: r.result.best?.card ?? null }, ...rs])
      return v
    } catch (e) {
      beep('bad')
      setRows((rs) => [{ key: ++rowKey, thumb, state: 'error', error: e instanceof Error ? e.message : String(e) }, ...rs])
      return null
    }
  }, [sleeve, queryClient])

  const needYou = rows.filter((r) => r.state === 'done' && needsYou(r)).length
  return (
    <div className="stack live-scan">
      <PageHeader title="Live scanner" back={{ to: '/scan', label: 'Scan' }}
                  subtitle="Hold a card inside the frame and keep still. It's read by itself; then pick the finish." />
      <IndexStatus />
      <Camera onFrame={onFrame} />
      <Field label="Sleeve" hint="Only saved with the photos as test data (does sleeving hurt recognition?). It doesn't change the result.">
        <div className="live-settings">
          <Segmented label="Sleeve" value={sleeve} options={SLEEVES}
                     onChange={(v) => { setSleeve(v); localStorage.setItem(SLEEVE_KEY, v) }} />
        </div>
      </Field>
      <Panel title="This session" count={rows.length}
             actions={needYou > 0 ? <Badge tone="accent">{needYou} need you</Badge> : undefined}>
        {rows.length === 0 && <p className="muted">Scanned cards appear here, newest first.</p>}
        <ul className="live-list">
          {rows.map((r) => <ResultRow key={r.key} row={r} onChange={(p) => update(r.key, p)}
                                      onRemove={() => setRows((rs) => rs.filter((x) => x.key !== r.key))} />)}
        </ul>
        <p className="muted small">Every frame with a card is kept on the PC in data/scans with its label, as test data.</p>
      </Panel>
    </div>
  )
}

const SLEEVE_KEY = 'vault.scan.live.sleeve'
let rowKey = 0

interface Row {
  key: number
  thumb: string
  state: 'done' | 'error'
  error?: string
  live?: LiveScanResult
  photo?: ScanPhoto
  /** the card the row is labelled with now (the guess until changed) */
  card?: ScanCard | null
  picking?: boolean
}

function needsYou(r: Row) {
  return !r.photo?.confirmed || !r.photo?.finish
}

type Beeper = (kind: 'good' | 'check' | 'bad') => void

// ---------------------------------------------------------------- camera + auto capture

function Camera({ onFrame }: { onFrame: (frame: Blob, guide: string, force: boolean, beep: Beeper) => Promise<ScanVerdict | null> }) {
  const video = useRef<HTMLVideoElement>(null)
  const view = useRef<HTMLDivElement>(null)
  const guideEl = useRef<HTMLDivElement>(null)
  const audio = useRef<AudioContext | null>(null)
  const [stream, setStream] = useState<MediaStream | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [phase, setPhase] = useState<Phase | 'off'>('off')
  const [flash, setFlash] = useState<'good' | 'check' | 'bad' | null>(null)
  const [motion, setMotion] = useState(0)
  const [reading, setReading] = useState(false)
  const inFlight = useRef(false)
  const debug = typeof location !== 'undefined' && location.search.includes('debug')
  const detector = useRef(new SteadyDetector())
  const onFrameRef = useRef(onFrame)
  useEffect(() => { onFrameRef.current = onFrame }, [onFrame])

  const beep: Beeper = useCallback((kind) => {
    setFlash(kind)
    setTimeout(() => setFlash(null), 700)
    navigator.vibrate?.(kind === 'good' ? 40 : [30, 60, 30])
    const ctx = audio.current
    if (!ctx) return
    const tones = kind === 'good' ? [880] : kind === 'check' ? [660, 880] : [300, 220]
    tones.forEach((f, i) => {
      const osc = ctx.createOscillator()
      const gain = ctx.createGain()
      osc.frequency.value = f
      gain.gain.setValueAtTime(0.15, ctx.currentTime + i * 0.12)
      gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + i * 0.12 + 0.11)
      osc.connect(gain).connect(ctx.destination)
      osc.start(ctx.currentTime + i * 0.12)
      osc.stop(ctx.currentTime + i * 0.12 + 0.12)
    })
  }, [])

  async function start() {
    setError(null)
    // Sound has to be switched on by a tap (iPhone); this is that tap.
    try {
      audio.current ??= new AudioContext()
      await audio.current.resume()
    } catch { /* no sound then */ }
    if (!navigator.mediaDevices?.getUserMedia) {
      setError(window.isSecureContext
        ? 'This browser has no camera access.'
        : 'The camera needs https. On the phone, open the https://…:5174 address that npm run dev prints.')
      return
    }
    try {
      const s = await navigator.mediaDevices.getUserMedia({
        audio: false,
        video: { facingMode: { ideal: 'environment' }, width: { ideal: 1920 }, height: { ideal: 1080 } },
      })
      setStream(s)
      // on a phone: camera at the top of the screen, the newest result right under it
      const bar = document.querySelector('.topbar')?.getBoundingClientRect().height ?? 0
      const top = (view.current?.getBoundingClientRect().top ?? 0) + window.scrollY - bar - 8
      window.scrollTo({ top, behavior: 'smooth' })
    } catch (e) {
      setError(e instanceof Error ? `No camera: ${e.message}` : 'No camera')
    }
  }

  function stop() {
    stream?.getTracks().forEach((t) => t.stop())
    setStream(null)
    setPhase('off')
  }

  useEffect(() => {
    const v = video.current
    if (!v || !stream) return
    v.srcObject = stream
    void v.play().catch(() => {})
    return () => { v.srcObject = null }
  }, [stream])

  useEffect(() => () => stream?.getTracks().forEach((t) => t.stop()), [stream])

  // Where the guide is in the camera frame, as fractions
  const guide = useCallback(() => {
    const v = video.current, box = view.current?.getBoundingClientRect(), g = guideEl.current?.getBoundingClientRect()
    if (!v || !box || !g || !v.videoWidth) return null
    return guideInFrame({ x: g.left - box.left, y: g.top - box.top, w: g.width, h: g.height },
      box.width, box.height, v.videoWidth, v.videoHeight)
  }, [])

  const sampler = useRef<HTMLCanvasElement | null>(null)
  const sample = useCallback(() => {
    const v = video.current, g = guide()
    if (!v || !g) return null
    const c = sampler.current ??= Object.assign(document.createElement('canvas'), { width: 48, height: 66 })
    const ctx = c.getContext('2d', { willReadFrequently: true })
    if (!ctx) return null
    ctx.drawImage(v, g.x * v.videoWidth, g.y * v.videoHeight, g.w * v.videoWidth, g.h * v.videoHeight, 0, 0, 48, 66)
    return toGray(ctx.getImageData(0, 0, 48, 66).data)
  }, [guide])

  // force: the Capture now button. The PC then looks for the card even if it can't find a card outline.
  const capture = useCallback((force: boolean) => {
    const v = video.current, g = guide()
    if (!v || !g || (inFlight.current && !force)) return
    inFlight.current = true
    setReading(true)
    const done = () => { inFlight.current = false; setReading(false) }
    const c = document.createElement('canvas')
    c.width = v.videoWidth
    c.height = v.videoHeight
    c.getContext('2d')?.drawImage(v, 0, 0)
    c.toBlob((b) => {
      if (!b) { done(); return }
      void onFrameRef.current(b, formatGuide(g), force, beep).then((v) => {
        done()
        if (v === 'NO_CARD') {
          // No card in that shot (or not yet in focus): look again at the next steady moment, after a short pause.
          setTimeout(() => detector.current.retry(), RETRY_MS)
        }
      }, done)
    }, 'image/jpeg', 0.9)
  }, [guide, beep])

  // A few samples a second; capture when steady
  useEffect(() => {
    if (!stream) return
    detector.current.reset()
    const timer = setInterval(() => {
      if (document.hidden) return
      const s = sample()
      if (!s) return
      const p = detector.current.push(s, performance.now())
      if (p === 'capture') capture(false)
      setPhase(p)
      if (debug) setMotion(detector.current.motion)
    }, 120)
    return () => clearInterval(timer)
  }, [stream, sample, capture, debug])

  function captureNow() {
    const s = sample()
    if (s) detector.current.captured(s)
    capture(true)
  }

  return (
    <div className={`live-view ${flash ? `flash-${flash}` : ''} phase-${phase}`} ref={view}>
      <video ref={video} playsInline muted autoPlay />
      <div className="live-guide" ref={guideEl} />
      {!stream ? (
        <div className="live-start">
          <Button variant="primary" size="lg" onClick={() => void start()}>Start camera</Button>
          {error && <p className="down small">{error}</p>}
        </div>
      ) : (
        <>
          <div className="live-status">{reading ? 'Reading…' : PHASE_TEXT[phase]}{debug && ` · ${motion.toFixed(2)}`}</div>
          <div className="live-controls">
            <Button size="sm" onClick={captureNow}>Capture now</Button>
            <Button size="sm" variant="ghost" onClick={stop}>Stop</Button>
          </div>
        </>
      )}
    </div>
  )
}

/** pause after a frame with no card before trying again */
const RETRY_MS = 700

const PHASE_TEXT: Record<Phase | 'off', string> = {
  off: '',
  empty: 'Hold a card in the frame',
  moving: 'Hold still…',
  steady: 'Hold still…',
  capture: 'Got it',
  waiting: 'Next card',
}

// ---------------------------------------------------------------- index build status

function IndexStatus() {
  const q = useQuery({
    queryKey: ['scan-index'],
    queryFn: api.scanIndex,
    refetchInterval: (query) => (query.state.data?.running ? 5000 : 30000),
  })
  const [busy, setBusy] = useState(false)
  const queryClient = useQueryClient()
  const s = q.data
  if (!s) return null
  const complete = s.indexed >= s.total && s.total > 0
  if (complete && !s.error) return null
  async function act(f: () => Promise<ScanIndexStatus>) {
    setBusy(true)
    try { queryClient.setQueryData(['scan-index'], await f()) } finally { setBusy(false) }
  }
  const pct = s.total ? Math.floor((s.indexed / s.total) * 100) : 0
  return (
    <Panel title="Card index" tone={s.enabled ? undefined : 'attention'}
           actions={s.running
             ? <Button size="sm" variant="ghost" disabled={busy} onClick={() => void act(api.pauseScanIndex)}>Pause</Button>
             : <Button size="sm" variant={s.indexed === 0 ? 'primary' : 'secondary'} disabled={busy}
                       onClick={() => void act(api.startScanIndex)}>{s.indexed === 0 ? 'Build index' : 'Resume'}</Button>}>
      <p className="small">
        {s.indexed === 0 && !s.running
          ? <>The scanner recognises a card by comparing it with every printing's picture. That needs a one-off index of
            about {s.total.toLocaleString()} printings, built on the PC in the background: roughly an hour, cards you own first.
            You can keep using the app (and scan) meanwhile, and stop the backend any time: it carries on where it was.</>
          : <>{s.indexed.toLocaleString()} of {s.total.toLocaleString()} printings indexed ({pct}%). {s.running ? s.phase : 'Paused.'}
            {s.etaMinutes != null && s.running && <> About {s.etaMinutes < 90 ? `${s.etaMinutes} min` : `${Math.round(s.etaMinutes / 60)} h`} left.</>}
            {' '}Cards not indexed yet can't be recognised.</>}
      </p>
      {s.running && <div className="live-progress"><div style={{ width: `${pct}%` }} /></div>}
      {s.error && <p className="down small">{s.error}</p>}
    </Panel>
  )
}

// ---------------------------------------------------------------- one scanned card

function ResultRow({ row, onChange, onRemove }: { row: Row; onChange: (p: Partial<Row>) => void; onRemove: () => void }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const photo = row.photo
  const result = row.live?.result
  const card = row.card

  async function save(card: ScanCard | null, finish: ScanFinish | null, confirmed: boolean) {
    if (!photo) return
    setBusy(true)
    setError(null)
    try {
      const p = await api.updateScan(photo.id, { ...tagsOf(photo), printingId: card?.id ?? null, finish, confirmed })
      onChange({ photo: p, card, picking: false })
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
    }
  }

  function pick(c: ScanCard) {
    const fs = finishesOf(c)
    void save(c, fs.length === 1 ? fs[0] : null, true)
  }

  async function remove() {
    setBusy(true)
    try {
      if (photo) await api.deleteScan(photo.id)
      onRemove()
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
      setBusy(false)
    }
  }

  if (row.state === 'error') {
    return (
      <li className="live-row">
        <img className="live-photo" src={row.thumb} alt="" />
        <div className="grow"><div className="down small">{row.error}</div>
          <div className="scan-row-actions"><Button size="sm" variant="ghost" onClick={onRemove}>Dismiss</Button></div></div>
      </li>
    )
  }

  const verdict = result?.verdict
  const sameArt = result?.printings ?? []
  const changed = card && result?.best && card.id !== result.best.card.id
  // same-art reprints: settled by the collector number when it was readable, otherwise asked
  const printingOpen = sameArt.length > 0 && !result?.printingRead
  const unsure = !photo?.confirmed && (verdict === 'MAYBE' || printingOpen)
  return (
    <li className={`live-row ${needsYou(row) ? 'needs' : ''}`}>
      {card
        ? <CardImage card={{ name: card.name, imageNormal: card.imageNormal, setName: card.setName }} className="live-card" />
        : <img className="live-photo" src={row.thumb} alt="" />}
      <div className="grow">
        {card ? (
          <>
            <div>{card.name}</div>
            <div className="muted small">{card.setName} · {card.setCode.toUpperCase()} #{card.collectorNumber}</div>
          </>
        ) : (
          <div className="muted">{verdict === 'NO_INDEX' ? 'No card index yet: build it above.' : 'Not recognised'}</div>
        )}
        <div className="live-tags">
          {verdict === 'MAYBE' && !photo?.confirmed && <Badge tone="accent" title={`Score ${result?.best?.inliers}`}>Check this</Badge>}
          {printingOpen && !photo?.confirmed && <Badge tone="accent">Same art in {sameArt.length + 1} printings</Badge>}
          {photo?.confirmed && <Badge tone="up">{changed ? 'Corrected' : 'Confirmed'}</Badge>}
        </div>
        {card && (
          <div className="live-finish">
            {finishesOf(card).map((f) => (
              <Button key={f} size="sm" active={photo?.finish === f} disabled={busy}
                      onClick={() => void save(card, f, true)}>{FINISH_LABEL[f]}</Button>
            ))}
          </div>
        )}
        {error && <div className="down small">{error}</div>}
        <div className="scan-row-actions">
          <Button size="sm" variant={!card || unsure ? 'secondary' : 'ghost'} onClick={() => onChange({ picking: !row.picking })}>
            {card ? (unsure ? 'Which printing?' : 'Wrong card?') : 'Find card'}
          </Button>
          <Button size="sm" variant="ghost" disabled={busy} onClick={() => void remove()}>Remove</Button>
        </div>
        {row.picking && (
          <Picker suggestions={[...(result?.best ? [result.best] : []), ...sameArt, ...(result?.others ?? [])]}
                  current={card ?? null} onPick={pick} />
        )}
      </div>
    </li>
  )
}

/** The recogniser's other candidates, then a search over every printing. */
function Picker({ suggestions, current, onPick }: {
  suggestions: ScanCandidate[]; current: ScanCard | null; onPick: (c: ScanCard) => void
}) {
  const [q, setQ] = useState(current?.name ?? '')
  const typed = useDebounced(q.trim())
  const results = useQuery({
    queryKey: ['live-scan-search', typed],
    queryFn: async () => (await api.search({ q: typed, unique: false, limit: 24 })).filter((c) => c.printingId),
    enabled: typed.length >= 2,
  })
  const seen = new Set<string>()
  const options: ScanCard[] = []
  for (const s of suggestions) if (!seen.has(s.card.id)) { seen.add(s.card.id); options.push(s.card) }
  for (const c of results.data ?? []) {
    if (!c.printingId || seen.has(c.printingId)) continue
    seen.add(c.printingId)
    options.push({ id: c.printingId, oracleId: null, name: c.name, setCode: c.setCode ?? '', setName: c.setName ?? '',
      collectorNumber: c.collectorNumber ?? '', imageNormal: c.imageNormal, finishes: null })
  }
  return (
    <div className="live-picker">
      <input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Card name…" aria-label="Find the card" />
      <ul>
        {options.slice(0, 24).map((c) => (
          <li key={c.id}>
            <button type="button" className={c.id === current?.id ? 'on' : ''} onClick={() => onPick(c)}
                    title={`${c.name} · ${c.setName} #${c.collectorNumber}`}>
              <CardImage card={{ name: c.name, imageNormal: c.imageNormal, setName: c.setName }} />
              <span className="small">{c.setCode.toUpperCase()} #{c.collectorNumber}</span>
            </button>
          </li>
        ))}
      </ul>
      {results.isFetching && <div className="searching" />}
    </div>
  )
}

