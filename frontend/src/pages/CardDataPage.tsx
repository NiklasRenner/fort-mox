import { useQuery } from '@tanstack/react-query'
import { Fragment, useState } from 'react'
import { api } from '../api/client'
import type { CardExpansion, LinkMethod } from '../api/types'
import CardTile from '../components/CardTile'
import { ErrorBox, Loading } from '../components/Loading'
import Stat from '../components/Stat'
import { Badge, Button, PageHeader, Panel, Segmented } from '../components/ui'
import { linkMethodInfo, linkMethodOrder } from '../lib/linkMethod'

/** Certain matches in the text's tints, light to dark; the ones to check in the accent; not found in the loss colour. */
const methodColor: Record<LinkMethod, string> = {
  CARDMARKET_ID: 'rgb(var(--ink) / .85)', MANUAL: 'rgb(var(--ink) / .7)', SAME_NUMBER: 'rgb(var(--ink) / .56)',
  FREED_PRINTING: 'rgb(var(--ink) / .48)', OTHER_LISTING: 'rgb(var(--ink) / .4)', TWIN_SET: 'rgb(var(--ink) / .32)',
  SPECIAL_FOIL: 'rgb(var(--ink) / .24)', WITHDRAWN: 'rgb(var(--ink) / .16)',
  SAME_SET: 'var(--accent)', NAME_ONLY: 'rgb(224 138 74 / .55)', NONE: 'var(--down)',
}

/**
 * Card data health: how every Cardmarket product was tied to a Scryfall card, which Scryfall set each
 * Cardmarket expansion is anchored to, and which of your own cards are not certain.
 */
