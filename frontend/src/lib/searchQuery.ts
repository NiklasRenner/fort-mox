/**
 * The Filters panel is a view of the search text: it reads the filter terms (r: p: y:) that stand on their own at
 * the top level of the query, and writes changes back as text. The query language itself is parsed by the backend
 * (catalog/CardQuery.java); this only needs to find and replace those few terms.
 */

export const RARITIES = ['common', 'uncommon', 'rare', 'mythic', 'special', 'bonus']

/** The panel's values: prices in cents, years as typed (only complete 4-digit years are written). */
export interface SearchFilterValues {
  rarities: string[]
  minPrice: number | null
  maxPrice: number | null
  fromYear: string
  toYear: string
}

export const NO_FILTERS: SearchFilterValues = { rarities: [], minPrice: null, maxPrice: null, fromYear: '', toYear: '' }

// Same tokens as the backend: "(" or "!(", ")", "&", "|", or a term (optional !, optional key + operator, value).
const TOKEN = /(!?\()|(\))|(&)|(\|)|(!?)(?:([A-Za-z]+)(<=|>=|!=|:|=|<|>))?("[^"]*"?|[^\s()"&|]+)/g

interface Token { kind: 'open' | 'close' | 'and' | 'or' | 'term'; start: number; end: number; text: string
  neg?: boolean; key?: string; op?: string; value?: string }

function tokenize(q: string): Token[] {
  const out: Token[] = []
  for (const m of q.matchAll(TOKEN)) {
    const base = { start: m.index, end: m.index + m[0].length, text: m[0] }
    if (m[1]) out.push({ ...base, kind: 'open', neg: m[1] === '!(' })
    else if (m[2]) out.push({ ...base, kind: 'close' })
    else if (m[3]) out.push({ ...base, kind: 'and' })
    else if (m[4]) out.push({ ...base, kind: 'or' })
    else {
      const word = !m[5] && !m[6] && !m[8].startsWith('"') ? m[8].toLowerCase() : ''
      if (word === 'or' || word === 'and') out.push({ ...base, kind: word })
      else out.push({ ...base, kind: 'term', neg: !!m[5], key: m[6]?.toLowerCase(), op: m[7], value: m[8].replace(/^"|"$/g, '') })
    }
  }
  return out
}

/** A top-level piece of the query: a term, a (group), or an and / or between them. */
interface Piece { kind: 'item' | 'and' | 'or'; start: number; end: number; tokens: Token[]; negGroup?: boolean }

function pieces(q: string): Piece[] {
  const tokens = tokenize(q)
  const out: Piece[] = []
  for (let i = 0; i < tokens.length; i++) {
    const t = tokens[i]
    if (t.kind === 'and' || t.kind === 'or') out.push({ kind: t.kind, start: t.start, end: t.end, tokens: [t] })
    else if (t.kind === 'term') out.push({ kind: 'item', start: t.start, end: t.end, tokens: [t] })
    else if (t.kind === 'close') continue  // a stray ")"
    else {
      // a group runs to its matching ")", or to the end while it's still being typed
      let depth = 0
      let j = i
      for (; j < tokens.length; j++) {
        if (tokens[j].kind === 'open') depth++
        else if (tokens[j].kind === 'close' && --depth === 0) break
      }
      const last = tokens[Math.min(j, tokens.length - 1)]
      out.push({ kind: 'item', start: t.start, end: last.end, tokens: tokens.slice(i + 1, j), negGroup: t.neg })
      i = j
    }
  }
  return out
}

const RARITY_LETTERS: Record<string, string> = { c: 'common', u: 'uncommon', r: 'rare', m: 'mythic', s: 'special', b: 'bonus' }
const rarity = (v: string) => RARITY_LETTERS[v.toLowerCase()] ?? (RARITIES.includes(v.toLowerCase()) ? v.toLowerCase() : null)
const RANGE = /^(\d+(?:[.,]\d+)?)?-(\d+(?:[.,]\d+)?)?$/
const cents = (v: string | undefined) => (v === undefined ? null : Math.round(Number(v.replace(',', '.')) * 100))

