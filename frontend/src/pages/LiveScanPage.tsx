import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useCallback, useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { api } from '../api/client'
import type { ScanSleeve } from '../api/types'
import Camera, { type Beeper } from '../components/scan/Camera'
import type { ScanRow } from '../components/scan/ScanStrip'
import { errorText } from '../lib/errors'
import { plural } from '../lib/format'
import { SLEEVE_KEY } from '../lib/liveScan'
import { errorInfo, phoneLog } from '../lib/phoneLog'

/** cards shown in the viewfinder's strip */
const STRIP = 6

let rowKey = 0

/**
 * Live scanner, full screen (opened from Scan's session box): point the phone at a card inside the guide and hold
 * still; the frame is captured by itself (a tick: go on to the next card) and read on the PC in the background, so
 * you never wait for a card to be read. Results land in the strip at the bottom of the viewfinder, each with its own
 * sound; fixing them happens on Add scanned cards. Every frame with a card is saved as test data (data/scans). Needs
 * https on a phone (the dev server's :5174 address).
 */
export default function LiveScanPage() {
  const [rows, setRows] = useState<ScanRow[]>([])
  /** bumped when a session ends: the camera stops, so the next deck doesn't slip into it or a new one unnamed */
  const [stopped, setStopped] = useState(0)
  const [sleeve] = useState<ScanSleeve>(() => (localStorage.getItem(SLEEVE_KEY) as ScanSleeve) || 'none')
  const navigate = useNavigate()
  const session = useQuery({ queryKey: ['scan-session'], queryFn: api.currentScanSession }).data ?? null
  const queryClient = useQueryClient()
  useFitScreen()

  const update = useCallback((key: number, patch: Partial<ScanRow>) =>
    setRows((rs) => rs.map((r) => (r.key === key ? { ...r, ...patch } : r))), [])

  const rowsRef = useRef(rows)
  useEffect(() => { rowsRef.current = rows }, [rows])

  // The card is listed at once as "reading", in the order taken, and filled in when the PC answers.
  const onFrame = useCallback(async (frame: Blob, guide: string, fresh: boolean, beep: Beeper): Promise<void> => {
    const key = ++rowKey
    const thumb = URL.createObjectURL(frame)
    setRows((rs) => [{ key, thumb, state: 'reading' }, ...rs])
    try {
      // A lost request is sent once more, the same picture: if the first did reach the PC, it knows the picture
      // and doesn't list it twice.
      let r
      const t = performance.now()
      try {
        r = await api.liveScan(frame, guide, sleeve, true)
      } catch (e) {
        phoneLog('read failed', { row: key, ms: performance.now() - t, kb: frame.size / 1024, ...errorInfo(e) })
        update(key, { retrying: true })
        r = await api.liveScan(frame, guide, sleeve, true)
      }
      const v = r.result.verdict
      phoneLog('read', { row: key, ms: performance.now() - t, kb: frame.size / 1024, verdict: v, photo: r.photo?.id,
        serverMs: r.result.millis })
      const card = r.result.best?.card ?? null
      // Same printing as the shot before, and the card never clearly left the frame: maybe a second copy (basic
      // lands), maybe the same card nudged. Kept, but marked so a double is easy to spot and remove.
      const before = rowsRef.current.find((x) => x.key < key)
      const again = !fresh && !!card && before?.card?.id === card.id
      if (v !== 'NO_CARD') {
        void queryClient.invalidateQueries({ queryKey: ['scans'] })
        void queryClient.invalidateQueries({ queryKey: ['scans-to-add'] })
        void queryClient.invalidateQueries({ queryKey: ['scan-session'] })
      }
      beep(v === 'SURE' ? 'good' : v === 'MAYBE' ? 'check' : 'bad')
      update(key, { state: 'done', live: r, photo: r.photo ?? undefined, card, again })
      // the card's own picture is shown from now on: let the phone drop the photo (~0.5 MB each, a deck is 100)
      if (card) URL.revokeObjectURL(thumb)
    } catch (e) {
      phoneLog('read gave up', { row: key, ...errorInfo(e) })
      beep('bad')
      update(key, { state: 'error', error: errorText(e) })
    }
  }, [sleeve, queryClient, update])
  const reading = rows.filter((r) => r.state === 'reading').length

  // everything scanned (this session or before) waits on Add scanned cards until it's added or removed there
  const waiting = useQuery({ queryKey: ['scans-to-add'], queryFn: api.scansToAdd }).data?.length ?? 0
  const endSession = async () => {
    setStopped((n) => n + 1)
    const ended = session ? await api.updateScanSession(session.id, { ended: true }).catch(() => null) : null
    void queryClient.invalidateQueries({ queryKey: ['scan-session'] })
    void queryClient.invalidateQueries({ queryKey: ['scan-sessions'] })
    // the Scan page says it ended, with a link to add its cards
    void navigate('/scan', { state: { ended } })
  }
  return (
    <div className="live-full">
      <Camera stopSignal={stopped} onFrame={onFrame} recent={rows.slice(0, STRIP)} reading={reading}
              title={session ? `${session.name} · ${plural(session.scanned, 'card')}` : plural(rows.length, 'card')}
              waiting={waiting}
              onDone={() => void navigate('/scan')} onEndSession={() => void endSession()} />
    </div>
  )
}

/**
 * The scanner fills the screen exactly. iOS zooms in when an input with text under 16 px gets focus (the session name
 * on the Scan page) and keeps that zoom on the next page, so the scanner's buttons ended up off screen: pinning the
 * viewport's scale to 1 while the scanner is open undoes that zoom. The page behind can't scroll meanwhile.
 */
function useFitScreen() {
  useEffect(() => {
    const meta = document.querySelector<HTMLMetaElement>('meta[name=viewport]')
    const before = meta?.content
    if (meta) meta.content = 'width=device-width, initial-scale=1, maximum-scale=1, viewport-fit=cover'
    const html = document.documentElement
    const overflow = html.style.overflow
    html.style.overflow = 'hidden'
    const vv = window.visualViewport
    phoneLog('viewport', { w: window.innerWidth, h: window.innerHeight, scale: vv?.scale, vw: vv?.width, vh: vv?.height })
    return () => {
      if (meta && before != null) meta.content = before
      html.style.overflow = overflow
    }
  }, [])
}
