import type { DeckCard } from '../api/types'

/** Formats a deck can be checked against (the backend's CardQuery.FORMATS), with their names. */
export const FORMATS = [
  ['commander', 'Commander'], ['duel', 'Duel'], ['modern', 'Modern'], ['pioneer', 'Pioneer'], ['standard', 'Standard'],
  ['legacy', 'Legacy'], ['vintage', 'Vintage'], ['pauper', 'Pauper'],
] as const

export const formatLabel = (format: string) => FORMATS.find(([key]) => key === format)?.[1] ?? format

/** Formats with a commander and 100 cards, one of each (the backend's CardQuery.COMMANDER_FORMATS). */
export const hasCommander = (format: string | undefined) => format === 'commander' || format === 'duel'

/** How many cards a deck of that format has, or null when it isn't a fixed number. */
export const deckSize = (format: string) => (hasCommander(format) ? 100 : null)

/**
 * The groups a deck list is shown in, in this order. Grouped by type a card goes in the first type its front face has;
 * with no grouping the deck is one "Cards" group. Commander and Maybeboard are always their own groups.
 */
export const GROUPS = ['Commander', 'Cards', 'Creatures', 'Planeswalkers', 'Battles', 'Instants', 'Sorceries', 'Artifacts',
  'Enchantments', 'Lands', 'Other', 'Maybeboard'] as const
export type Group = (typeof GROUPS)[number]
/** The card types, in list order: the groups a face can belong to. */
export const TYPE_GROUPS: Group[] = ['Creatures', 'Planeswalkers', 'Battles', 'Instants', 'Sorceries', 'Artifacts', 'Enchantments', 'Lands', 'Other']

export type GroupBy = 'type' | 'none'
export type SortBy = 'name' | 'mana' | 'price'
export const GROUP_BY: readonly (readonly [GroupBy, string])[] = [['type', 'Type'], ['none', 'None']]
export const SORT_BY: readonly (readonly [SortBy, string])[] = [['name', 'Name'], ['mana', 'Mana value'], ['price', 'Price']]

const BY_TYPE: [string, Group][] = [
  ['Creature', 'Creatures'], ['Planeswalker', 'Planeswalkers'], ['Battle', 'Battles'], ['Land', 'Lands'],
  ['Instant', 'Instants'], ['Sorcery', 'Sorceries'], ['Artifact', 'Artifacts'], ['Enchantment', 'Enchantments'],
]

/** The type group of one face's type line. An artifact creature is a creature; a land creature (Dryad Arbor) a land. */
function faceGroup(typeLine: string | undefined): Group {
  const t = typeLine ?? ''
  if (t.includes('Land')) return 'Lands'
  for (const [type, group] of BY_TYPE) if (t.includes(type)) return group
  return 'Other'
}

export function groupOf(card: Pick<DeckCard, 'board' | 'typeLine'>, by: GroupBy = 'type'): Group {
  if (card.board === 'commander') return 'Commander'
  if (card.board === 'maybe') return 'Maybeboard'
  if (by === 'none') return 'Cards'
  return faceGroup((card.typeLine ?? '').split(' // ')[0])
}

export interface CardGroup {
  group: Group
  cards: DeckCard[]
  count: number
  /** the rest of a group that began in the column before */
  continued?: boolean
  /** all of the group's cards, when cards is only a part */
  whole?: DeckCard[]
}

const byName = (a: DeckCard, b: DeckCard) => a.name.localeCompare(b.name)
const SORTS: Record<SortBy, (a: DeckCard, b: DeckCard) => number> = {
  name: byName,
  // cards without a mana value (lands) last
  mana: (a, b) => (a.cmc ?? 99) - (b.cmc ?? 99) || byName(a, b),
  // dearest first; unpriced last
  price: (a, b) => (b.unitValueCents ?? -1) * b.quantity - (a.unitValueCents ?? -1) * a.quantity || byName(a, b),
}

