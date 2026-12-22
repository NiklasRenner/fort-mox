import { useCallback, useEffect, useRef, useState } from 'react'

/** Mouse drag state: where it started, and the latest speed (px per ms) for the fling on release. */
interface Drag { pointer: number; startX: number; startLeft: number; moved: boolean; lastX: number; lastT: number; speed: number }

/** px the mouse must move before a press counts as a drag rather than a click */
const DRAG_THRESHOLD = 5
/** fastest fling, px per ms (a fast real flick is about 2-3) */
const MAX_FLING = 4

/**
 * A row of items (card minis) that scrolls sideways with arrow buttons instead of a scrollbar. It never makes its parent
 * wider, also inside a table cell. With a mouse you can also drag it (and fling it on release); a drag never opens the
 * item it started on. Touch swipe, trackpad and Tab scroll it natively. On first show it brings the item marked
 * `.current` into view.
 */
export function Carousel({ label, children }: { label: string; children: React.ReactNode }) {
  const track = useRef<HTMLDivElement>(null)
  const drag = useRef<Drag | null>(null)
  const fling = useRef(0)
  const swallowClick = useRef(false)
  const [edges, setEdges] = useState({ start: true, end: true })

  const update = useCallback(() => {
    const el = track.current
    if (!el) return
    const start = el.scrollLeft <= 1
    const end = el.scrollLeft + el.clientWidth >= el.scrollWidth - 1
    setEdges((prev) => (prev.start === start && prev.end === end ? prev : { start, end }))
  }, [])

  useEffect(() => {
    const el = track.current
    if (!el) return
    const current = el.querySelector<HTMLElement>('.current')
    if (current) el.scrollLeft = current.offsetLeft - (el.clientWidth - current.offsetWidth) / 2
    update()
    if (typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(update)
    observer.observe(el)
    return () => { observer.disconnect(); cancelAnimationFrame(fling.current) }
  }, [update])

  // items can arrive or change after the first render
  useEffect(update, [children, update])

  const page = (dir: 1 | -1) => {
    const el = track.current
    if (el) el.scrollBy({ left: dir * Math.max(el.clientWidth * 0.8, 120), behavior: 'smooth' })
  }

  const onPointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    swallowClick.current = false
    if (e.pointerType !== 'mouse' || e.button !== 0) return
    cancelAnimationFrame(fling.current)
    e.currentTarget.classList.remove('dragging')
    const now = performance.now()
    drag.current = { pointer: e.pointerId, startX: e.clientX, startLeft: e.currentTarget.scrollLeft, moved: false, lastX: e.clientX, lastT: now, speed: 0 }
  }

  const onPointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    const d = drag.current
    const el = e.currentTarget
    if (!d || d.pointer !== e.pointerId) return
    if (!d.moved) {
      if (Math.abs(e.clientX - d.startX) < DRAG_THRESHOLD) return
      d.moved = true
      el.setPointerCapture(e.pointerId)
      el.classList.add('dragging')
    }
    el.scrollLeft = d.startLeft - (e.clientX - d.startX)
    const now = performance.now()
    const dt = Math.max(now - d.lastT, 1)
    d.speed = 0.8 * ((e.clientX - d.lastX) / dt) + 0.2 * d.speed
    d.lastX = e.clientX
    d.lastT = now
  }

  const onPointerUp = (e: React.PointerEvent<HTMLDivElement>) => {
    const d = drag.current
    const el = e.currentTarget
    if (!d || d.pointer !== e.pointerId) return
    drag.current = null
    if (!d.moved) return
    swallowClick.current = true
    // a pause before letting go means no fling
    let speed = performance.now() - d.lastT > 80 ? 0 : Math.max(-MAX_FLING, Math.min(MAX_FLING, d.speed))
    let last = performance.now()
    const step = (now: number) => {
      const dt = now - last
      last = now
      const before = el.scrollLeft
      el.scrollLeft -= speed * dt
      speed *= Math.pow(0.95, dt / 16)
      // stop at an end, or once it has nearly come to rest
      if (Math.abs(speed) > 0.02 && (dt === 0 || el.scrollLeft !== before)) fling.current = requestAnimationFrame(step)
      else el.classList.remove('dragging')
    }
    fling.current = requestAnimationFrame(step)
  }

  return (
    <div className={`carousel ${edges.start ? '' : 'more-start'} ${edges.end ? '' : 'more-end'}`} role="group" aria-label={label}>
      <div className="carousel-track" ref={track} onScroll={update}
           onPointerDown={onPointerDown} onPointerMove={onPointerMove} onPointerUp={onPointerUp} onPointerCancel={onPointerUp}
           onClickCapture={(e) => { if (swallowClick.current) { e.preventDefault(); e.stopPropagation(); swallowClick.current = false } }}
           onDragStart={(e) => e.preventDefault()}>
        {children}
      </div>
      {!edges.start && <button type="button" className="carousel-arrow prev" aria-label="Scroll back" onClick={() => page(-1)}>‹</button>}
      {!edges.end && <button type="button" className="carousel-arrow next" aria-label="Scroll on" onClick={() => page(1)}>›</button>}
    </div>
  )
}
