import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router'
import { api } from '../api/client'
import type { Era, Mover } from '../api/types'
import CardImage from '../components/CardImage'
import Change from '../components/Change'
import { ErrorBox, Loading } from '../components/Loading'
import { date, money } from '../lib/format'
import PageArt from '../components/PageArt'
import { PageHeader, Panel, Segmented } from '../components/ui'

const THRESHOLDS = [100, 500, 2000, 5000]

/** Split at 8th Edition (28 Jul 2003), by the set release date of each printing */
const ERAS = [['MODERN', 'Modern era'], ['PRE_MODERN', 'Pre-modern'], ['ALL', 'All']] as const

export default function MarketPage() {
  const [foil, setFoil] = useState(false)
  const [minCents, setMin] = useState(100)
  const [era, setEra] = useState<Era>('MODERN')
  const movers = useQuery({ queryKey: ['movers', foil, minCents, era], queryFn: () => api.movers({ foil, minCents, era, limit: 24 }) })
  const topRiser = movers.data?.risers[0]?.card

  return (
    <div className="stack">
      <PageArt src={topRiser?.imageArtCrop} artist={topRiser?.artist} />
      <PageHeader title="Market movers"
                  subtitle={movers.data?.from ? <>Card value {date(movers.data.from)} → {date(movers.data.to)} (the higher of trend and low, like your collection)</> : 'Biggest value changes over the last week.'}
                  actions={<>
                    <Segmented label="Era" value={era} onChange={setEra} options={ERAS} />
                    <Segmented label="Finish" value={foil ? 'foil' : 'nonfoil'} onChange={(v) => setFoil(v === 'foil')}
                               options={[['nonfoil', 'Non-foil'], ['foil', 'Foil']]} />
                    <select value={minCents} onChange={(e) => setMin(Number(e.target.value))} aria-label="Minimum price">
                      {THRESHOLDS.map((t) => <option key={t} value={t}>Worth at least {money(t)}</option>)}
                    </select>
                  </>} />
      {movers.isLoading && <Loading />}
      {movers.error && <ErrorBox error={movers.error} />}
      {movers.data && movers.data.risers.length === 0 && (
        <p className="empty">Need at least two price guides on different days to show movers.</p>
      )}
      {movers.data && movers.data.risers.length > 0 && (
        <div className="two-col">
          <MoverList title="Rising" items={movers.data.risers} />
          <MoverList title="Falling" items={movers.data.fallers} />
        </div>
      )}
    </div>
  )
}

function MoverList({ title, items }: { title: string; items: Mover[] }) {
  return (
    <Panel title={title}>
      <ol className="movers">
        {items.map((m) => (
          <li key={`${m.card.idProduct}-${m.foil}`}>
            <Link to={`/card/${m.card.idProduct}`}>
              <CardImage card={m.card} src={m.card.imageArtCrop ?? m.card.imageNormal} className="thumb" />
              <div className="mv-name">
                <div>{m.card.name}</div>
                <div className="muted small">{m.card.setName}</div>
              </div>
              <div className="mv-price">
                <div>{money(m.toCents)}</div>
                <div className="muted small">from {money(m.fromCents)}</div>
              </div>
              <Change value={m.changePct} digits={0} />
            </Link>
          </li>
        ))}
      </ol>
    </Panel>
  )
}
