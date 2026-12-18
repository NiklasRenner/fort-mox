import { useQuery } from '@tanstack/react-query'
import { useMemo, useRef, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { Badge, Button, ButtonLink, Panel, Segmented } from '../components/ui'
import { api } from '../api/client'
import type { CollectionEntry } from '../api/types'
import CardTile from '../components/CardTile'
import CollectionFilters from '../components/CollectionFilters'
import SyncedInput from '../components/SyncedInput'
import { ErrorBox, Loading } from '../components/Loading'
import PriceChart from '../components/PriceChart'
import Stat from '../components/Stat'
import { activeCount, applyFilter, filterFromParams, filterToParams, gain, totals, type CollectionFilter } from '../lib/collectionFilter'
import { date, money, moneyDelta, pct, pctChange, trendClass } from '../lib/format'

type Sort = 'value' | 'gain' | 'gainPct' | 'change' | 'name' | 'set'
type View = 'grid' | 'table'
const VIEW_KEY = 'fortmox.collection.view'

const sorters: Record<Sort, (a: CollectionEntry, b: CollectionEntry) => number> = {
  value: (a, b) => (b.valueCents ?? 0) - (a.valueCents ?? 0),
  gain: (a, b) => gain(b) - gain(a),
  gainPct: (a, b) => (gainPct(b) ?? -Infinity) - (gainPct(a) ?? -Infinity),
  change: (a, b) => (monthPct(b) ?? -Infinity) - (monthPct(a) ?? -Infinity),
  name: (a, b) => a.card.name.localeCompare(b.card.name),
  set: (a, b) => (a.card.setName ?? '').localeCompare(b.card.setName ?? '') || a.card.name.localeCompare(b.card.name),
}

function gainPct(e: CollectionEntry) {
  if (e.unitValueCents === null || e.pricedQuantity === 0 || e.paidCents === 0) return null
  return pctChange(e.paidCents, e.unitValueCents * e.pricedQuantity)
}
function monthPct(e: CollectionEntry) {
  return pctChange(e.unitValuePrevCents, e.unitValueCents)
}

export default function CollectionPage() {
  const summary = useQuery({ queryKey: ['collection', 'summary'], queryFn: api.collectionSummary })
  const entries = useQuery({ queryKey: ['collection', 'entries'], queryFn: api.collection })
  const history = useQuery({ queryKey: ['collection', 'history'], queryFn: api.valueHistory })
  const [params, setParams] = useSearchParams()
  const filter = useMemo(() => filterFromParams(params), [params])
  const paramsRef = useRef(params)
  paramsRef.current = params
  const setFilter = (f: CollectionFilter) => setParams((prev) => filterToParams(f, prev), { replace: true })
  const [showFilters, setShowFilters] = useState(() => activeCount(filter) > 0)
  const [sort, setSort] = useState<Sort>('value')
  const navigate = useNavigate()
  // The grid or table choice is remembered between visits.
  const [view, setViewState] = useState<View>(() => (localStorage.getItem(VIEW_KEY) === 'table' ? 'table' : 'grid'))
  const setView = (v: View) => { setViewState(v); localStorage.setItem(VIEW_KEY, v) }

  const shown = useMemo(() => applyFilter(entries.data ?? [], filter).sort(sorters[sort]), [entries.data, filter, sort])
  const sum = useMemo(() => totals(shown), [shown])
  const filtered = filter.text.trim() !== '' || activeCount(filter) > 0

  if (summary.isLoading || entries.isLoading) return <Loading what="Opening the fort" />
  if (summary.error) return <ErrorBox error={summary.error} />
  if (entries.error) return <ErrorBox error={entries.error} />

  const s = summary.data!
  if (s.cards === 0) {
    return (
      <div className="hero-empty">
        <h1>Your fort is empty</h1>
        <p>Drop your Cardmarket order exports and price guides on the Import page under Settings. Everything is de-duplicated, so you
          can throw it all in.</p>
        <ButtonLink to="/settings/import" variant="primary">Import files</ButtonLink>
      </div>
    )
  }

  // Gain only over copies with a known purchase price, so opened or traded cards don't skew it
  const totalGain = s.pricedValueCents - s.paidCents
  const monthDelta = s.valueCents - s.valuePrevCents

  return (
    <div className="stack">
      {/* The tab already says Collection, so the page leads with its value instead of a title. */}
      <header className="page-head value-head">
        <h1 className="sr-only">Collection</h1>
        <div className="stat-label">Collection value</div>
        <div className="value-row">
          <span className="value-big">{money(s.valueCents)}</span>
          <span className="muted small">{s.cards} cards · {s.uniquePrintings} printings · prices of {date(s.priceDate)}</span>
        </div>
      </header>
      <section className="stats three">
        <Stat label="Paid" value={money(s.paidCents)} sub="for cards with a known price" />
        <Stat label="Gain since bought" value={moneyDelta(totalGain)} tone={trendClass(totalGain)}
              sub={pct(pctChange(s.paidCents, s.pricedValueCents))} />
        <Stat label={`Since ${date(s.previousPriceDate)}`} value={moneyDelta(monthDelta)} tone={trendClass(monthDelta)}
              sub={pct(pctChange(s.valuePrevCents, s.valueCents))} />
      </section>

      {history.data && history.data.length > 1 && (
        <Panel title="Value over time" actions={<span className="muted small">Dashed = days without a price guide, estimated</span>}>
          <PriceChart points={history.data.map((p) => ({ date: p.date, value: p.valueCents, estimated: p.estimated }))}
                      height={220} />
        </Panel>
      )}

      <section className="toolbar">
        <SyncedInput type="search" className="grow" value={filter.text} delayMs={150}
                     onCommit={(text) => setFilter({ ...filterFromParams(paramsRef.current), text })}
                     placeholder="Filter by name or set" aria-label="Filter by name or set" />
        <Button active={showFilters || activeCount(filter) > 0} onClick={() => setShowFilters(!showFilters)} aria-expanded={showFilters}>
          Filters{activeCount(filter) > 0 && <span className="count">{activeCount(filter)}</span>}
        </Button>
        <select value={sort} onChange={(e) => setSort(e.target.value as Sort)} aria-label="Sort">
          <option value="value">Most valuable</option>
          <option value="gain">Biggest gain (€)</option>
          <option value="gainPct">Biggest gain (%)</option>
          <option value="change">Moving this month</option>
          <option value="name">Name</option>
          <option value="set">Set</option>
        </select>
        <Segmented label="View" value={view} onChange={setView} options={[['grid', 'Grid'], ['table', 'Table']]} />
      </section>

      {showFilters && <CollectionFilters entries={entries.data!} filter={filter} onChange={setFilter} />}

      <div className="totals small">
        <span>{shown.length} of {entries.data!.length} printings · {sum.cards} cards</span>
        {filtered && shown.length > 0 && (
          <>
            <span>Value <b>{money(sum.valueCents)}</b></span>
            <span>Paid <b>{money(sum.paidCents)}</b></span>
            <span className={trendClass(sum.gainCents)}>
              {moneyDelta(sum.gainCents)} {sum.paidCents > 0 && `(${pct(pctChange(sum.paidCents, sum.paidCents + sum.gainCents))})`}
            </span>
          </>
        )}
      </div>
      {shown.length === 0 && <p className="empty">No cards match these filters.</p>}

      {view === 'grid' ? (
        <div className="grid">
          {shown.map((e) => (
            <CardTile key={`${e.card.idProduct}-${e.foil}`} card={e.card} foil={e.foil} quantity={e.quantity}
                      price={e.unitValueCents}
                      footer={e.pricedQuantity > 0 && e.unitValueCents !== null ? (
                        <div className={`tile-gain ${trendClass(gain(e))}`}>
                          paid {money(Math.round(e.paidCents / e.pricedQuantity))} · {moneyDelta(gain(e))}
                        </div>
                      ) : null} />
          ))}
        </div>
      ) : (
        <div className="table-box table-scroll">
          <table className="table hoverable data">
            <thead>
              <tr><th>Card</th><th>Set</th><th className="num">Qty</th><th className="num">Each</th>
                <th className="num">Value</th><th className="num">Paid</th><th className="num">Gain</th><th className="num">Month</th></tr>
            </thead>
            <tbody>
              {shown.map((e) => (
                <tr key={`${e.card.idProduct}-${e.foil}`} className="clickable" onClick={() => navigate(`/card/${e.card.idProduct}`)}>
                  <td>
                    <span className="cell-name">
                      <Link to={`/card/${e.card.idProduct}`} onClick={(ev) => ev.stopPropagation()}>{e.card.name}</Link>
                      {e.foil && <Badge tone="foil">Foil</Badge>}
                    </span>
                  </td>
                  <td title={e.card.setName ?? ''}>
                    <span className="set-code">{e.card.setCode?.toUpperCase() ?? '—'}</span>
                    {e.card.collectorNumber && <span className="muted set-code"> #{e.card.collectorNumber}</span>}
                  </td>
                  <td className="num muted">{e.quantity}</td>
                  <td className="num muted">{money(e.unitValueCents)}</td>
                  <td className="num">{money(e.valueCents)}</td>
                  <td className="num muted">{e.pricedQuantity ? money(e.paidCents) : '–'}</td>
                  <td className={`num ${trendClass(gain(e))}`}>{e.pricedQuantity ? moneyDelta(gain(e)) : '–'}</td>
                  <td className={`num ${trendClass(monthPct(e))}`}>{pct(monthPct(e))}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}
