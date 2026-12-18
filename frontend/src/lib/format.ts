const eur = new Intl.NumberFormat('da-DK', { style: 'currency', currency: 'EUR' })
const eurShort = new Intl.NumberFormat('da-DK', { style: 'currency', currency: 'EUR', maximumFractionDigits: 0 })

/** 1247 -> "12,47 €". Null -> "–". */
export function money(cents: number | null | undefined, opts: { short?: boolean } = {}): string {
  if (cents === null || cents === undefined) return '–'
  return (opts.short && Math.abs(cents) >= 10000 ? eurShort : eur).format(cents / 100)
}

/** Signed money, e.g. "+3,20 €" */
export function moneyDelta(cents: number | null | undefined): string {
  if (cents === null || cents === undefined) return '–'
  return (cents > 0 ? '+' : cents < 0 ? '−' : '') + money(Math.abs(cents))
}

/** Percentage change from a to b, or null when it can't be computed. */
export function pctChange(from: number | null | undefined, to: number | null | undefined): number | null {
  if (from === null || from === undefined || to === null || to === undefined || from === 0) return null
  return ((to - from) / from) * 100
}

export function pct(value: number | null | undefined, digits = 1): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return '–'
  const abs = Math.abs(value).toFixed(digits)
  // a change that rounds to zero gets no sign: "−0.0%" reads as a loss
  const sign = Number(abs) === 0 ? '' : value > 0 ? '+' : '−'
  return `${sign}${abs}%`
}

export function date(iso: string | null | undefined): string {
  if (!iso) return '–'
  return new Date(iso.length === 10 ? `${iso}T00:00:00` : iso).toLocaleDateString('da-DK', {
    year: 'numeric', month: 'short', day: 'numeric',
  })
}

export function shortDate(iso: string): string {
  return new Date(`${iso.slice(0, 10)}T00:00:00`).toLocaleDateString('da-DK', { month: 'short', day: 'numeric' })
}

export function bytes(n: number): string {
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
  return `${(n / 1024 / 1024).toFixed(1)} MB`
}

/** Direction class for coloring gains and losses. */
export function trendClass(value: number | null | undefined): 'up' | 'down' | 'flat' {
  if (value === null || value === undefined || Math.abs(value) < 0.05) return 'flat'
  return value > 0 ? 'up' : 'down'
}
