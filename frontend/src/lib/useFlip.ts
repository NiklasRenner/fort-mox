import { useRef, useState } from 'react'

/**
 * Turning a card over by dragging sideways: it follows the pointer in 3D and settles on whichever face is closer
 * when let go. Vertical movement is left to the page (scrolling). `onTap` runs for a press without a drag.
 * `wasDragged()` tells a click handler that the press was a drag (to keep a tile link from opening).
 */
export function useFlip(onTap?: () => void) {
  const [angle, setAngle] = useState(0) // degrees; a multiple of 180 when at rest
  const [dragging, setDragging] = useState(false)
  const drag = useRef<{ x: number; y: number; angle: number; moved: boolean; width: number; id: number } | null>(null)
  const dragged = useRef(false)

  const snap = (a: number) => Math.round(a / 180) * 180
  const flip = () => setAngle((a) => snap(a) + 180)
  const showingBack = Math.abs(snap(angle) / 180) % 2 === 1

  const handlers = {
    onPointerDown: (e: React.PointerEvent<HTMLElement>) => {
      if (e.button !== 0) return
      dragged.current = false
      drag.current = { x: e.clientX, y: e.clientY, angle, moved: false, width: e.currentTarget.clientWidth || 300, id: e.pointerId }
    },
    onPointerMove: (e: React.PointerEvent<HTMLElement>) => {
      const d = drag.current
      if (!d) return
      const dx = e.clientX - d.x
      if (!d.moved) {
        if (Math.abs(e.clientY - d.y) > 8) { drag.current = null; return } // scrolling, not turning
        if (Math.abs(dx) < 8) return
        d.moved = true
        dragged.current = true
        e.currentTarget.setPointerCapture(d.id)
        setDragging(true)
      }
      // a full card width of drag turns it half way round, i.e. to the other face
      setAngle(d.angle + (dx / d.width) * 180)
    },
    onPointerUp: () => {
      const d = drag.current
      drag.current = null
      setDragging(false)
      if (!d) return
      if (d.moved) setAngle((a) => snap(a))
      else onTap?.()
    },
    onPointerCancel: () => {
      drag.current = null
      setDragging(false)
      setAngle((a) => snap(a))
    },
  }

  return { angle, dragging, showingBack, flip, handlers, wasDragged: () => dragged.current }
}
