import { describe, expect, it } from 'vitest'
import type { DeckCard } from '../api/types'
import { averageManaValue, type CardGroup, columnCount, flowColumns, grouped, ownership, groupOf, groupValue, identityCost, manaCurve, problems, splitColumns, typeCounts } from './deck'

const card = (p: Partial<DeckCard>): DeckCard => ({
  id: 1, board: 'main', quantity: 1, finish: 'nonfoil', scryfallId: 's', oracleId: 'o', name: 'X', setCode: 'tst',
  setName: 'Test', collectorNumber: '1', manaCost: null, typeLine: 'Instant', cmc: 1, colorIdentity: 'R', finishes: ['nonfoil'],
  imageNormal: null, imageArtCrop: null, imageBack: null, artist: null, gameChanger: false, canBeCommander: false, idProduct: null, unitValueCents: null,
  owned: 0, ownedPrinting: 0, legal: true, bannedAsCommander: false, outsideIdentity: false, tooMany: false, ...p,
})

describe('deck groups', () => {
  it('sorts cards by board, then front-face type', () => {
    expect(groupOf(card({ board: 'commander', typeLine: 'Legendary Creature — Human' }))).toBe('Commander')
    expect(groupOf(card({ board: 'maybe', typeLine: 'Land' }))).toBe('Maybeboard')
    expect(groupOf(card({ typeLine: 'Artifact Creature — Golem' }))).toBe('Creatures')
    expect(groupOf(card({ typeLine: 'Land Creature — Forest Dryad' }))).toBe('Lands')
    expect(groupOf(card({ typeLine: 'Enchantment — Room // Enchantment — Room' }))).toBe('Enchantments')
    expect(groupOf(card({ typeLine: 'Sorcery // Land' }))).toBe('Sorceries')
    expect(groupOf(card({ typeLine: null }))).toBe('Other')
  })

  it('leaves out empty groups and counts copies', () => {
    const g = grouped([card({ name: 'B', typeLine: 'Basic Land — Plains', quantity: 3 }), card({ name: 'A', typeLine: 'Basic Land — Swamp' }),
      card({ board: 'commander', typeLine: 'Legendary Creature' })])
    expect(g.map((x) => x.group)).toEqual(['Commander', 'Lands'])
    expect(g[1].count).toBe(4)
    expect(g[1].cards.map((c) => c.name)).toEqual(['A', 'B'])
  })
})

describe('mana curve', () => {
  it('counts non-land deck cards by mana value, 7+ together', () => {
    const cards = [card({ cmc: 0 }), card({ cmc: 2, quantity: 2 }), card({ cmc: 9 }), card({ cmc: 1, typeLine: 'Land' }),
      card({ cmc: 3, board: 'maybe' })]
    expect(manaCurve(cards)).toEqual([1, 0, 2, 0, 0, 0, 0, 1])
    expect(averageManaValue(cards)).toBeCloseTo(13 / 4)
    expect(averageManaValue([])).toBeNull()
  })
})

describe('problems and identity', () => {
  it('names what is wrong', () => {
    expect(problems(card({}), 'commander')).toEqual([])
    expect(problems(card({ legal: false, outsideIdentity: true, tooMany: true }), 'commander')).toHaveLength(3)
    expect(problems(card({ board: 'commander', bannedAsCommander: true }), 'duel')).toEqual(['Banned commander in Duel'])
    expect(problems(card({ legal: false }), 'duel')).toEqual(['Not legal in Duel'])
  })
  it('turns an identity into mana symbols', () => {
    expect(identityCost('WBR')).toBe('{W}{B}{R}')
    expect(identityCost('')).toBe('{C}')
    expect(identityCost(null)).toBeNull()
  })
})

describe('group columns', () => {
  const group = (name: string, rows: number) => ({ group: name, count: rows,
    cards: Array.from({ length: rows }, (_, i) => card({ id: i, name: `${name}${i}` })) }) as unknown as CardGroup

  it('fits at least 380 px per column, 1 to 3', () => {
    expect(columnCount(375)).toBe(1)
    expect(columnCount(780)).toBe(1)
    // a 1300 px wide window (4K screen at high scaling) leaves about 845 px for the list: two columns
    expect(columnCount(845)).toBe(2)
    expect(columnCount(1300)).toBe(3)
    expect(columnCount(3000)).toBe(3)
  })

  it('keeps the group order and evens out the columns', () => {
    // the Caesar deck: commander, creatures 33, walkers, instants, sorceries, artifacts, enchantments, lands 32 lines
    const groups = [group('Commander', 1), group('Creatures', 33), group('Planeswalkers', 2), group('Instants', 5),
      group('Sorceries', 4), group('Artifacts', 5), group('Enchantments', 15), group('Lands', 32)]
    const names = (cols: CardGroup[][]) => cols.map((c) => c.map((g) => g.group))
    expect(names(splitColumns(groups, 1))).toEqual([groups.map((g) => g.group)])
    expect(names(splitColumns(groups, 2))).toEqual([['Commander', 'Creatures', 'Planeswalkers', 'Instants', 'Sorceries'],
      ['Artifacts', 'Enchantments', 'Lands']])
    expect(names(splitColumns(groups, 3))).toEqual([['Commander', 'Creatures'],
      ['Planeswalkers', 'Instants', 'Sorceries', 'Artifacts', 'Enchantments'], ['Lands']])
  })

  it('never makes more columns than groups', () => {
    expect(splitColumns([group('Lands', 3)], 3)).toHaveLength(1)
    expect(splitColumns([], 3)).toEqual([[]])
  })

  it('sums a group\'s value over copies', () => {
    expect(groupValue([card({ unitValueCents: 150, quantity: 2 }), card({ unitValueCents: null })])).toBe(300)
  })
})

