import { pct, pctChange, trendClass } from '../lib/format'
import { Badge } from './ui'

/** A small colored "+12.3%" chip. */
export default function Change({ from, to, value }: { from?: number | null; to?: number | null; value?: number | null }) {
  const v = value ?? pctChange(from, to)
  if (v === null || v === undefined) return null
  const tone = trendClass(v)
  return <Badge tone={tone === 'flat' ? 'neutral' : tone}>{pct(v)}</Badge>
}