export default function CardDataPage() {
  const overview = useQuery({ queryKey: ['card-data'], queryFn: api.cardData })
  const mine = useQuery({ queryKey: ['card-data', 'mine'], queryFn: () => api.cardDataProducts() })
  const [open, setOpen] = useState<number | null>(null)
  const [scope, setScope] = useState<'mine' | 'issues' | 'all'>('mine')
  const [limit, setLimit] = useState(60)

  if (overview.isLoading) return <Loading what="Checking card data" />
  if (overview.error) return <ErrorBox error={overview.error} />
  const { methods, expansions } = overview.data!
  const total = methods.reduce((s, m) => s + m.products, 0)
  const owned = methods.reduce((s, m) => s + m.owned, 0)
  const certain = methods.filter((m) => m.certain)
  const ownedCertain = certain.reduce((s, m) => s + m.owned, 0)
  const inScope = expansions.filter((e) => scope === 'all' ? true
    : scope === 'mine' ? e.owned > 0 : e.products > e.exact + e.manual + e.sameNumber)
  const shown = inScope.slice(0, limit)

  return (
    <div className="stack">
      <PageHeader title="Card data" subtitle={<>
        Cardmarket and Scryfall number cards differently. Every Cardmarket expansion is anchored to one Scryfall set,
        and every card records how it was matched, so nothing is a silent guess.
      </>} />

      <section className="stats">
        <Stat label="Your cards, certain" value={`${ownedCertain} / ${owned}`} sub="exact id, same number or printing, or pinned by you" />
        <Stat label="All products, certain" value={`${Math.round(100 * certain.reduce((s, m) => s + m.products, 0) / Math.max(total, 1))}%`}
              sub={`of ${total.toLocaleString()} Magic singles`} />
        <Stat label="Expansions anchored" value={`${expansions.filter((e) => e.anchorSetCode).length} / ${expansions.length}`}
              sub="tied to a Scryfall set" />
      </section>

      <Panel title="How cards were matched">
        <div className="method-bar">
          {linkMethodOrder.map((m) => {
            const c = methods.find((x) => x.method === m)
            return c ? <div key={m} style={{ width: `${(100 * c.products) / total}%`, background: methodColor[m] }} title={linkMethodInfo[m].label} /> : null
          })}
        </div>
        <table className="table compact">
          <thead><tr><th>Method</th><th>What it means</th><th className="num">Products</th><th className="num">Yours</th></tr></thead>
          <tbody>
            {linkMethodOrder.map((m) => {
              const c = methods.find((x) => x.method === m)
              if (!c) return null
              return (
                <tr key={m}>
                  <td><span className="method-dot" style={{ background: methodColor[m] }} />{linkMethodInfo[m].label}</td>
                  <td className="muted small">{linkMethodInfo[m].explain}</td>
                  <td className="num">{c.products.toLocaleString()}</td>
                  <td className="num">{c.owned}</td>
                </tr>
              )
            })}
          </tbody>
        </table>
      </Panel>

      <Panel title="Your cards that aren't certain" count={mine.data?.length}>
        <p className="muted small panel-intro">Open a card and use “Pick the right printing” to settle it. Your picks are kept in your backup.</p>
        {mine.isLoading ? <Loading what="Loading" /> : mine.error ? <ErrorBox error={mine.error} /> :
          mine.data!.length === 0 ? <p className="muted">All of your cards are matched exactly.</p> : (
            <div className="grid">{mine.data!.map((c) => <CardTile key={c.idProduct} card={c} />)}</div>
          )}
      </Panel>

      <Panel title="Expansions" actions={
        <Segmented label="Show" value={scope} onChange={(k) => { setScope(k); setLimit(60) }}
                   options={[['mine', 'You own cards from'], ['issues', 'Not fully exact'], ['all', 'All']]} />
      }>
        <table className="table compact">
          <thead><tr><th>Cardmarket expansion</th><th>Anchored to</th><th className="num">Cards</th><th className="num">Exact</th>
            <th className="num">Variant</th><th className="num">Other printing</th><th className="num">Name only</th>
            <th className="num">Not found</th><th className="num">Yours unsure</th></tr></thead>
          <tbody>
            {shown.map((e) => (
              <Fragment key={e.idExpansion}>
                <tr className="clickable" onClick={() => setOpen(open === e.idExpansion ? null : e.idExpansion)}>
                  <td>{e.name ?? (e.anchorMethod === 'SAME_CARDS' ? `${e.anchorSetName} (other printing)` : <span className="muted">Unnamed #{e.idExpansion} <span className="small">(named once you buy from it)</span></span>)}</td>
                  <td><Anchor e={e} /></td>
                  <td className="num">{e.products}</td>
                  <td className="num">{e.exact + e.manual + e.sameNumber}</td>
                  <td className="num">{e.sameSet || ''}</td>
                  <td className="num">{e.twinSet || ''}</td>
                  <td className="num">{e.nameOnly || ''}</td>
                  <td className="num">{e.none || ''}</td>
                  <td className="num">{e.ownedUncertain ? <Badge tone="accent">{e.ownedUncertain}</Badge> : ''}</td>
                </tr>
                {open === e.idExpansion && <tr><td colSpan={9}><ExpansionCards id={e.idExpansion} /></td></tr>}
              </Fragment>
            ))}
          </tbody>
        </table>
        {inScope.length > shown.length && (
          <Button variant="ghost" className="center" onClick={() => setLimit(limit + 200)}>Show more ({inScope.length - shown.length} left)</Button>
        )}
      </Panel>
    </div>
  )
}

function Anchor({ e }: { e: CardExpansion }) {
  if (!e.anchorSetCode) return <span className="muted">Not anchored</span>
  const how = e.anchorMethod === 'LINKED'
    ? 'Scryfall gives Cardmarket ids for cards in this set'
    : `Same card list as this set (${Math.round((e.coverage ?? 0) * 100)}% of names match): a foreign, alternate-border or reprint edition`
  return (
    <span title={how}>
      {e.anchorSetName} <span className="muted small">{e.anchorSetCode.toUpperCase()}</span>
      {e.anchorMethod === 'SAME_CARDS' && <> <Badge>same cards</Badge></>}
    </span>
  )
}

function ExpansionCards({ id }: { id: number }) {
  const cards = useQuery({ queryKey: ['card-data', 'expansion', id], queryFn: () => api.cardDataProducts(id) })
  if (cards.isLoading) return <Loading what="Loading cards" />
  if (cards.error) return <ErrorBox error={cards.error} />
  if (cards.data!.length === 0) return <p className="muted">Every card here is matched exactly.</p>
  return <div className="grid">{cards.data!.map((c) => <CardTile key={c.idProduct} card={c} />)}</div>
}
