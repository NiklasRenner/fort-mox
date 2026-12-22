import type { CollectionEntry } from '../api/types'
import { pctChange } from './format'

/**
 * The filters that only make sense for cards you own: finish of the copy, purchase date range and gain. Everything
 * else (name, set, rarity, price, colours, ...) is the search query, which the backend reads (catalog/CardQuery) for
 * both the owned view and the whole catalogue. Pure functions, so the Cards page stays simple and this is easy to test.
 */
export interface CollectionFilter {
  finish: 'all' | 'foil' | 'nonfoil'
  /** yyyy-MM-dd, inclusive. */
  boughtFrom: string
  boughtTo: string
  gain: 'all' | 'up' | 'down'
}

/**
 * A collection row; "one per card" rows also carry the printing + finish rows they add up (see cardsView.groupByCard),
 * and whether the printing they are shown by is the foil copy.
 */
export type OwnedRow = CollectionEntry & { parts?: CollectionEntry[]; cardFoil?: boolean }

export const emptyFilter: CollectionFilter = { finish: 'all', boughtFrom: '', boughtTo: '', gain: 'all' }

/** How many of these filters are active, for the "Filters (3)" button. */
export function activeCount(f: CollectionFilter): number {
  return [f.finish !== 'all', f.boughtFrom || f.boughtTo, f.gain !== 'all'].filter(Boolean).length
}

/** Gain on the copies whose purchase price we know. */
export function gain(e: OwnedRow): number {
  if (e.parts) return e.parts.reduce((n, p) => n + gain(p), 0)
  if (e.unitValueCents === null || e.pricedQuantity === 0) return 0
  return e.unitValueCents * e.pricedQuantity - e.paidCents
}

export function gainPct(e: OwnedRow): number | null {
  const parts = (e.parts ?? [e]).filter((p) => p.unitValueCents !== null && p.pricedQuantity > 0)
  const paid = parts.reduce((n, p) => n + p.paidCents, 0)
  if (paid === 0) return null
  return pctChange(paid, paid + gain(e))
}

/** Change of one copy's value since the comparison date (about a month back). */
export function monthPct(e: CollectionEntry): number | null {
  return pctChange(e.unitValuePrevCents, e.unitValueCents)
}

/**
 * When you got the row's newest copy, for "Recently added". Ties go to the copy added later (higher id).
 */
export function lastAdded(e: CollectionEntry): { day: string; id: number } {
  let best = { day: '', id: 0 }
  for (const c of e.copies) {
    const day = c.acquiredOn
    if (day > best.day || (day === best.day && c.id > best.id)) best = { day, id: c.id }
  }
  return best
}


/**
 * Narrows a row to the copies bought within the date range and recomputes its quantity, value and paid.
 * Returns null when no copies are left.
 */
export function withinDates(e: CollectionEntry, from: string, to: string): CollectionEntry | null {
  if (!from && !to) return e
  const copies = e.copies.filter((c) => (!from || c.acquiredOn >= from) && (!to || c.acquiredOn <= to))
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

/** {@code matches}: the product ids the search query matched, or null when there is no query (keep every row). */
export function applyFilter(entries: CollectionEntry[], f: CollectionFilter, matches: Set<number> | null = null): CollectionEntry[] {
  const out: CollectionEntry[] = []
  for (const original of entries) {
    if (matches && !matches.has(original.card.idProduct)) continue
    const e = withinDates(original, f.boughtFrom, f.boughtTo)
    if (!e) continue
    if (f.finish === 'foil' && !e.foil) continue
    if (f.finish === 'nonfoil' && e.foil) continue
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
export function totals(rows: OwnedRow[]) {
  let cards = 0, value = 0, paid = 0, pricedValue = 0
  for (const e of rows.flatMap((r) => r.parts ?? [r])) {
    cards += e.quantity
    value += e.valueCents ?? 0
    if (e.unitValueCents !== null) {
      paid += e.paidCents
      pricedValue += e.unitValueCents * e.pricedQuantity
    }
  }
  return { cards, printings: rows.length, valueCents: value, paidCents: paid, gainCents: pricedValue - paid }
}

/** Filter <-> URL search params, so a filtered view survives reloads and can be bookmarked. */
export function filterFromParams(p: URLSearchParams): CollectionFilter {
  const finish = p.get('finish')
  const g = p.get('gain')
  return {
    finish: finish === 'foil' || finish === 'nonfoil' ? finish : 'all',
    boughtFrom: p.get('from') ?? '',
    boughtTo: p.get('to') ?? '',
    gain: g === 'up' || g === 'down' ? g : 'all',
  }
}

export function filterToParams(f: CollectionFilter, base: URLSearchParams): URLSearchParams {
  const p = new URLSearchParams(base)
  const put = (k: string, v: string | null) => (v ? p.set(k, v) : p.delete(k))
  put('finish', f.finish === 'all' ? null : f.finish)
  put('from', f.boughtFrom)
  put('to', f.boughtTo)
  put('gain', f.gain === 'all' ? null : f.gain)
  return p
}
