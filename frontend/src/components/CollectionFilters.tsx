import { useMemo } from 'react'
import type { CollectionEntry } from '../api/types'
import { Button, Segmented } from './ui'
import { activeCount, emptyFilter, type CollectionFilter } from '../lib/collectionFilter'
import { isoDay } from '../lib/format'

interface Props {
  entries: CollectionEntry[]
  filter: CollectionFilter
  onChange: (f: CollectionFilter) => void
}

/**
 * The filters that only apply to cards you own (finish of the copy, when bought, gain). The Cards page shows them
 * under the search filters while "Owned" is on. All state lives in the parent (and the URL).
 */
export default function CollectionFilters({ entries, filter, onChange }: Props) {
  const set = (patch: Partial<CollectionFilter>) => onChange({ ...filter, ...patch })
  const firstBought = useMemo(() => entries.flatMap((e) => e.copies.map((c) => c.acquiredOn)).filter(Boolean).sort()[0] ?? '', [entries])

  return (
    <section className="panel filters" aria-label="Filters for your cards">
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
            {quickRanges().map(([label, [from, to]]) => (
              <button key={label} type="button" className="pick" onClick={() => set({ boughtFrom: from, boughtTo: to })}>{label}</button>
            ))}
          </div>
        </label>

        <div className="field">
          <span>Finish of your copy</span>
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
        <Button variant="ghost" onClick={() => onChange(emptyFilter)}>Clear these</Button>
      )}
    </section>
  )
}

const quickRanges = (): [string, [string, string]][] => [
  ['This year', yearRange(0)], ['Last year', yearRange(1)], ['Last 30 days', lastDays(30)], ['Last 90 days', lastDays(90)],
]

function yearRange(back: number): [string, string] {
  const y = new Date().getFullYear() - back
  return [`${y}-01-01`, `${y}-12-31`]
}
function lastDays(n: number): [string, string] {
  const to = new Date()
  const from = new Date(to.getTime() - n * 86_400_000)
  return [isoDay(from), isoDay(to)]
}
