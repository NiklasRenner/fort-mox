import { useCallback, useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { api } from '../../api/client'
import ScanStrip, { type ScanRow } from './ScanStrip'
import { Button } from '../ui'
import {
  backLenses, cameraVideo, DarkWatch, describeTrack, hasTorch, savedLens, saveLens, setTorch, type Lens,
} from '../../lib/camera'
import { releaseCanvas, shrink, toJpeg } from '../../lib/canvas'
import { formatGuide, guideInFrame, SteadyDetector, toGray, type Phase } from '../../lib/liveScan'
import { errorInfo, phoneLog, startPhoneLog, stopPhoneLog } from '../../lib/phoneLog'
import { playSound, unlockScanAudio, type Sound } from '../../lib/scanAudio'

/** cards being read at once; past this the scanner waits a moment before taking the next */
const MAX_READING = 3
/** longer side of the small frame sent to ask "is there a card?" */
const PROBE_SIDE = 720
/** pause after a frame with no card before trying again */
const RETRY_MS = 700

const PHASE_TEXT: Record<Phase | 'off', string> = {
  off: '',
  empty: 'Hold a card in the frame',
  moving: 'Hold still…',
  steady: 'Hold still…',
  capture: 'Got it: next card',
  waiting: 'Got it: next card',
}

/** Plays a sound, with the flash or buzz that goes with it. */
export type Beeper = (kind: Sound) => void

/** shots taken since the page loaded (for the phone log) */
let shots = 0

/**
 * The viewfinder: shows the camera, takes a picture whenever a card is held still in the guide, and hands it to
 * onFrame, which reads it in the background.
 */
export default function Camera({ onFrame, recent, reading, stopSignal, title, waiting, onDone, onEndSession }: {
  stopSignal: number
  /** the session's name and card count */
  title: string
  /** cards waiting on Add scanned cards */
  waiting: number
  onDone: () => void
  onEndSession: () => void
  onFrame: (frame: Blob, guide: string, fresh: boolean, beep: Beeper) => Promise<void>
  recent: ScanRow[]
  reading: number
}) {
  const video = useRef<HTMLVideoElement>(null)
  const view = useRef<HTMLDivElement>(null)
  const guideEl = useRef<HTMLDivElement>(null)
  const [stream, setStream] = useState<MediaStream | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [phase, setPhase] = useState<Phase | 'off'>('off')
  const [flash, setFlash] = useState<Sound | null>(null)
  const [motion, setMotion] = useState(0)
  /** overrides the status while it says more than the phase: checking for a card, no card seen, catching up */
  const [note, setNote] = useState<string | null>(null)
  /** whether the last shot was taken (ticked): only then does the status say "next card" */
  const [taken, setTaken] = useState(false)
  const [torch, setTorchState] = useState<'none' | 'off' | 'on'>('none')
  const [dark, setDark] = useState(false)
  const darkWatch = useRef(new DarkWatch())
  const [lenses, setLenses] = useState<Lens[]>([])
  const [lens, setLens] = useState<string | null>(savedLens)
  // only the quick "is there a card?" question is waited for; reading the card goes on in the background
  const inFlight = useRef(false)
  const readingRef = useRef(reading)
  useEffect(() => { readingRef.current = reading }, [reading])
  const debug = typeof location !== 'undefined' && location.search.includes('debug')
  const detector = useRef(new SteadyDetector())
  const onFrameRef = useRef(onFrame)
  useEffect(() => { onFrameRef.current = onFrame }, [onFrame])

  const beep: Beeper = useCallback((kind) => {
    // The guide flashes only for the shot (your cue to move on); results show in the strip, so they never
    // get mixed up with the card you're holding now.
    if (kind === 'capture') {
      setFlash('capture')
      setTimeout(() => setFlash(null), 350)
      navigator.vibrate?.(30)
    } else if (kind === 'bad') {
      navigator.vibrate?.([30, 60, 30])
    }
    playSound(kind)
  }, [])

  async function start(lensId = lens) {
    setError(null)
    startPhoneLog()
    phoneLog('camera start', { ua: navigator.userAgent, screen: `${screen.width}x${screen.height}` })
    // Sound needs a tap first (iPhone): normally Start/Continue on the Scan page; else the Start camera button
    unlockScanAudio()
    if (!navigator.mediaDevices?.getUserMedia) {
      setError(window.isSecureContext
        ? 'This browser has no camera access.'
        : 'The camera needs https. On the phone, open the https://…:5174 address that npm run dev prints.')
      return
    }
    try {
      const s = await navigator.mediaDevices.getUserMedia({ audio: false, video: cameraVideo(lensId) }).catch((e: unknown) => {
        // the saved lens is gone (another phone, or the browser renamed it): back to the default one
        if (!lensId) throw e
        saveLens(null)
        setLens(null)
        return navigator.mediaDevices.getUserMedia({ audio: false, video: cameraVideo(null) })
      })
      setStream(s)
      const track = s.getVideoTracks()[0]
      setTorchState(hasTorch(track) ? 'off' : 'none')
      darkWatch.current = new DarkWatch()
      setDark(false)
      // lens names only show once the camera is allowed, so they are read now
      const found = backLenses(await navigator.mediaDevices.enumerateDevices().catch(() => []))
      setLenses(found)
      phoneLog('camera', { ...describeTrack(track), lenses: found.map((l) => l.label) })
    } catch (e) {
      setError(e instanceof Error ? `No camera: ${e.message}` : 'No camera')
    }
  }

  function stop() {
    phoneLog('camera stop')
    stopPhoneLog()
    stream?.getTracks().forEach((t) => t.stop())
    setStream(null)
    setPhase('off')
    setTorchState('none')
    setDark(false)
  }

  async function toggleTorch() {
    const track = stream?.getVideoTracks()[0]
    if (!track || torch === 'none') return
    const on = torch === 'off'
    // the light goes on over the card, so the picture changes: the detector waits for it to settle again
    if (await setTorch(track, on)) setTorchState(on ? 'on' : 'off')
    phoneLog('torch', { on, settings: track.getSettings?.() })
  }

  function chooseLens(id: string) {
    const next = id || null
    saveLens(next)
    setLens(next)
    stream?.getTracks().forEach((t) => t.stop())
    setStream(null)
    setTorchState('none')
    void start(next)
  }

  useEffect(() => {
    const v = video.current
    if (!v || !stream) return
    v.srcObject = stream
    void v.play().catch(() => {})
    return () => { v.srcObject = null }
  }, [stream])

  useEffect(() => () => stream?.getTracks().forEach((t) => t.stop()), [stream])

  const firstSignal = useRef(stopSignal)
  useEffect(() => {
    if (stopSignal === firstSignal.current) return
    firstSignal.current = stopSignal
    stream?.getTracks().forEach((t) => t.stop())
    // eslint-disable-next-line react-hooks/set-state-in-effect -- the camera is outside React; this follows it
    setStream(null)
    setPhase('off')
  }, [stopSignal, stream])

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

  // Automatic: a small copy of the frame goes first, to ask whether there's a card at all (~50 ms on the PC); only
  // then the tick, and the full frame goes to be read. force (the Capture now button) skips that question.
  // Whenever a steady card isn't shot (still checking the last one, or the PC is behind), the detector is told to
  // try again, so it never sits on "next card" for a card it didn't take.
  const capture = useCallback((force: boolean) => {
    const v = video.current, g = guide()
    const later = (text: string | null) => {
      if (text) phoneLog('retry', { why: text, reading: readingRef.current })
      setNote(text)
      setTimeout(() => { setNote(null); detector.current.retry() }, RETRY_MS)
    }
    if (!v || !g) return later(null)
    if (inFlight.current && !force) return later(null)
    if (!force && readingRef.current >= MAX_READING) return later('Catching up…') // hold this card a moment longer
    inFlight.current = true
    setTaken(false)
    const done = () => { inFlight.current = false }
    const shot = ++shots
    const c = document.createElement('canvas')
    c.width = v.videoWidth
    c.height = v.videoHeight
    const ctx = c.getContext('2d')
    if (!ctx) phoneLog('no canvas', { shot, w: c.width, h: c.height })
    ctx?.drawImage(v, 0, 0)
    void (async () => {
      try {
        // Both pictures are made at once and the canvases freed straight away: iPhone Safari has a fixed budget
        // for canvas memory (a few hundred MB) and frees a dropped canvas only late, so after ~30 cards there was
        // no room left and every picture failed.
        let small: Blob | null = null
        let frame: Blob
        try {
          if (!force) {
            const s = shrink(c, PROBE_SIDE)
            try { small = await toJpeg(s, 0.7) } finally { releaseCanvas(s) }
          }
          frame = await toJpeg(c, 0.85)
        } catch (e) {
          phoneLog('picture failed', { shot, w: c.width, h: c.height, ...errorInfo(e) })
          done()
          return later("Couldn't take the picture, trying again…")
        } finally {
          releaseCanvas(c)
        }
        if (small) {
          setNote('Checking…')
          const t = performance.now()
          const probe = await api.probeFrame(small).catch((e: unknown) => {
            phoneLog('check failed', { shot, ms: performance.now() - t, ...errorInfo(e) })
            throw e
          })
          phoneLog('check', { shot, ms: performance.now() - t, card: probe.card, score: probe.score })
          if (!probe.card) {
            // No card in that shot (or not yet in focus): look again at the next steady moment, after a short pause.
            done()
            return later('No card seen: hold it in the frame')
          }
        }
        setNote(null)
        setTaken(true)
        const fresh = detector.current.cardSeen() || force
        beep('capture')
        phoneLog('shot', { shot, force, kb: frame.size / 1024, reading: readingRef.current })
        done()
        void onFrameRef.current(frame, formatGuide(g), fresh, beep)
      } catch {
        // the PC didn't answer in time (or the phone lost the connection): try this card again
        done()
        later("Can't reach the PC, trying again…")
      } finally {
        done()
      }
    })()
  }, [guide, beep])

  // A few samples a second; capture when steady
  useEffect(() => {
    if (!stream) return
    detector.current.reset()
    const timer = setInterval(() => {
      if (document.hidden) return
      const s = sample()
      if (!s) return
      const now = performance.now()
      const isDark = darkWatch.current.push(s, now)
      setDark((d) => (d === isDark ? d : isDark))
      const p = detector.current.push(s, now)
      if (p === 'capture') capture(false)
      setPhase(p)
      if (debug) setMotion(detector.current.motion)
    }, 120)
    return () => clearInterval(timer)
  }, [stream, sample, capture, debug])

  // The scanner opens straight into the camera (the tap that opened it was on the Scan page). If the browser wants
  // a tap of its own, the Start camera button stays.
  const started = useRef(false)
  useEffect(() => {
    if (started.current) return
    started.current = true
    void start()
    // eslint-disable-next-line react-hooks/exhaustive-deps -- once, on opening
  }, [])

  const [more, setMore] = useState(false)
  const navigate = useNavigate()

  function captureNow() {
    const s = sample()
    if (s) detector.current.captured(s)
    capture(true)
  }

  return (
    <div className={`live-view ${flash ? `flash-${flash}` : ''} phase-${phase}`} ref={view}>
      <video ref={video} playsInline muted autoPlay />
      <div className="live-guide" ref={guideEl} />
      <div className="live-top">
        <button type="button" className="live-icon" aria-label="Done" title="Back to Scan (the session stays open)"
                onClick={() => { stop(); onDone() }}><Icon name="back" /></button>
        <span className="live-title">{title}</span>
      </div>
      {!stream ? (
        <div className="live-start">
          <Button variant="primary" size="lg" onClick={() => void start()}>Start camera</Button>
          {error && <p className="down small">{error}</p>}
        </div>
      ) : (
        <>
          <div className="live-status">{note ?? ((phase === 'capture' || phase === 'waiting') && !taken ? 'Checking…' : PHASE_TEXT[phase])}{debug && ` · ${motion.toFixed(2)}`}</div>
          {dark && torch !== 'on' && (
            <div className="live-hint">{torch === 'off' ? 'Too dark: tap the light' : 'Too dark: more light helps'}</div>
          )}
          {more && (
            <div className="live-more" role="menu">
              {lenses.length > 1 && (
                <label className="live-more-row">
                  <span>Lens</span>
                  <select value={lens ?? ''} onChange={(e) => chooseLens(e.target.value)}>
                    <option value="">Default</option>
                    {lenses.map((l) => <option key={l.id} value={l.id}>{l.label}</option>)}
                  </select>
                </label>
              )}
              <button type="button" className="live-more-row" onClick={() => { setMore(false); captureNow() }}>
                Take this picture now
              </button>
              <button type="button" className="live-more-row" onClick={() => { stop(); void navigate('/scan/add') }}>
                Add scanned cards{waiting ? ` (${waiting})` : ''}
              </button>
              <button type="button" className="live-more-row danger" onClick={() => { stop(); onEndSession() }}>End session</button>
            </div>
          )}
          <div className="live-bottom">
            <ScanStrip rows={recent} />
            <div className="live-controls">
              {torch !== 'none' && (
                <button type="button" className={`live-icon ${torch === 'on' ? 'on' : ''} ${dark && torch === 'off' ? 'live-nudge' : ''}`}
                        aria-label={torch === 'on' ? 'Light off' : 'Light on'} aria-pressed={torch === 'on'}
                        onClick={() => void toggleTorch()}><Icon name="light" /></button>
              )}
              <button type="button" className="live-icon" aria-label="Take this picture now" onClick={captureNow}><Icon name="shutter" /></button>
              <button type="button" className={`live-icon ${more ? 'on' : ''}`} aria-label="More" aria-expanded={more}
                      onClick={() => setMore((m) => !m)}><Icon name="more" /></button>
            </div>
          </div>
        </>
      )}
    </div>
  )
}

/** Small line icons for the viewfinder buttons. */
function Icon({ name }: { name: 'back' | 'light' | 'shutter' | 'more' }) {
  const paths = {
    back: <path d="M15 5l-7 7 7 7" />,
    light: <><path d="M9 3h6l-1 6h-4z" /><path d="M10 9l-1 11a1 1 0 0 0 1 1h4a1 1 0 0 0 1-1L14 9" /><path d="M12 13v3" /></>,
    shutter: <><circle cx="12" cy="12" r="8" /><circle cx="12" cy="12" r="4" /></>,
    more: <><circle cx="5" cy="12" r="1.3" /><circle cx="12" cy="12" r="1.3" /><circle cx="19" cy="12" r="1.3" /></>,
  }
  return (
    <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden fill="none" stroke="currentColor" strokeWidth="1.8"
         strokeLinecap="round" strokeLinejoin="round">{paths[name]}</svg>
  )
}
