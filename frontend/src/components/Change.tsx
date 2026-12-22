import { pct, pctChange, trendClass } from '../lib/format'

/** A small "▲ +12.3%". */
export default function Change({ from, to, value, digits }: { from?: number | null; to?: number | null; value?: number | null; digits?: number }) {
  const v = value ?? pctChange(from, to)
  if (v === null || v === undefined) return null
  return <span className={`change ${trendClass(v)}`}>{pct(v, digits)}</span>
}
