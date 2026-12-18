import type { OwnedFilter } from '../api/types'
import { EuroInput } from './CollectionFilters'
import SyncedInput from './SyncedInput'
import { Button, Segmented } from './ui'

const digitsOnly = (t: string) => t.replace(/\D/g, '').slice(0, 4)

export const RARITIES = ['common', 'uncommon', 'rare', 'mythic', 'special', 'bonus']

/** The search page's filters, as they appear in the URL (prices in cents, release as years). */
export interface SearchFilterValues {
  rarities: string[]
  owned: OwnedFilter
  minPrice: number | null
  maxPrice: number | null
  fromYear: string
  toYear: string
}

export function searchFiltersFromParams(p: URLSearchParams): SearchFilterValues {
  const cents = (k: string) => (p.get(k) && !isNaN(Number(p.get(k))) ? Math.round(Number(p.get(k)) * 100) : null)
  return {
    rarities: (p.get('rarity') ?? '').split(',').filter(Boolean),
    owned: (p.get('owned') as OwnedFilter) ?? 'ANY',
    minPrice: cents('min'),
    maxPrice: cents('max'),
    fromYear: p.get('from') ?? '',
    toYear: p.get('to') ?? '',
  }
}

/** URL patch for a changed filter (null removes the key). */
export function searchFiltersToPatch(f: SearchFilterValues): Record<string, string | null> {
  return {
    rarity: f.rarities.join(',') || null,
    owned: f.owned === 'ANY' ? null : f.owned,
    min: f.minPrice === null ? null : String(f.minPrice / 100),
    max: f.maxPrice === null ? null : String(f.maxPrice / 100),
    from: f.fromYear || null,
    to: f.toYear || null,
  }
}

export function activeSearchFilters(f: SearchFilterValues): number {
  return [f.rarities.length > 0, f.owned !== 'ANY', f.minPrice !== null || f.maxPrice !== null, f.fromYear || f.toYear]
    .filter(Boolean).length
}

export default function SearchFilters({ value, onChange }: { value: SearchFilterValues; onChange: (f: SearchFilterValues) => void }) {
  const set = (patch: Partial<SearchFilterValues>) => onChange({ ...value, ...patch })
  const toggleRarity = (r: string) =>
    set({ rarities: value.rarities.includes(r) ? value.rarities.filter((x) => x !== r) : [...value.rarities, r] })
  const year = new Date().getFullYear()

  return (
    <section className="panel filters">
      <div className="filter-grid">
        <div className="field">
          <span>In your collection</span>
          <Segmented label="In your collection" value={value.owned} onChange={(v) => set({ owned: v })}
                     options={[['ANY', 'Any'], ['OWNED', 'Owned'], ['UNOWNED', 'Not owned']] as const} />
        </div>

        <div className="field">
          <span>Price (€)</span>
          <div className="range">
            <EuroInput value={value.minPrice} onChange={(v) => set({ minPrice: v })} placeholder="min" />
            <span className="muted">–</span>
            <EuroInput value={value.maxPrice} onChange={(v) => set({ maxPrice: v })} placeholder="max" />
          </div>
          <div className="quick">
            {[['Under 1 €', null, 100], ['1–10 €', 100, 1000], ['10 €+', 1000, null], ['50 €+', 5000, null]].map(([label, min, max]) => (
              <button key={label as string} type="button" className="pick"
                      onClick={() => set({ minPrice: min as number | null, maxPrice: max as number | null })}>{label as string}</button>
            ))}
          </div>
        </div>

        <div className="field">
          <span>Released</span>
          <div className="range">
            <SyncedInput inputMode="numeric" value={value.fromYear} placeholder="from year" aria-label="Released from year"
                         delayMs={150} clean={digitsOnly} onCommit={(v) => set({ fromYear: v })} />
            <span className="muted">–</span>
            <SyncedInput inputMode="numeric" value={value.toYear} placeholder="to year" aria-label="Released to year"
                         delayMs={150} clean={digitsOnly} onCommit={(v) => set({ toYear: v })} />
          </div>
          <div className="quick">
            {[['This year', year, year], ['Last 2 years', year - 1, year], ['Before 2003', null, 2002]].map(([label, from, to]) => (
              <button key={label as string} type="button" className="pick"
                      onClick={() => set({ fromYear: from ? String(from) : '', toYear: to ? String(to) : '' })}>{label as string}</button>
            ))}
          </div>
        </div>

        <div className="field">
          <span>Rarity</span>
          <div className="quick">
            {RARITIES.map((r) => (
              <button key={r} type="button" className={`pick rarity-${r} ${value.rarities.includes(r) ? 'on' : ''}`}
                      onClick={() => toggleRarity(r)}>{r}</button>
            ))}
          </div>
        </div>
      </div>
      {activeSearchFilters(value) > 0 && (
        <Button variant="ghost"
                onClick={() => onChange({ rarities: [], owned: 'ANY', minPrice: null, maxPrice: null, fromYear: '', toYear: '' })}>
          Clear filters
        </Button>
      )}
    </section>
  )
}
