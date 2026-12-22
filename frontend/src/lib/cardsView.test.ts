import { describe, expect, it } from 'vitest'
import type { CardSummary, CollectionEntry } from '../api/types'
import { gridSorters, groupByCard, ownedCounts, ownedSorters, searchToCards, serverSort, sortFor } from './cardsView'
import { gain, monthPct, totals } from './collectionFilter'

describe('cards view sorts', () => {
  it('keeps a sort the view has, else falls back to the view default', () => {
    expect(sortFor('gain', true, '')).toBe('gain')
    expect(sortFor('gain', false, 'bolt')).toBe('name')
    expect(sortFor('set', false, 'bolt')).toBe('set')
    expect(sortFor(null, false, '')).toBe('newest')
    expect(sortFor('junk', true, '')).toBe('value')
    expect(sortFor('valueAsc', false, 'x')).toBe('valueAsc')
    expect(serverSort('valueAsc')).toBe('PRICE_ASC')
  })

  it('turns an old search address into a Cards one', () => {
    expect(searchToCards(new URLSearchParams('q=bolt&sort=NEWEST')).toString()).toBe('q=bolt&sort=newest&scope=all')
  })
})

describe('owned counts', () => {
  const card = (idProduct: number, printingId: string, oracleId: string) => ({ idProduct, printingId, oracleId, name: 'x' }) as CardSummary
  const entry = (c: CardSummary, quantity: number) => ({ card: c, quantity }) as CollectionEntry

  it('counts every listing and finish of a printing, and every printing of a card', () => {
    const counts = ownedCounts([entry(card(1, 'a', 'bolt'), 2), entry(card(2, 'a', 'bolt'), 1), entry(card(3, 'b', 'bolt'), 4)])
    expect(counts.of(card(9, 'a', 'bolt'), false)).toBe(3)
    expect(counts.of(card(9, 'b', 'bolt'), true)).toBe(7)
    expect(counts.of(card(9, 'c', 'other'), true)).toBe(0)
  })
})

describe('one per card for owned rows', () => {
  const row = (idProduct: number, oracleId: string, quantity: number, unit: number | null, paidEach: number | null, foil = false) => ({
    card: { idProduct, oracleId, name: oracleId, printingId: `p${idProduct}` } as CardSummary,
    foil, quantity, unitValueCents: unit, valueCents: unit === null ? null : unit * quantity,
    paidCents: paidEach === null ? 0 : paidEach * quantity, pricedQuantity: paidEach === null ? 0 : quantity,
    unitValuePrevCents: unit, itemIds: [idProduct], copies: [],
  }) as CollectionEntry

  it('adds up quantity, value, paid and gain across printings and finishes', () => {
    const rows = groupByCard([row(1, 'bolt', 2, 100, 50), row(2, 'bolt', 1, 400, 100, true), row(3, 'doom', 1, null, null)])
    expect(rows).toHaveLength(2)
    const bolt = rows.find((r) => r.card.oracleId === 'bolt')!
    expect(bolt.quantity).toBe(3)
    expect(bolt.valueCents).toBe(600)
    expect(bolt.paidCents).toBe(200)
    expect(bolt.unitValueCents).toBe(200)
    expect(bolt.card.idProduct).toBe(2)
    expect(bolt.foil).toBe(false)
    expect(bolt.cardFoil).toBe(true) // the copy in the picture
    expect(gain(bolt)).toBe(400)
    expect(totals(rows)).toMatchObject({ cards: 4, printings: 2, valueCents: 600, paidCents: 200, gainCents: 400 })
  })

  it('gives the change of the total, and none when a copy had no value a month ago', () => {
    const now = [row(1, 'bolt', 2, 100, 50), row(2, 'bolt', 1, 400, 100)]
    const before = (a: number | null, b: number | null) =>
      groupByCard([{ ...now[0], unitValuePrevCents: a }, { ...now[1], unitValuePrevCents: b }])[0]
    expect(monthPct(before(100, 100))).toBeCloseTo(100) // 3,00 to 6,00 together
    expect(monthPct(before(100, null))).toBeNull()
  })

  it("shows the card by the preferred printing (a deck's own) when it has it", () => {
    const rows = groupByCard([row(1, 'bolt', 2, 100, 50), row(2, 'bolt', 1, 400, 100)], new Set([1]))
    expect(rows[0].card.idProduct).toBe(1)
  })
})

describe('sorting the grid by value', () => {
  const row = (name: string, value: number | null, quantity: number) =>
    ({ card: { name, value, valueFoil: null }, foil: false, quantity, valueCents: value && value * quantity }) as CollectionEntry

  it('goes by the price on the tile, not by all copies together', () => {
    const rows = [row('Nine cheap', 25, 9), row('None', null, 1), row('One dear', 100, 1)]
    expect([...rows].sort(gridSorters.value).map((e) => e.card.name)).toEqual(['One dear', 'Nine cheap', 'None'])
    expect([...rows].sort(gridSorters.valueAsc).map((e) => e.card.name)).toEqual(['Nine cheap', 'One dear', 'None'])
  })
})

describe('recently added', () => {
  const row = (name: string, copies: { id: number; acquiredOn: string; addedAt: string }[]) =>
    ({ card: { name }, copies: copies.map((c) => ({ quantity: 1, unitPriceCents: null, ...c })) }) as unknown as CollectionEntry

  it('goes by the day you got the copy, newest first, then the one added later', () => {
    const old = row('Old order', [{ id: 1, acquiredOn: '2024-05-01', addedAt: '2026-12-16T10:00:00Z' }])
    const scanned = row('Scanned', [{ id: 9, acquiredOn: '2026-12-20', addedAt: '2026-12-20T18:00:00Z' }])
    const sameDay = row('Bought that day', [{ id: 5, acquiredOn: '2026-12-20', addedAt: '2026-12-20T09:00:00Z' }])
    const sorted = [old, sameDay, scanned].sort(ownedSorters.added).map((e) => e.card.name)
    expect(sorted).toEqual(['Scanned', 'Bought that day', 'Old order'])
  })

  it('reads the old sort name in saved links', () => {
    expect(sortFor('bought', true, '')).toBe('added')
  })
})