/** Cards grouped by GROUPS (empty groups left out), each group sorted. */
export function grouped(cards: DeckCard[], by: GroupBy = 'type', sort: SortBy = 'name'): CardGroup[] {
  const groups = new Map<Group, DeckCard[]>()
  for (const c of cards) {
    const g = groupOf(c, by)
    groups.set(g, [...(groups.get(g) ?? []), c])
  }
  return GROUPS.filter((g) => groups.has(g)).map((g) => {
    const list = groups.get(g)!.sort(SORTS[sort])
    return { group: g, cards: list, count: list.reduce((n, c) => n + c.quantity, 0) }
  })
}

export interface TypeCount { group: Group; count: number; withBacks: number }

/**
 * Copies of each card type in the main deck (not the commander or the maybeboard). count goes by the front face, like
 * the list; withBacks also counts cards whose other face is that type, such as a modal double-faced spell with a land
 * back ("Lands 34 (37)"). Types with neither are left out.
 */
export function typeCounts(cards: DeckCard[]): TypeCount[] {
  const front = new Map<Group, number>()
  const back = new Map<Group, number>()
  for (const c of cards) {
    if (c.board !== 'main') continue
    const [f, b] = (c.typeLine ?? '').split(' // ')
    const fg = faceGroup(f)
    front.set(fg, (front.get(fg) ?? 0) + c.quantity)
    if (b === undefined) continue
    const bg = faceGroup(b)
    if (bg !== fg) back.set(bg, (back.get(bg) ?? 0) + c.quantity)
  }
  return TYPE_GROUPS.filter((g) => front.has(g) || back.has(g))
    .map((g) => ({ group: g, count: front.get(g) ?? 0, withBacks: (front.get(g) ?? 0) + (back.get(g) ?? 0) }))
}

/** Copies per mana value 0..7+ (index 7 = 7 or more), lands and the maybeboard left out. */
export function manaCurve(cards: DeckCard[]): number[] {
  const curve = new Array(8).fill(0)
  for (const c of cards) {
    if (c.board === 'maybe' || groupOf(c) === 'Lands' || c.cmc === null) continue
    curve[Math.min(7, Math.floor(c.cmc))] += c.quantity
  }
  return curve
}

/** Average mana value of the non-land cards in the deck, or null with none. */
export function averageManaValue(cards: DeckCard[]): number | null {
  let total = 0, n = 0
  for (const c of cards) {
    if (c.board === 'maybe' || groupOf(c) === 'Lands' || c.cmc === null) continue
    total += c.cmc * c.quantity
    n += c.quantity
  }
  return n === 0 ? null : total / n
}

/** What is wrong with a card in this deck, for its warning marker; empty when nothing is. */
export function problems(c: DeckCard, format: string): string[] {
  const out: string[] = []
  if (c.legal === false) out.push(`Not legal in ${formatLabel(format)}`)
  if (c.bannedAsCommander) out.push(`Banned commander in ${formatLabel(format)}`)
  if (c.outsideIdentity) out.push("Outside the commander's colour identity")
  if (c.tooMany) out.push('More than one copy in a singleton deck')
  return out
}

/** Mana symbols for a colour identity, e.g. "WB" → "{W}{B}", colourless → "{C}". */
export function identityCost(identity: string | null): string | null {
  if (identity === null) return null
  return identity === '' ? '{C}' : [...identity].map((c) => `{${c}}`).join('')
}

/** Value of a group: each card's price times its copies (cards Cardmarket has no price for count as 0). */
export function groupValue(cards: DeckCard[]): number {
  return cards.reduce((sum, c) => sum + (c.unitValueCents ?? 0) * c.quantity, 0)
}

/**
 * How many group columns fit a list this wide: each column wants at least 380 px (plus the 32 px gap), at most 3.
 * The row hides its set code in a column under 420 px, so the name keeps the room (styles.css "decks").
 */
export function columnCount(width: number): number {
  return Math.max(1, Math.min(3, Math.floor((width + 32) / 412)))
}

/**
 * Cuts the groups into n columns that keep the group order (read column by column, Commander first, Maybeboard last)
 * and never split a group, so the tallest column is as short as it can be. A group's height is its rows plus about
 * two rows for its heading and gap. Never more columns than groups.
 */
