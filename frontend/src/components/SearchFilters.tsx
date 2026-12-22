import { RARITIES, type SearchFilterValues } from '../lib/searchQuery'
import EuroInput from './EuroInput'
import SyncedInput from './SyncedInput'

/** quick price ranges, in cents */
const PRICES: [string, number | null, number | null][] = [
  ['Under 1 €', null, 100], ['1–10 €', 100, 1000], ['10 €+', 1000, null], ['50 €+', 5000, null],
]

const digitsOnly = (t: string) => t.replace(/\D/g, '').slice(0, 4)

/** The search's filter terms as controls; CardsPage keeps them in the query text (lib/searchQuery). */
export default function SearchFilters({ value, onChange }: { value: SearchFilterValues; onChange: (f: SearchFilterValues) => void }) {
  const set = (patch: Partial<SearchFilterValues>) => onChange({ ...value, ...patch })
  const toggleRarity = (r: string) =>
    set({ rarities: value.rarities.includes(r) ? value.rarities.filter((x) => x !== r) : [...value.rarities, r] })
  const year = new Date().getFullYear()
  const years = [['This year', `${year}`, `${year}`], ['Last 2 years', `${year - 1}`, `${year}`], ['Before 2003', '', '2002']]

  return (
    <section className="panel filters">
      <div className="filter-grid">
        <div className="field">
          <span>Value each (€)</span>
          <div className="range">
            <EuroInput value={value.minPrice} onChange={(v) => set({ minPrice: v })} placeholder="min" />
            <span className="muted">–</span>
            <EuroInput value={value.maxPrice} onChange={(v) => set({ maxPrice: v })} placeholder="max" />
          </div>
          <div className="quick">
            {PRICES.map(([label, minPrice, maxPrice]) => (
              <button key={label} type="button" className="pick" onClick={() => set({ minPrice, maxPrice })}>{label}</button>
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
            {years.map(([label, fromYear, toYear]) => (
              <button key={label} type="button" className="pick" onClick={() => set({ fromYear, toYear })}>{label}</button>
            ))}
          </div>
        </div>

        <div className="field">
          <span>Rarity</span>
          <div className="quick">
            {RARITIES.map((r) => (
              <button key={r} type="button" className={`pick ${value.rarities.includes(r) ? 'on' : ''}`}
                      onClick={() => toggleRarity(r)}>{r}</button>
            ))}
          </div>
        </div>
      </div>
    </section>
  )
}
