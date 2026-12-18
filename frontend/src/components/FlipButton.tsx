/**
 * The round "turn over" control laid on a card's right edge, at the height of the art, so it never hides the name,
 * mana cost, type line, rules text or power/toughness. Used on grid tiles; the card page turns by click or drag.
 */
export default function FlipButton({ showingBack, label, onFlip, as = 'button' }: {
  showingBack: boolean
  /** what the control does, for screen readers and the tooltip */
  label: string
  onFlip: (e: React.SyntheticEvent) => void
  /** 'span' inside links (a real button can't sit inside an <a>) */
  as?: 'button' | 'span'
}) {
  const className = `flip-btn ${showingBack ? 'back' : ''}`
  const icon = (
    <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden fill="none" stroke="currentColor" strokeWidth="2"
         strokeLinecap="round" strokeLinejoin="round">
      <path d="M20 12a8 8 0 0 1-14.3 4.9" />
      <path d="M4 12a8 8 0 0 1 14.3-4.9" />
      <path d="M18.5 3v4.5H14" />
      <path d="M5.5 21v-4.5H10" />
    </svg>
  )
  if (as === 'span') {
    return (
      <span className={className} role="button" tabIndex={0} title={label} aria-label={label} onClick={onFlip}
            onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') onFlip(e) }}>{icon}</span>
    )
  }
  return <button type="button" className={className} title={label} aria-label={label} onClick={onFlip}>{icon}</button>
}