export function splitColumns(groups: CardGroup[], n: number): CardGroup[][] {
  const k = Math.max(1, Math.min(n, groups.length))
  if (k <= 1) return [groups]
  const h = groups.map((g) => g.cards.length + 2)
  // best[i][j]: the shortest tallest column when the first i groups go into j columns; cut[i][j]: where the last one starts
  const sums = [0]
  for (const x of h) sums.push(sums[sums.length - 1] + x)
  const best: number[][] = Array.from({ length: groups.length + 1 }, () => new Array(k + 1).fill(Infinity))
  const cut: number[][] = Array.from({ length: groups.length + 1 }, () => new Array(k + 1).fill(0))
  best[0][0] = 0
  for (let i = 1; i <= groups.length; i++) {
    for (let j = 1; j <= Math.min(i, k); j++) {
      for (let s = j - 1; s < i; s++) {
        const tall = Math.max(best[s][j - 1], sums[i] - sums[s])
        if (tall < best[i][j]) { best[i][j] = tall; cut[i][j] = s }
      }
    }
  }
  const cols: CardGroup[][] = []
  let i = groups.length
  for (let j = k; j >= 1; j--) {
    const s = cut[i][j]
    cols.unshift(groups.slice(s, i))
    i = s
  }
  return cols
}

/**
 * Like splitColumns, but a group may run on into the next column, like text in a newspaper. For a list without type
 * groups, where one group holds nearly every card and would otherwise fill one column alone. Columns get as near the
 * same height as whole rows allow; a part in a new column is marked continued.
 */
export function flowColumns(groups: CardGroup[], n: number): CardGroup[][] {
  const k = Math.max(1, n)
  const total = groups.reduce((t, g) => t + g.cards.length + 2, 0)
  if (k === 1) return [groups]
  const per = Math.ceil(total / k)
  const cols: CardGroup[][] = [[]]
  let used = 0
  for (const g of groups) {
    let rest = g.cards
    let continued = false
    while (rest.length > 0) {
      const room = per - used - 2
      // no room for a heading and a row here: next column (the last column takes what is left)
      if (room < 1 && cols.length < k) { cols.push([]); used = 0; continue }
      const take = cols.length < k ? Math.min(rest.length, room) : rest.length
      const part = rest.slice(0, take)
      cols[cols.length - 1].push({ ...g, cards: part, continued, whole: g.cards })
      used += part.length + 2
      rest = rest.slice(take)
      continued = true
    }
  }
  return cols.filter((c) => c.length > 0)
}

export interface Ownership { cards: number; anyPrinting: number; exactPrinting: number }

/**
 * How much of the deck (commander + main) your collection covers: in any printing of each card, and in the very
 * printing the deck names (any finish). Copies are handed out to the deck's rows in order, so two rows of one card
 * can't both count the same copy (as DeckService.summary does for any printing).
 */
export function ownership(cards: DeckCard[]): Ownership {
  const leftAny = new Map<string, number>()
  const leftExact = new Map<string, number>()
  const take = (left: Map<string, number>, key: string | null, have: number, want: number) => {
    if (key === null) return 0
    const n = Math.min(left.get(key) ?? have, want)
    left.set(key, (left.get(key) ?? have) - n)
    return n
  }
  let total = 0, any = 0, exact = 0
  for (const c of cards) {
    if (c.board === 'maybe') continue
    total += c.quantity
    any += take(leftAny, c.oracleId, c.owned, c.quantity)
    exact += take(leftExact, c.scryfallId, c.ownedPrinting, c.quantity)
  }
  return { cards: total, anyPrinting: any, exactPrinting: exact }
}

/** The deck as a search term: deck:name, quoted when it has spaces, or deck:id when the name can't be quoted. */
export function deckTerm(deck: { id: number; name: string }) {
  if (deck.name.includes('"') || deck.name.trim() !== deck.name || deck.name === '') return `deck:${deck.id}`
  return /[\s()&|!]/.test(deck.name) ? `deck:"${deck.name}"` : `deck:${deck.name}`
}

/** "Ajani, Nacatl Pariah // Ajani, Nacatl Avenger" → "Ajani, Nacatl Pariah": the list shows the front face. */
export function frontName(name: string) {
  return name.split(' // ')[0]
}
