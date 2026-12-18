/**
 * A small rounded label. Tones follow the colour rules: neutral for plain facts, accent (gold) for things that want
 * your attention, up/down (green/red) only for gains and losses or success and failure, foil (blue) only for foil.
 */
export type BadgeTone = 'neutral' | 'accent' | 'up' | 'down' | 'foil'

export function Badge({ tone = 'neutral', title, className = '', children }: {
  tone?: BadgeTone; title?: string; className?: string; children: React.ReactNode
}) {
  return <span className={`badge ${tone} ${className}`} title={title}>{children}</span>
}
