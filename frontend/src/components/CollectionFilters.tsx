import { useEffect, useMemo, useState } from 'react'
import type { CollectionEntry } from '../api/types'
import SyncedInput from './SyncedInput'
import { Button, Segmented } from './ui'
import { activeCount, emptyFilter, type CollectionFilter } from '../lib/collectionFilter'

const RARITY_ORDER = ['common', 'uncommon', 'rare', 'mythic', 'special', 'bonus']

interface Props {
  entries: CollectionEntry[]
  filter: CollectionFilter
  onChange: (f: CollectionFilter) => void
}

/** The "Filters" panel on the collection page. All state lives in the parent (and the URL). */
export default function CollectionFilters({ entries, filter, onChange }: Props) {
  const set = (patch: Partial<CollectionFilter>) => onChange({ ...filter, ...patch })

  const sets = useMemo(() => [...new Set(entries.map((e) => e.card.setName).filter(Boolean) as string[])].sort(), [entries])
  const rarities = useMemo(() => {
    const present = new Set(entries.map((e) => e.card.rarity).filter(Boolean) as string[])
    return [...present].sort((a, b) => rank(a) - rank(b) || a.localeCompare(b))
  }, [entries])
  const firstBought = useMemo(() => entries.flatMap((e) => e.copies.map((c) => c.acquiredOn)).filter(Boolean).sort()[0] ?? '', [entries])

  const toggleRarity = (r: string) =>
    set({ rarities: filter.rarities.includes(r) ? filter.rarities.filter((x) => x !== r) : [...filter.rarities, r] })

  return (
    <section className="panel filters">
      <div className="filter-grid">
        <label className="field">
          <span>Bought between</span>
          <div className="range">
            <input type="date" value={filter.boughtFrom} min={firstBought} max={filter.boughtTo || undefined}
                   onChange={(e) => set({ boughtFrom: e.target.value })} aria-label="Bought from" />
            <span className="muted">–</span>
            <input type="date" value={filter.boughtTo} min={filter.boughtFrom || firstBought}
                   onChange={(e) => set({ boughtTo: e.target.value })} aria-label="Bought to" />
          </div>
          <div className="quick">
            {[['This year', yearRange(0)], ['Last year', yearRange(1)], ['Last 30 days', lastDays(30)], ['Last 90 days', lastDays(90)]].map(
              ([label, [from, to]]) => (
                <button key={label as string} type="button" className="pick"
                        onClick={() => set({ boughtFrom: from as string, boughtTo: to as string })}>{label as string}</button>
              ))}
          </div>
        </label>

        <div className="field">
          <span>Value each (€)</span>
          <div className="range">
            <EuroInput value={filter.minEach} onChange={(v) => set({ minEach: v })} placeholder="min" />
            <span className="muted">–</span>
            <EuroInput value={filter.maxEach} onChange={(v) => set({ maxEach: v })} placeholder="max" />
          </div>
          <div className="quick">
            {[['1 €+', 100], ['5 €+', 500], ['20 €+', 2000], ['50 €+', 5000]].map(([label, min]) => (
              <button key={label} type="button" className="pick" onClick={() => set({ minEach: min as number, maxEach: null })}>{label}</button>
            ))}
          </div>
        </div>

        <label className="field">
          <span>Set</span>
          <SyncedInput list="collection-sets" value={filter.set} delayMs={150} onCommit={(v) => set({ set: v })} placeholder="Any set" />
          <datalist id="collection-sets">{sets.map((s) => <option key={s} value={s} />)}</datalist>
        </label>

        <div className="field">
          <span>Rarity</span>
          <div className="quick">
            {rarities.map((r) => (
              <button key={r} type="button" className={`pick rarity-${r} ${filter.rarities.includes(r) ? 'on' : ''}`}
                      onClick={() => toggleRarity(r)}>{r}</button>
            ))}
          </div>
        </div>

        <div className="field">
          <span>Finish</span>
          <Segmented label="Finish" value={filter.finish} onChange={(v) => set({ finish: v })}
                     options={[['all', 'Any'], ['nonfoil', 'Non-foil'], ['foil', 'Foil']] as const} />
        </div>

        <div className="field">
          <span>Since bought</span>
          <Segmented label="Since bought" value={filter.gain} onChange={(v) => set({ gain: v })}
                     options={[['all', 'Any'], ['up', 'Gained'], ['down', 'Lost']] as const} />
        </div>
      </div>
      {activeCount(filter) > 0 && (
        <Button variant="ghost" onClick={() => onChange({ ...emptyFilter, text: filter.text })}>Clear filters</Button>
      )}
    </section>
  )
}

function rank(r: string) {
  const i = RARITY_ORDER.indexOf(r)
  return i === -1 ? RARITY_ORDER.length : i
}

const iso = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
function yearRange(back: number): [string, string] {
  const y = new Date().getFullYear() - back
  return [`${y}-01-01`, `${y}-12-31`]
}
function lastDays(n: number): [string, string] {
  const to = new Date()
  const from = new Date(to.getTime() - n * 86_400_000)
  return [iso(from), iso(to)]
}

/** A euro amount box that accepts "12,50" or "12.50" and only reports complete numbers (in cents). */
export function EuroInput({ value, onChange, placeholder }: { value: number | null; onChange: (cents: number | null) => void; placeholder: string }) {
  const [text, setText] = useState(value === null ? '' : String(value / 100).replace('.', ','))
  useEffect(() => {
    const parsed = parse(text)
    if (parsed !== value) setText(value === null ? '' : String(value / 100).replace('.', ','))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [value])
  return (
    <input inputMode="decimal" value={text} placeholder={placeholder} aria-label={`Value each ${placeholder}`}
           onChange={(e) => {
             setText(e.target.value)
             const parsed = parse(e.target.value)
             if (parsed !== undefined) onChange(parsed)
           }} />
  )
}

/** null for empty, undefined while the text isn't a number yet. */
function parse(text: string): number | null | undefined {
  const t = text.trim().replace(',', '.')
  if (t === '') return null
  const n = Number(t)
  return isNaN(n) ? undefined : Math.round(n * 100)
}
