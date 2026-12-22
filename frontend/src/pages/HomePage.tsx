import { useQuery } from '@tanstack/react-query'
import { useMemo } from 'react'
import { Link } from 'react-router'
import { api } from '../api/client'
import type { CollectionEntry } from '../api/types'
import CardTile from '../components/CardTile'
import { ErrorBox, Loading } from '../components/Loading'
import PageArt from '../components/PageArt'
import PriceChart from '../components/PriceChart'
import Stat from '../components/Stat'
import { ButtonLink, Panel } from '../components/ui'
import { ownedSorters, type CardsSort } from '../lib/cardsView'
import { monthPct } from '../lib/collectionFilter'
import { date, money, moneyDelta, pct, pctChange, trendClass } from '../lib/format'

/** Cards moving less than this (one copy's value) aren't news. */
const MOVER_MIN_CENTS = 100
const SHOWCASE = 6

/**
 * The collection at a glance: its value, what you paid, how it moved, and a few cards worth a look. Every number
 * and panel opens the Cards page sorted to match, where the full list lives.
 */
export default function HomePage() {
  const summary = useQuery({ queryKey: ['collection', 'summary'], queryFn: api.collectionSummary })
  const entries = useQuery({ queryKey: ['collection', 'entries'], queryFn: api.collection })
  const history = useQuery({ queryKey: ['collection', 'history'], queryFn: api.valueHistory })

  const picks = useMemo(() => {
    const all = entries.data ?? []
    const top = (sort: CardsSort, keep: (e: CollectionEntry) => boolean = () => true) =>
      all.filter(keep).sort(ownedSorters[sort]).slice(0, SHOWCASE)
    return {
      // bought, added by hand or scanned: whatever came in last
      recent: top('added'),
      moving: top('change', (e) => (e.unitValueCents ?? 0) >= MOVER_MIN_CENTS && (monthPct(e) ?? 0) > 0),
    }
  }, [entries.data])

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
      <PageArt src={picks.recent[0]?.card.imageArtCrop} artist={picks.recent[0]?.card.artist} />
      {/* Home leads with the collection's value instead of a title. */}
      <header className="page-head value-head">
        <h1 className="sr-only">Home</h1>
        <div className="stat-label">Collection value</div>
        <div className="value-row">
          <span className="value-big">{money(s.valueCents)}</span>
          <span className="muted small">
            <Link to="/cards">{s.cards} cards · {s.uniquePrintings} printings</Link> · prices of {date(s.priceDate)}
          </span>
        </div>
      </header>
      <section className="stats">
        <Link className="stat-link" to="/cards?sort=value">
          <Stat label="Paid" value={money(s.paidCents)} sub="for cards with a known price" />
        </Link>
        <Link className="stat-link" to="/cards?sort=gain">
          <Stat label="Gain since bought" value={moneyDelta(totalGain)} tone={trendClass(totalGain)}
                sub={pct(pctChange(s.paidCents, s.pricedValueCents))} />
        </Link>
        <Link className="stat-link" to="/cards?sort=change">
          <Stat label={`Since ${date(s.previousPriceDate)}`} value={moneyDelta(monthDelta)} tone={trendClass(monthDelta)}
                sub={pct(pctChange(s.valuePrevCents, s.valueCents))} />
        </Link>
      </section>

      {history.data && history.data.length > 1 && (
        <Panel title="Value over time" actions={<span className="muted small">Dashed = days without a price guide, estimated</span>}>
          <PriceChart points={history.data.map((p) => ({ date: p.date, value: p.valueCents, estimated: p.estimated }))}
                      height={220} />
        </Panel>
      )}

      {picks.recent.length > 0 && <Showcase title="Recently added" to="/cards?sort=added" entries={picks.recent} />}
      {picks.moving.length > 0 && <Showcase title="Rising this month" to="/cards?sort=change" entries={picks.moving} />}
    </div>
  )
}

function Showcase({ title, to, entries }: { title: string; to: string; entries: CollectionEntry[] }) {
  return (
    <Panel title={title} actions={<Link to={to} className="small">See all</Link>}>
      <div className="grid">
        {entries.map((e) => (
          <CardTile key={`${e.card.idProduct}-${e.foil}`} card={e.card} foil={e.foil} quantity={e.quantity} />
        ))}
      </div>
    </Panel>
  )
}
