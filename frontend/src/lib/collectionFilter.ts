import type { CollectionEntry } from '../api/types'

/**
 * The collection filter, modelled on the old command-line tool (name, set, rarity, purchase date range, totals)
 * plus value and gain filters. Pure functions, so the page stays simple and this is easy to test.
 */
export interface CollectionFilter {
  text: string
  set: string
  rarities: string[]
  finish: 'all' | 'foil' | 'nonfoil'
  /** yyyy-MM-dd, inclusive. Copies without a purchase date are left out while a date is set. */
  boughtFrom: string
  boughtTo: string
  /** Today's value of one copy, in cents. */
  minEach: number | null
  maxEach: number | null
  gain: 'all' | 'up' | 'down'
}

export const emptyFilter: CollectionFilter = {
  text: '', set: '', rarities: [], finish: 'all', boughtFrom: '', boughtTo: '', minEach: null, maxEach: null, gain: 'all',
}

/** How many filters (beyond the text box) are active, for the "Filters (3)" button. */
export function activeCount(f: CollectionFilter): number {
  return [f.set, f.rarities.length > 0, f.finish !== 'all', f.boughtFrom || f.boughtTo,
    f.minEach !== null || f.maxEach !== null, f.gain !== 'all'].filter(Boolean).length
}

/** Gain on the copies whose purchase price we know. */
export function gain(e: CollectionEntry): number {
  if (e.unitValueCents === null || e.pricedQuantity === 0) return 0
  return e.unitValueCents * e.pricedQuantity - e.paidCents
}

/**
 * Narrows a row to the copies bought within the date range and recomputes its quantity, value and paid.
 * Returns null when no copies are left.
 */
export function withinDates(e: CollectionEntry, from: string, to: string): CollectionEntry | null {
  if (!from && !to) return e
  const copies = e.copies.filter((c) => c.acquiredOn && (!from || c.acquiredOn >= from) && (!to || c.acquiredOn <= to))
  if (copies.length === 0) return null
  if (copies.length === e.copies.length) return e
  const quantity = copies.reduce((n, c) => n + c.quantity, 0)
  const priced = copies.filter((c) => c.unitPriceCents !== null)
  return {
    ...e,
    copies,
    quantity,
    itemIds: copies.map((c) => c.id),
    valueCents: e.unitValueCents === null ? null : e.unitValueCents * quantity,
    paidCents: priced.reduce((n, c) => n + c.unitPriceCents! * c.quantity, 0),
    pricedQuantity: priced.reduce((n, c) => n + c.quantity, 0),
  }
}

export function applyFilter(entries: CollectionEntry[], f: CollectionFilter): CollectionEntry[] {
  const text = f.text.trim().toLowerCase()
  const set = f.set.trim().toLowerCase()
  const out: CollectionEntry[] = []
  for (const original of entries) {
    const e = withinDates(original, f.boughtFrom, f.boughtTo)
    if (!e) continue
    const c = e.card
    if (text && !c.name.toLowerCase().includes(text) && !(c.setName ?? '').toLowerCase().includes(text)) continue
    if (set && (c.setName ?? '').toLowerCase() !== set) continue
    if (f.rarities.length && !f.rarities.includes(c.rarity ?? '')) continue
    if (f.finish === 'foil' && !e.foil) continue
    if (f.finish === 'nonfoil' && e.foil) continue
    if (f.minEach !== null && (e.unitValueCents === null || e.unitValueCents < f.minEach)) continue
    if (f.maxEach !== null && (e.unitValueCents === null || e.unitValueCents > f.maxEach)) continue
    if (f.gain !== 'all') {
      if (e.pricedQuantity === 0 || e.unitValueCents === null) continue
      const g = gain(e)
      if (f.gain === 'up' ? g <= 0 : g >= 0) continue
    }
    out.push(e)
  }
  return out
}

/**
 * Totals for what's shown, like the old tool's -a: cards, value, paid and the gain. Paid and gain only count copies
 * with both a purchase price and a value today, so opened or traded cards don't skew the gain.
 */
export function totals(entries: CollectionEntry[]) {
  let cards = 0, value = 0, paid = 0, pricedValue = 0
  for (const e of entries) {
    cards += e.quantity
    value += e.valueCents ?? 0
    if (e.unitValueCents !== null) {
      paid += e.paidCents
      pricedValue += e.unitValueCents * e.pricedQuantity
    }
  }
  return { cards, printings: entries.length, valueCents: value, paidCents: paid, gainCents: pricedValue - paid }
}

/** Filter <-> URL search params, so a filtered view survives reloads and can be bookmarked. */
export function filterFromParams(p: URLSearchParams): CollectionFilter {
  const cents = (k: string) => {
    const v = p.get(k)
    return v === null || v === '' || isNaN(Number(v)) ? null : Math.round(Number(v) * 100)
  }
  return {
    text: p.get('q') ?? '',
    set: p.get('set') ?? '',
    rarities: (p.get('rarity') ?? '').split(',').filter(Boolean),
    finish: (p.get('finish') as CollectionFilter['finish']) ?? 'all',
    boughtFrom: p.get('from') ?? '',
    boughtTo: p.get('to') ?? '',
    minEach: cents('min'),
    maxEach: cents('max'),
    gain: (p.get('gain') as CollectionFilter['gain']) ?? 'all',
  }
}

export function filterToParams(f: CollectionFilter, base: URLSearchParams): URLSearchParams {
  const p = new URLSearchParams(base)
  const put = (k: string, v: string | null) => (v ? p.set(k, v) : p.delete(k))
  put('q', f.text)
  put('set', f.set)
  put('rarity', f.rarities.join(','))
  put('finish', f.finish === 'all' ? null : f.finish)
  put('from', f.boughtFrom)
  put('to', f.boughtTo)
  put('min', f.minEach === null ? null : String(f.minEach / 100))
  put('max', f.maxEach === null ? null : String(f.maxEach / 100))
  put('gain', f.gain === 'all' ? null : f.gain)
  return p
}
