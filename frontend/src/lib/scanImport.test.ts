import { describe, expect, it } from 'vitest'
import type { ScanPhoto, ScanSession, ScanToAdd } from '../api/types'
import { commanderChoices, decide, defaultChoice, defaultRepeatChoice, findRepeats, groupBySession, pickSessions, repeatsToRemove, splitReady } from './scanImport'

let n = 0
const entry = (idProduct: number | null, owned: number, foil = false, problem: string | null = null): ScanToAdd =>
  ({ photo: { id: ++n } as ScanPhoto, finish: foil ? 'foil' : 'nonfoil', idProduct, foil, owned, problem, canBeCommander: false, anyNumber: false, versions: [] })

describe('splitReady', () => {
  it('groups scans of cards you already have, and leaves out the ones that need a fix', () => {
    const a = entry(1, 0), b1 = entry(2, 2), b2 = entry(2, 2), b3 = entry(2, 2), c = entry(2, 1, true), broken = entry(null, 0, false, 'Pick the finish')
    const { fresh, duplicates } = splitReady([a, b1, b2, b3, c, broken])
    expect(fresh).toEqual([a])
    expect(duplicates.map((g) => [g.entries.length, g.owned, g.extra])).toEqual([[3, 2, 1], [1, 1, 0]])
    expect(duplicates.map(defaultChoice)).toEqual(['new', 'skip'])
  })
})

describe('decide', () => {
  it('adds new cards, and per duplicate group none, only the extra copies, or all', () => {
    const a = entry(1, 0), b1 = entry(2, 2), b2 = entry(2, 2), b3 = entry(2, 2), c = entry(3, 1)
    const { fresh, duplicates } = splitReady([a, b1, b2, b3, c])
    expect(decide(fresh, duplicates, () => 'skip')).toEqual({ add: [a.photo.id], skip: [b1, b2, b3, c].map((e) => e.photo.id) })
    expect(decide(fresh, duplicates, defaultChoice)).toEqual({ add: [a.photo.id, b1.photo.id], skip: [b2.photo.id, b3.photo.id, c.photo.id] })
    expect(decide(fresh, duplicates, () => 'all').add).toHaveLength(5)
  })
})

describe('sessions', () => {
  const session = (id: number, name: string): ScanSession =>
    ({ id, name, startedAt: '2026-12-18T20:00:00Z', endedAt: null, scanned: 0, pending: 0 })
  const at = (id: number, sessionId: number | null): ScanToAdd => ({ ...entry(1, 0), photo: { id, sessionId } as ScanPhoto })

  it('groups waiting scans by session, oldest first, earlier scans before all', () => {
    const groups = groupBySession([at(1, 7), at(2, null), at(3, 5), at(4, 7)], [session(5, 'Shuri'), session(7, 'Gix')])
    expect(groups.map((g) => [g.key, g.session?.name, g.entries.map((e) => e.photo.id)])).toEqual([
      ['earlier', undefined, [2]], ['5', 'Shuri', [3]], ['7', 'Gix', [1, 4]]])
  })

  it('shows the asked sessions that still have cards, else the oldest', () => {
    const groups = groupBySession([at(1, 7), at(3, 5)], [session(5, 'Shuri'), session(7, 'Gix')])
    expect(pickSessions(groups, '7')).toEqual(['7'])
    expect(pickSessions(groups, '5,7')).toEqual(['5', '7'])
    expect(pickSessions(groups, '9')).toEqual(['5']) // that one is done
    expect(pickSessions(groups, null)).toEqual(['5'])
    expect(pickSessions([], null)).toEqual([])
  })
})

describe('repeats', () => {
  const scan = (printingId: string | null, sessionId = 1, more: Partial<ScanToAdd> = {}): ScanToAdd =>
    ({ ...entry(1, 0), ...more, photo: { id: ++n, printingId, sessionId, name: printingId } as ScanPhoto })

  it('finds the same printing scanned one right after the other, within a session', () => {
    const a1 = scan('a'), a2 = scan('a'), b = scan('b'), a3 = scan('a'), c1 = scan('c'), c2 = scan('c', 2), x1 = scan(null), x2 = scan(null)
    const groups = findRepeats([a1, a2, b, a3, c1, c2, x1, x2])
    expect(groups.map((g) => g.entries.map((e) => e.photo.id))).toEqual([[a1.photo.id, a2.photo.id]])
  })

  it('keeps one of a repeated card, every basic land', () => {
    const f1 = scan('forest', 1, { anyNumber: true }), f2 = scan('forest', 1, { anyNumber: true }), s1 = scan('sol'), s2 = scan('sol'), s3 = scan('sol')
    const groups = findRepeats([f1, f2, s1, s2, s3])
    expect(groups.map(defaultRepeatChoice)).toEqual(['all', 'one'])
    expect(repeatsToRemove(groups, defaultRepeatChoice)).toEqual([s2.photo.id, s3.photo.id])
    expect(repeatsToRemove(groups, () => 'all')).toEqual([])
  })

  it('offers the cards that can be a commander, or any card by name', () => {
    const leader = scan('leader', 1, { canBeCommander: true }), again = scan('leader', 1, { canBeCommander: true }), bolt = scan('bolt')
    expect(commanderChoices([bolt, leader, again], '')).toEqual([leader])
    expect(commanderChoices([bolt, leader, again], 'L')).toEqual([leader, bolt])
  })
})
