import { useEffect, useRef, useState } from 'react'

/**
 * The deck list's foil star (✦, ✧ for etched) after the name on a card tile. Which foil it is ("Dragon scale foil")
 * shows in a small bubble on hover, keyboard focus, or a tap, which doesn't open the card the tile links to.
 */
export default function FoilMark({ name, etched }: { name: string; etched: boolean }) {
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
    <span ref={ref} className={`foil-mark ${open ? 'open' : ''}`} role="button" tabIndex={0} aria-label={name}
          onClick={toggle} onMouseLeave={() => setOpen(false)} onBlur={() => setOpen(false)}
          onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') toggle(e); if (e.key === 'Escape') setOpen(false) }}>
      <span className="mark foil" aria-hidden>{etched ? '✧' : '✦'}</span>
      <span className="foil-tip" aria-hidden>{name}</span>
    </span>
  )
}
