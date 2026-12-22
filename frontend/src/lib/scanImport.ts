import type { ScanDeckTarget, ScanSession, ScanToAdd } from '../api/types'
import { hasCommander } from './deck'

/** What to do with scanned copies of a card the collection already has. */
export type DuplicateChoice = 'skip' | 'new' | 'all'

/** Scanned copies of one card (listing + finish) that the collection already has some of. */
export interface DuplicateGroup {
  key: string
  entries: ScanToAdd[]
  /** copies already in the collection */
  owned: number
  /** scanned copies beyond those: maybe new cards (scanned 3, have 2: 1 new) */
  extra: number
}

const keyOf = (e: ScanToAdd) => `${e.idProduct}:${e.foil}`

/** The cards that can be added now, split into new ones and groups the collection already has. */
export function splitReady(list: ScanToAdd[]): { fresh: ScanToAdd[]; duplicates: DuplicateGroup[] } {
  const fresh: ScanToAdd[] = []
  const groups = new Map<string, DuplicateGroup>()
  for (const e of list) {
    if (e.problem || e.idProduct == null) continue
    if (e.owned <= 0) { fresh.push(e); continue }
    const k = keyOf(e)
    const g = groups.get(k) ?? { key: k, entries: [], owned: e.owned, extra: 0 }
    g.entries.push(e)
    g.extra = Math.max(0, g.entries.length - g.owned)
    groups.set(k, g)
  }
  return { fresh, duplicates: [...groups.values()] }
}

/** The default answer for a group: copies beyond the ones you have are probably new; otherwise skip. */
export function defaultChoice(g: DuplicateGroup): DuplicateChoice {
  return g.extra > 0 ? 'new' : 'skip'
}

/** Which scans to add and which to take off the list, given a choice per duplicate group. */
export function decide(fresh: ScanToAdd[], duplicates: DuplicateGroup[], choice: (g: DuplicateGroup) => DuplicateChoice) {
  const add = fresh.map((e) => e.photo.id)
  const skip: number[] = []
  for (const g of duplicates) {
    const ids = g.entries.map((e) => e.photo.id)
    const c = choice(g)
    const take = c === 'all' ? ids.length : c === 'new' ? g.extra : 0
    add.push(...ids.slice(0, take))
    skip.push(...ids.slice(take))
  }
  return { add, skip }
}

/** Scans waiting to be added from one scan session (session undefined: scanned before sessions existed). */
export interface SessionGroup {
  /** the session id, or "earlier" */
  key: string
  session?: ScanSession
  entries: ScanToAdd[]
}

export const EARLIER = 'earlier'

/** The waiting scans per session, oldest session first; scans from before sessions come first of all. */
export function groupBySession(list: ScanToAdd[], sessions: ScanSession[]): SessionGroup[] {
  const byId = new Map(sessions.map((s) => [s.id, s]))
  const groups = new Map<string, SessionGroup>()
  for (const e of list) {
    const id = e.photo.sessionId
    const key = id == null ? EARLIER : String(id)
    const g = groups.get(key) ?? { key, session: id == null ? undefined : byId.get(id), entries: [] }
    g.entries.push(e)
    groups.set(key, g)
  }
  const order = (g: SessionGroup) => (g.key === EARLIER ? -1 : Number(g.key))
  return [...groups.values()].sort((a, b) => order(a) - order(b))
}

/**
 * The sessions to show, from the URL's "sessions" (ids comma-separated): the ones of those that still have waiting
 * scans; when none (nothing asked, or all of them done), the oldest session.
 */
export function pickSessions(groups: SessionGroup[], param: string | null): string[] {
  const asked = (param ?? '').split(',').filter((k) => groups.some((g) => g.key === k))
  return asked.length ? asked : groups.length ? [groups[0].key] : []
}

/** The same printing scanned several times in a row in one session: maybe the scanner read one card twice. */
export interface RepeatGroup {
  /** the first scan's id */
  key: string
  entries: ScanToAdd[]
}

/** Keep every scan of a repeat, or only the first. */
export type RepeatChoice = 'all' | 'one'

/** Runs of the same printing one right after the other, per session, in scan order. */
export function findRepeats(list: ScanToAdd[]): RepeatGroup[] {
  const out: RepeatGroup[] = []
  let run: ScanToAdd[] = []
  const flush = () => { if (run.length > 1) out.push({ key: String(run[0].photo.id), entries: run }); run = [] }
  for (const e of list) {
    const prev = run[run.length - 1]
    if (prev && e.photo.printingId && prev.photo.printingId === e.photo.printingId && prev.photo.sessionId === e.photo.sessionId) {
      run.push(e)
    } else {
      flush()
      run = [e]
    }
  }
  flush()
  return out
}

/** A basic land in a row is normal (keep all); anything else in a row was most likely read twice (keep one). */
export function defaultRepeatChoice(g: RepeatGroup): RepeatChoice {
  return g.entries[0].anyNumber ? 'all' : 'one'
}

/** The scans to take off the list for these choices: all but the first of each group kept as one. */
export function repeatsToRemove(groups: RepeatGroup[], choice: (g: RepeatGroup) => RepeatChoice): number[] {
  return groups.flatMap((g) => (choice(g) === 'one' ? g.entries.slice(1).map((e) => e.photo.id) : []))
}

/**
 * The cards offered as commander, best first: the ones that can be a commander (legendary creatures and the like),
 * then the rest; one entry per printing; filtered by name when something is typed.
 */
export function commanderChoices(list: ScanToAdd[], typed: string): ScanToAdd[] {
  const q = typed.trim().toLowerCase()
  const seen = new Set<string>()
  const out: ScanToAdd[] = []
  for (const e of list) {
    const id = e.photo.printingId
    if (!id || seen.has(id) || e.problem) continue
    if (q ? !(e.photo.name ?? '').toLowerCase().includes(q) : !e.canBeCommander) continue
    seen.add(id)
    out.push(e)
  }
  return out.sort((a, b) => Number(b.canBeCommander) - Number(a.canBeCommander))
}

/** Whether the scans also become a deck, and which. */
export interface DeckChoice {
  on: boolean
  mode: 'new' | 'existing'
  name: string
  format: string
  deckId: number | null
  /** scan ids on the commander board */
  commanders: number[]
}

export const NO_DECK: DeckChoice = { on: false, mode: 'new', name: '', format: 'commander', deckId: null, commanders: [] }

/** The deck to send with the scans, or undefined for none. */
export function deckTarget(d: DeckChoice): ScanDeckTarget | undefined {
  if (!d.on) return undefined
  if (d.mode === 'existing' && d.deckId != null) return { deckId: d.deckId, commanders: d.commanders }
  return { newName: d.name.trim() || defaultDeckName(), format: d.format, commanders: hasCommander(d.format) ? d.commanders : [] }
}

export function defaultDeckName() {
  return `Scanned deck ${new Date().toLocaleDateString()}`
}
