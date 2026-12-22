import { useEffect, useRef, useState } from 'react'

/**
 * A small mark whose words show in a bubble on hover, keyboard focus, or a tap (which doesn't open a link the mark
 * sits in). `className` places it; styles.css ".tip-mark" does the rest.
 */
export default function TipMark({ tip, className, children }: { tip: string; className: string; children: React.ReactNode }) {
  const [open, setOpen] = useState(false)
  const ref = useRef<HTMLSpanElement>(null)

  // a tap anywhere else, or scrolling on, puts it away
  useEffect(() => {
    if (!open) return
    const outside = (e: Event) => { if (!ref.current?.contains(e.target as Node)) setOpen(false) }
    document.addEventListener('pointerdown', outside)
    window.addEventListener('scroll', outside, { passive: true })
    return () => {
      document.removeEventListener('pointerdown', outside)
      window.removeEventListener('scroll', outside)
    }
  }, [open])

  const toggle = (e: React.SyntheticEvent) => { e.preventDefault(); e.stopPropagation(); setOpen(!open) }
  return (
    <span ref={ref} className={`tip-mark ${className} ${open ? 'open' : ''}`} role="button" tabIndex={0} aria-label={tip}
          onClick={toggle} onPointerLeave={(e) => { if (e.pointerType === 'mouse') setOpen(false) }} onBlur={() => setOpen(false)}
          onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') toggle(e); if (e.key === 'Escape') setOpen(false) }}>
      {children}
      <span className="tip-bubble" aria-hidden>{tip}</span>
    </span>
  )
}