describe('grouping and sorting', () => {
  const cards = [card({ id: 1, name: 'Bolt', typeLine: 'Instant', cmc: 1, unitValueCents: 50 }),
    card({ id: 2, name: 'Angel', typeLine: 'Creature — Angel', cmc: 5, unitValueCents: 900 }),
    card({ id: 3, name: 'Island', typeLine: 'Basic Land — Island', cmc: 0, unitValueCents: 10, quantity: 4 }),
    card({ id: 4, name: 'Boss', board: 'commander', typeLine: 'Legendary Creature' }),
    card({ id: 5, name: 'Maybe', board: 'maybe', typeLine: 'Sorcery' })]
  const names = (gs: CardGroup[]) => gs.map((g) => [g.group, g.cards.map((c) => c.name)])

  it('with no grouping keeps only the commander and the maybeboard apart', () => {
    expect(names(grouped(cards, 'none'))).toEqual([['Commander', ['Boss']], ['Cards', ['Angel', 'Bolt', 'Island']], ['Maybeboard', ['Maybe']]])
  })

  it('sorts by mana value or by price, then name', () => {
    expect(grouped(cards, 'none', 'mana')[1].cards.map((c) => c.name)).toEqual(['Island', 'Bolt', 'Angel'])
    expect(grouped(cards, 'none', 'price')[1].cards.map((c) => c.name)).toEqual(['Angel', 'Bolt', 'Island'])
  })
})

describe('type counts', () => {
  it('counts the other face of double-faced cards on top', () => {
    const counts = typeCounts([card({ typeLine: 'Basic Land — Island', quantity: 30 }), card({ typeLine: 'Sorcery // Land' }),
      card({ typeLine: 'Instant // Land', quantity: 2 }), card({ typeLine: 'Enchantment — Room // Enchantment — Room' }),
      card({ board: 'commander', typeLine: 'Legendary Creature' }), card({ board: 'maybe', typeLine: 'Land' })])
    expect(counts).toEqual([
      { group: 'Instants', count: 2, withBacks: 2 }, { group: 'Sorceries', count: 1, withBacks: 1 },
      { group: 'Enchantments', count: 1, withBacks: 1 }, { group: 'Lands', count: 30, withBacks: 33 }])
  })
})

describe('flowColumns', () => {
  const card = (id: number, board: DeckCard['board'] = 'main') => ({ id, board } as DeckCard)
  const g = (group: CardGroup['group'], n: number, from = 0): CardGroup =>
    ({ group, count: n, cards: Array.from({ length: n }, (_, i) => card(from + i)) })

  it('runs one big group on across the columns, evenly', () => {
    const cols = flowColumns([g('Commander', 1), g('Cards', 99, 1)], 3)
    expect(cols).toHaveLength(3)
    const heights = cols.map((c) => c.reduce((t, p) => t + p.cards.length + 2, 0))
    expect(Math.max(...heights) - Math.min(...heights)).toBeLessThanOrEqual(3)
    expect(cols[1][0]).toMatchObject({ group: 'Cards', continued: true })
    expect(cols.flat().flatMap((p) => p.cards).map((c) => c.id)).toEqual(Array.from({ length: 100 }, (_, i) => i))
  })

  it('keeps everything in one column when there is one', () => {
    expect(flowColumns([g('Commander', 1), g('Cards', 9, 1)], 1)).toHaveLength(1)
  })
})

describe('ownership', () => {
  const row = (board: DeckCard['board'], quantity: number, oracleId: string, scryfallId: string, owned: number, ownedPrinting: number) =>
    ({ board, quantity, oracleId, scryfallId, owned, ownedPrinting } as DeckCard)

  it('counts copies in any printing and in the deck\'s printing, each copy once', () => {
    const cards = [
      row('commander', 1, 'kefka', 'k1', 1, 1),
      row('main', 4, 'forest', 'f1', 3, 1),     // 3 Forests owned, 1 of them this printing
      row('main', 2, 'forest', 'f1', 3, 1),     // same printing, foil row: nothing left to hand out
      row('main', 1, 'bolt', 'b1', 1, 0),       // owned in another printing only
      row('maybe', 1, 'ring', 'r1', 0, 0),
    ]
    expect(ownership(cards)).toEqual({ cards: 8, anyPrinting: 5, exactPrinting: 2 })
  })
})

