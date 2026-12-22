import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { api } from '../../api/client'
import type { CardSummary, CollectionItem, PricePoint } from '../../api/types'
import { date, money, pctChange } from '../../lib/format'
import Change from '../Change'
import { Loading } from '../Loading'
import PriceChart from '../PriceChart'
import { Panel, Segmented } from '../ui'

type Field = 'trend' | 'low' | 'avg7' | 'avg30'
type Finish = 'normal' | 'foil'

const RANGES = [[30, '30d'], [90, '90d'], [365, '1y'], [0, 'All']] as const

/**
 * Cardmarket's prices for one finish, as one tool in one box: on the left you pick the finish and which price, on the
 * right is that price over time. The change above the chart is always the drawn line's, over the drawn range.
 */
export default function PricesPanel({ listing: l, foil, finishes, onFoil, owned, phone }: {
  /** the Cardmarket listing that sells this finish */
  listing: CardSummary
  foil: boolean
  finishes: { normal: boolean; foil: boolean }
  onFoil: (foil: boolean) => void
  owned: CollectionItem[]
  phone: boolean
}) {
  const [days, setDays] = useState<number>(0)
  const [field, setField] = useState<Field>('trend')
  const history = useQuery({ queryKey: ['history', l.idProduct, days], queryFn: () => api.history(l.idProduct, days) })

  const key = (foil ? `${field}Foil` : field) as keyof PricePoint
  const points = (history.data ?? []).map((p) => ({ date: p.date, value: p[key] as number | null, estimated: p.estimated }))
  const priced = points.filter((p) => p.value !== null)
  const first = priced[0], last = priced.at(-1)
  const latest = history.data?.at(-1)

  const paid = owned.filter((o) => o.foil === foil && o.unitPriceCents !== null)
  const avgPaid = paid.length ? Math.round(paid.reduce((s, o) => s + o.unitPriceCents! * o.quantity, 0)
    / paid.reduce((s, o) => s + o.quantity, 0)) : null

  const figures: [Field, string, number | null][] = [
    ['trend', 'Trend', foil ? l.trendFoil : l.trend],
    ['low', 'Low', foil ? l.lowFoil : l.low],
    ['avg7', '7-day avg', foil ? l.avg7Foil : l.avg7],
    ['avg30', '30-day avg', (foil ? latest?.avg30Foil : latest?.avg30) ?? null],
  ]
  return (
    <Panel tone="box" className="prices" id="prices">
      <div className="prices-pick">
        <h2>Prices</h2>
        <Segmented<Finish> label="Finish" value={foil ? 'foil' : 'normal'} onChange={(v) => onFoil(v === 'foil')}
                           options={[['normal', 'Normal'], ['foil', 'Foil']]}
                           disabled={{ ...(!finishes.normal && { normal: 'This printing has no non-foil' }), ...(!finishes.foil && { foil: 'This printing has no foil' }) }} />
        <div className="price-lines" role="group" aria-label="Price line on the chart">
          {figures.map(([f, label, now]) => (
            <button key={f} type="button" className={`price-line ${field === f ? 'on' : ''}`} aria-pressed={field === f} onClick={() => setField(f)}>
              <span>{label}</span>
              <span className="num">{money(now)}</span>
            </button>
          ))}
        </div>
      </div>
      <div className="prices-chart">
        <div className="prices-chart-head">
          <span className="muted small">
            {first && last && first !== last && pctChange(first.value, last.value) !== null
              && <><Change from={first.value} to={last.value} /> since {date(first.date)}</>}
          </span>
          <Segmented<number> label="Range" value={days} onChange={setDays} options={RANGES} />
        </div>
        {history.isLoading ? <Loading what="Loading prices" /> : (
          <PriceChart points={points} color={foil ? 'var(--foil)' : 'var(--accent)'} height={phone ? 200 : 220}
                      reference={avgPaid !== null ? { value: avgPaid, label: `You paid ${money(avgPaid)}` } : null} />
        )}
        <div className="muted small">{foil ? 'Foil' : 'Non-foil'} prices from Cardmarket. Dashed parts are estimated.</div>
      </div>
    </Panel>
  )
}
