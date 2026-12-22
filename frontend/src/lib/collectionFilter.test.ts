import { describe, expect, it } from 'vitest'
import type { CardSummary, CollectionEntry } from '../api/types'
import { activeCount, applyFilter, emptyFilter, filterFromParams, filterToParams, totals } from './collectionFilter'

function entry(name: string, opts: Partial<CollectionEntry> & { rarity?: string; setName?: string } = {}): CollectionEntry {
  const card = { idProduct: name.length, name, setName: opts.setName ?? 'Alpha', rarity: opts.rarity ?? 'rare' } as CardSummary
  const copies = opts.copies ?? [{ id: 1, quantity: 1, unitPriceCents: 100, acquiredOn: '2024-03-01', addedAt: '2026-12-01T10:00:00Z' }]
  const quantity = copies.reduce((n, c) => n + c.quantity, 0)
  const unit = opts.unitValueCents === undefined ? 200 : opts.unitValueCents
  return {
    card, foil: opts.foil ?? false, quantity, unitValueCents: unit, valueCents: unit === null ? null : unit * quantity,
    paidCents: copies.reduce((n, c) => n + (c.unitPriceCents ?? 0) * c.quantity, 0),
    pricedQuantity: copies.filter((c) => c.unitPriceCents !== null).reduce((n, c) => n + c.quantity, 0),
    unitValuePrevCents: null, itemIds: copies.map((c) => c.id), copies,
  }
}

describe('collection filter', () => {
  const bolt = entry('Lightning Bolt', {
    rarity: 'common',
    copies: [
      { id: 1, quantity: 2, unitPriceCents: 50, acquiredOn: '2023-01-10', addedAt: '2026-12-01T10:00:00Z' },
      { id: 2, quantity: 1, unitPriceCents: 300, acquiredOn: '2025-06-01', addedAt: '2026-12-01T10:00:00Z' },
    ],
  })
  const doom = entry('Doctor Doom', { setName: 'Marvel Super Heroes', foil: true, unitValueCents: 50 })
  const manual = entry('Narwhal', { copies: [{ id: 3, quantity: 1, unitPriceCents: null, acquiredOn: '2026-12-01', addedAt: '2026-12-01T10:00:00Z' }] })
  const all = [bolt, doom, manual]

  it('keeps everything with no filter', () => {
    expect(applyFilter(all, emptyFilter)).toHaveLength(3)
    expect(activeCount(emptyFilter)).toBe(0)
  })

  it('narrows rows to copies bought in the date range and recomputes totals', () => {
    const r = applyFilter(all, { ...emptyFilter, boughtFrom: '2023-01-01', boughtTo: '2023-12-31' })
    expect(r.map((e) => e.card.name)).toEqual(['Lightning Bolt'])
    expect(r[0].quantity).toBe(2)
    expect(r[0].paidCents).toBe(100)
    expect(r[0].valueCents).toBe(400)
  })

  it('keeps only the products the search query matched', () => {
    expect(applyFilter(all, emptyFilter, new Set([doom.card.idProduct]))).toEqual([doom])
    expect(applyFilter(all, emptyFilter, new Set())).toEqual([])
  })

  it('filters by finish and gain', () => {
    expect(applyFilter(all, { ...emptyFilter, finish: 'foil' })).toEqual([doom])
    expect(applyFilter(all, { ...emptyFilter, gain: 'down' })).toEqual([doom, ])
    expect(applyFilter(all, { ...emptyFilter, gain: 'up' })).toEqual([bolt])
  })

  it('sums what is shown', () => {
    expect(totals([bolt, doom])).toEqual({ cards: 4, printings: 2, valueCents: 650, paidCents: 500, gainCents: 150 })
  })

  it('leaves copies without a purchase price or a value out of paid and gain, but not out of value', () => {
    const noValue = entry('Unpriced Promo', { unitValueCents: null })
    // manual (Narwhal) has no purchase price: its 2.00 counts in value only
    expect(totals([bolt, manual, noValue])).toEqual({ cards: 5, printings: 3, valueCents: 800, paidCents: 400, gainCents: 200 })
  })

  it('round-trips through the URL', () => {
    const f = { ...emptyFilter, finish: 'foil' as const, boughtFrom: '2024-01-01', gain: 'up' as const }
    expect(filterFromParams(filterToParams(f, new URLSearchParams()))).toEqual(f)
    expect(activeCount(f)).toBe(3)
  })
})
