import { describe, expect, it } from 'vitest'
import type { CardSummary } from '../api/types'
import { finishesOf, listingFor, ownedFirst, samePrinting, tileFoilBadge } from './listings'

const card = (idProduct: number, finish: string | null, printingId: string | null = 'p1') =>
  ({ idProduct, finish, printingId } as CardSummary)

describe('listingFor', () => {
  const nonfoil = card(1, 'nonfoil')
  const foil = card(2, 'foil')
  const listings = [nonfoil, foil]

  it('prices foil by the foil listing when viewing the non-foil one', () => {
    expect(listingFor(nonfoil, listings, true).idProduct).toBe(2)
    expect(listingFor(nonfoil, listings, false).idProduct).toBe(1)
  })
  it('prices non-foil by the non-foil listing when viewing the foil one', () => {
    expect(listingFor(foil, listings, false).idProduct).toBe(1)
  })
  it('keeps a listing that sells every finish', () => {
    const all = card(3, null)
    expect(listingFor(all, [all, card(4, 'etched')], true).idProduct).toBe(3)
  })
})

describe('ownedFirst', () => {
  it('puts the printings you own first and keeps the order otherwise', () => {
    const list = [card(1, null, 'a'), card(2, null, 'b'), card(3, null, 'c'), card(4, null, null)]
    expect(ownedFirst(list, { c: 2, 'product:4': 1 }).map((c) => c.idProduct)).toEqual([3, 4, 1, 2])
  })
})

describe('samePrinting', () => {
  it('groups by printing, and by listing when there is none', () => {
    expect(samePrinting(card(1, null), card(2, 'foil'))).toBe(true)
    expect(samePrinting(card(1, null, null), card(2, null, null))).toBe(false)
  })
})

describe('tileFoilBadge', () => {
  const base = { trend: 100, trendFoil: 200, finish: null, foilTreatment: null } as unknown as CardSummary
  it('says Foil for a foil copy, or its special foil', () => {
    expect(tileFoilBadge(base, true)).toBe('Foil')
    expect(tileFoilBadge({ ...base, foilTreatment: 'fracturefoil' }, true)).toBe('Fracture foil')
  })
  it('names a special foil on listings that only sell it', () => {
    expect(tileFoilBadge({ ...base, trend: null, foilTreatment: 'fracturefoil' }, false)).toBe('Fracture foil')
    expect(tileFoilBadge({ ...base, finish: 'surgefoil', foilTreatment: 'surgefoil' }, false)).toBe('Surge foil')
  })
  it('says nothing for plain listings', () => {
    expect(tileFoilBadge(base, false)).toBeNull()
    expect(tileFoilBadge({ ...base, trend: null }, false)).toBeNull()
  })
})

describe('finishesOf', () => {
  const priced = (trend: number | null, trendFoil: number | null) => ({ trend, trendFoil })
  it('reads Scryfall finishes', () => {
    expect(finishesOf(priced(1, 1), 'nonfoil,foil')).toEqual({ normal: true, foil: true })
    expect(finishesOf(priced(1, 1), 'foil')).toEqual({ normal: false, foil: true })
    expect(finishesOf(priced(1, 1), 'nonfoil')).toEqual({ normal: true, foil: false })
    expect(finishesOf(priced(1, 1), 'etched')).toEqual({ normal: false, foil: true })
  })
  it('falls back to which prices exist', () => {
    expect(finishesOf(priced(null, 5))).toEqual({ normal: false, foil: true })
    expect(finishesOf(priced(5, null))).toEqual({ normal: true, foil: false })
    expect(finishesOf(priced(null, null))).toEqual({ normal: true, foil: true })
  })
})