/** What a piece sets in the panel, or null if it isn't a plain filter term (then it's left alone). */
function filterOf(p: Piece): Partial<SearchFilterValues> | null {
  if (p.kind !== 'item') return null
  const plain = (t: Token) => t.kind === 'term' && !t.neg && (t.op === ':' || t.op === '=')
  if (p.tokens.length === 1 && p.tokens[0].start === p.start) {
    const t = p.tokens[0]
    if (!plain(t) || !t.value) return null
    const v = t.value.toLowerCase()
    switch (t.key) {
      case 'r': { const r = rarity(v); return r ? { rarities: [r] } : null }
      case 'p': {
        const m = RANGE.exec(v)
        return m && (m[1] || m[2]) ? { minPrice: cents(m[1]), maxPrice: cents(m[2]) } : null
      }
      case 'y': {
        if (/^\d{4}$/.test(v)) return { fromYear: v, toYear: v }
        const m = /^(\d{4})?-(\d{4})?$/.exec(v)
        return m && (m[1] || m[2]) ? { fromYear: m[1] ?? '', toYear: m[2] ?? '' } : null
      }
      default: return null
    }
  }
  // (r:rare | r:mythic), as the panel writes several rarities
  if (p.negGroup || !p.tokens.length) return null
  const rarities: string[] = []
  for (const t of p.tokens) {
    if (t.kind === 'or') continue
    const r = t.kind === 'term' && plain(t) && t.key === 'r' && t.value ? rarity(t.value) : null
    if (!r) return null
    rarities.push(r)
  }
  return { rarities }
}

const hasTopLevelOr = (ps: Piece[]) => ps.some((p) => p.kind === 'or')

/** The panel's values as the query states them. A query with a top-level "or" has no panel filters. */
export function readFilters(q: string): SearchFilterValues {
  const ps = pieces(q)
  const out = { ...NO_FILTERS }
  if (hasTopLevelOr(ps)) return out
  for (const p of ps) Object.assign(out, filterOf(p) ?? {})
  out.rarities = RARITIES.filter((r) => out.rarities.includes(r))
  return out
}

export function filterCount(f: SearchFilterValues): number {
  return [f.rarities.length > 0, f.minPrice !== null || f.maxPrice !== null, f.fromYear || f.toYear]
    .filter(Boolean).length
}

const euro = (c: number) => String(c / 100)

/** The panel's values as query text, e.g. "(r:rare | r:mythic) p:1- y:2010-2015". */
function filtersText(f: SearchFilterValues): string {
  const parts: string[] = []
  const rs = RARITIES.filter((r) => f.rarities.includes(r))
  if (rs.length === 1) parts.push(`r:${rs[0]}`)
  if (rs.length > 1) parts.push(`(${rs.map((r) => `r:${r}`).join(' | ')})`)
  if (f.minPrice !== null || f.maxPrice !== null) {
    parts.push(`p:${f.minPrice === null ? '' : euro(f.minPrice)}-${f.maxPrice === null ? '' : euro(f.maxPrice)}`)
  }
  const from = /^\d{4}$/.test(f.fromYear) ? f.fromYear : ''
  const to = /^\d{4}$/.test(f.toYear) ? f.toYear : ''
  if (from && from === to) parts.push(`y:${from}`)
  else if (from || to) parts.push(`y:${from}-${to}`)
  return parts.join(' ')
}

/** The query with its filter terms replaced by the panel's values; everything else is kept as typed. */
export function writeFilters(q: string, f: SearchFilterValues): string {
  const ps = pieces(q)
  const filters = filtersText(f)
  if (hasTopLevelOr(ps)) {
    // "a or b" + filter must not become "a or (b and filter)"
    return !filters ? q.trim() : !q.trim() ? filters : `(${q.trim()}) ${filters}`
  }
  const kept = ps.filter((p) => !filterOf(p))
  // drop an "and" left dangling at either end or next to another one
  const tidy = kept.filter((p, i) => p.kind === 'item' || (i > 0 && i < kept.length - 1 && kept[i - 1].kind === 'item'))
  while (tidy.length && tidy[tidy.length - 1].kind !== 'item') tidy.pop()
  const rest = tidy.map((p) => q.slice(p.start, p.end)).join(' ')
  return [rest, filters].filter(Boolean).join(' ')
}
