import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useMemo, useState } from 'react'
import { Link, useParams } from 'react-router'
import { api } from '../api/client'
import type { CardDetail, CardSummary, OrderLine, PricePoint } from '../api/types'
import CardImage from '../components/CardImage'
import FlipCard from '../components/FlipCard'
import Change from '../components/Change'
import { orderStatusLabel } from '../lib/orderStatus'
import { ErrorBox, Loading } from '../components/Loading'
import ManaCost, { RulesText } from '../components/ManaCost'
import PriceChart from '../components/PriceChart'
import { linkMethodInfo } from '../lib/linkMethod'
import { finishesOf, finishLabel, listingFor, samePrinting, treatmentName } from '../lib/listings'
import { date, money, moneyDelta, trendClass } from '../lib/format'
import { copyValue, pricedFoilOnly } from '../lib/value'
import { Badge, Button, Panel, Segmented } from '../components/ui'

const RANGES = [
  { label: '30d', days: 30 },
  { label: '90d', days: 90 },
  { label: '1y', days: 365 },
  { label: 'All', days: 0 },
]

type Field = 'trend' | 'low' | 'avg7' | 'avg30'

export default function CardPage() {
  const id = Number(useParams().id)
  const detail = useQuery({ queryKey: ['card', id], queryFn: () => api.card(id) })
  const [days, setDays] = useState(0)
  const [foil, setFoil] = useState<boolean | null>(null)
  const [field, setField] = useState<Field>('trend')
  const [picking, setPicking] = useState(false)

  const data = detail.data
  // Default the chart to foil when that's what you own.
  const ownsFoilOnly = !!data && data.owned.length > 0 && data.owned.every((o) => o.foil)
  const showFoil = foil ?? (ownsFoilOnly || (!!data && pricedFoilOnly(data.card)))
  // When Cardmarket splits this printing by finish, each finish is priced (and charted) by its own listing
  const plain = data ? listingFor(data.card, data.listings, false) : undefined
  const foiled = data ? listingFor(data.card, data.listings, true) : undefined
  const historyId = (showFoil ? foiled : plain)?.idProduct ?? id
  const history = useQuery({ queryKey: ['history', historyId, days], queryFn: () => api.history(historyId, days) })

  if (detail.isLoading) return <Loading what="Fetching card" />
  if (detail.error) return <ErrorBox error={detail.error} />
  const { card, details, listings, printings, owned } = data!

  const key = (showFoil ? `${field}Foil` : field) as keyof PricePoint
  const points = (history.data ?? []).map((p) => ({ date: p.date, value: p[key] as number | null, estimated: p.estimated }))

  const ownedCopies = owned.filter((o) => o.foil === showFoil)
  const paid = ownedCopies.filter((o) => o.unitPriceCents !== null)
  const avgPaid = paid.length ? Math.round(paid.reduce((s, o) => s + o.unitPriceCents! * o.quantity, 0)
    / paid.reduce((s, o) => s + o.quantity, 0)) : null


  return (
    <div className="stack">
    {/* The sticky card image is limited to this grid, so it can never slide over the printings below. */}
    <div className="card-page">
      <aside className="card-visual">
        {(details.imageBack || (details.cardBack && card.imageNormal))
          ? <FlipCard card={card} front={details.imageLarge ?? card.imageNormal}
                      back={(details.imageBack ?? details.cardBack)!} foil={showFoil} doubleFaced={!!details.imageBack} />
          : <CardImage card={card} src={details.imageLarge ?? card.imageNormal} className="large" foil={showFoil} />}
        <div className="links">
          {details.scryfallUri && <a href={details.scryfallUri} target="_blank" rel="noreferrer">Scryfall ↗</a>}
          {/* Built from our own Cardmarket product id: Scryfall's link carries their referral tags, and for a
              variant printing it points at a different product. */}
          <a href={cardmarketProduct(card.idProduct)} target="_blank" rel="noreferrer">Cardmarket ↗</a>
          <a href={cardmarketSearch(card.name)} target="_blank" rel="noreferrer">Search Cardmarket ↗</a>
        </div>
        <IdentityNote card={card} picking={picking} onPick={() => setPicking(!picking)} />
      </aside>

      <section className="card-info">
        <div className="title-row">
          <h1>{card.name}</h1>
          <ManaCost cost={details.manaCost} size={20} />
        </div>
        <div className="meta">
          {card.setName ?? 'Unknown set'}
          {card.collectorNumber && <> · #{card.collectorNumber}</>}
          {card.rarity && <> · <span className={`rarity ${card.rarity.toLowerCase()}`}>{card.rarity}</span></>}
          {card.releasedAt && <> · {card.releasedAt.slice(0, 4)}</>}
        </div>
        {foiled && treatmentName(foiled) && (
          <div className="treatment" title="Scryfall lists this printing's foil as a special treatment">
            <span className="treatment-mark" aria-hidden>✦</span> Special treatment: <strong>{treatmentName(foiled)}</strong>
          </div>
        )}
        {details.typeLine && <div className="type-line">{details.typeLine}</div>}
        {details.oracleText && <div className="oracle"><RulesText text={details.oracleText} /></div>}
        {details.flavorText && <div className="flavor">{details.flavorText}</div>}
        {details.artist && <div className="muted small">Illustrated by {details.artist}</div>}

        <Panel title="Prices" className="prices">
          <div className="price-boxes">
            <PriceBox label="Trend" now={plain!.trend} prev={plain!.trendPrev} active={!showFoil} onClick={() => setFoil(false)} />
            <PriceBox label="Foil trend" now={foiled!.trendFoil} prev={foiled!.trendFoilPrev} active={showFoil} onClick={() => setFoil(true)} />
            <PriceBox label={showFoil ? 'Foil low' : 'Low'} now={showFoil ? foiled!.lowFoil : plain!.low} />
            <PriceBox label={showFoil ? 'Foil 7-day avg' : '7-day avg'} now={showFoil ? foiled!.avg7Foil : plain!.avg7} />
          </div>
          <div className="toolbar spread">
            <Segmented label="Price" value={field} onChange={setField}
                       options={[['trend', 'Trend'], ['low', 'Low'], ['avg7', '7d avg'], ['avg30', '30d avg']]} />
            <Segmented label="Range" value={days} onChange={setDays} options={RANGES.map((r) => [r.days, r.label] as const)} />
          </div>
          {history.isLoading ? <Loading what="Loading prices" /> : (
            <PriceChart points={points} color={showFoil ? 'var(--foil)' : 'var(--gold)'}
                        reference={avgPaid !== null ? { value: avgPaid, label: `You paid ${money(avgPaid)}` } : null} />
          )}
          <div className="muted small">{showFoil ? 'Foil' : 'Non-foil'} prices from Cardmarket. Dashed segments are estimated between snapshots.</div>
        </Panel>

        {listings.length > 1 && <ListingsPanel card={card} listings={listings} />}

        <CopiesPanel detail={detail.data!} />
      </section>
    </div>

      {picking && <PrintingPicker card={card} onDone={() => setPicking(false)} />}

      {printings.length > 1 && (
        <section className="printings">
          <h2>Other printings <span className="muted">({printings.length})</span></h2>
          <div className="strip">
            {printings.map((p) => (
              <Link key={p.idProduct} to={`/card/${p.idProduct}`} className={`mini ${samePrinting(p, card) ? 'current' : ''}`}>
                <CardImage card={p} />
                <div className="mini-set" title={p.setName ?? ''}>{p.setName}</div>
                <div className="mini-price">{money(copyValue(p, false))}</div>
              </Link>
            ))}
          </div>
        </section>
      )}
    </div>
  )
}

/** Cardmarket sells this one printing as several listings, one per finish. */
function ListingsPanel({ card, listings }: { card: CardSummary; listings: CardSummary[] }) {
  return (
    <Panel title="Cardmarket listings" count={listings.length}>
      <p className="muted small panel-intro">Cardmarket sells this printing as separate listings, one per finish. Prices above use the right one for each finish.</p>
      <table className="table compact">
        <thead><tr><th>Finish</th><th className="num">Trend</th><th className="num">Low</th><th></th></tr></thead>
        <tbody>
          {listings.map((l) => {
            const foil = (l.finish !== null && l.finish !== 'nonfoil') || pricedFoilOnly(l)
            return (
              <tr key={l.idProduct}>
                <td>{l.finish ? finishLabel[l.finish] ?? l.finish : 'All finishes'}</td>
                <td className="num">{money(foil ? l.trendFoil : l.trend)}</td>
                <td className="num">{money(foil ? l.lowFoil : l.low)}</td>
                <td>
                  {l.idProduct === card.idProduct ? <span className="muted">Viewing</span> : <Link to={`/card/${l.idProduct}`}>View</Link>}
                  {' · '}<a href={cardmarketProduct(l.idProduct)} target="_blank" rel="noreferrer">Cardmarket ↗</a>
                </td>
              </tr>
            )
          })}
        </tbody>
      </table>
    </Panel>
  )
}

function PriceBox({ label, now, prev, active, onClick }: {
  label: string; now: number | null; prev?: number | null; active?: boolean; onClick?: () => void
}) {
  const Tag = onClick ? 'button' : 'div'
  return (
    <Tag className={`price-box ${active ? 'active' : ''} ${onClick ? 'clickable' : ''}`} onClick={onClick}>
      <div className="pb-label">{label}</div>
      <div className="pb-value">{money(now)}</div>
      {prev !== undefined && <Change from={prev} to={now} />}
    </Tag>
  )
}

/** Today's price of a copy, coloured by the gain or loss against what you paid. */
function NowCell({ now, paid }: { now: number | null; paid: number | null }) {
  const delta = now !== null && paid !== null ? now - paid : null
  return (
    <td className={`num ${trendClass(delta)}`}>
      {money(now)}{delta !== null && <span className="small"> ({moneyDelta(delta)})</span>}
    </td>
  )
}

function whyNotOwned(p: OrderLine) {
  if (p.orderStatus) return orderStatusLabel[p.orderStatus]
  if (p.collectionStatus === 'DECLINED') return 'Not added'
  if (p.collectionStatus === 'ADDED') return 'Removed'
  return 'Not decided'
}

/** Cardmarket's condition grades, best first. */
const CONDITIONS = ['MT', 'NM', 'EX', 'GD', 'LP', 'PL', 'PO']

const today = () => {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

/**
 * Your copies of this card in one table: what you own now (with today's value and a link to the order it came from),
 * order lines for it that aren't in the collection, and one more row in the same columns for adding a copy by hand
 * (inputs where the rows above show values).
 */
function CopiesPanel({ detail }: { detail: CardDetail }) {
  const qc = useQueryClient()
  const { card, owned, purchases, details } = detail
  const finishes = finishesOf(card, details.finishes)
  const [qty, setQty] = useState(1)
  const [foil, setFoil] = useState(!finishes.normal)
  const [condition, setCondition] = useState('NM')
  const [acquiredOn, setAcquiredOn] = useState(today)
  const [price, setPrice] = useState('')

  const refresh = () => {
    qc.invalidateQueries({ queryKey: ['card', card.idProduct] })
    qc.invalidateQueries({ queryKey: ['collection'] })
  }
  const add = useMutation({
    mutationFn: () => api.addItem({
      idProduct: card.idProduct, quantity: qty, foil, condition, acquiredOn: acquiredOn || undefined,
      unitPriceCents: price ? Math.round(parseFloat(price.replace(',', '.')) * 100) : null,
    }),
    onSuccess: () => { setPrice(''); setQty(1); refresh() },
  })
  const remove = useMutation({ mutationFn: (id: number) => api.deleteItem(id), onSuccess: refresh })
  const change = useMutation({
    mutationFn: (p: { id: number; quantity: number; condition: string | null; note: string | null }) =>
      api.updateItem(p.id, p),
    onSuccess: refresh,
  })

  const total = useMemo(() => owned.reduce((s, o) => s + o.quantity, 0), [owned])
  // Order lines for this card with no copy in the collection (refunded, never added, or removed later)
  const elsewhere = purchases.filter((p) => !owned.some((o) => o.sourceOrderLine === p.id))

  return (
    <Panel title="Your copies" count={total > 0 ? total : undefined}>
      {/* The add row's inputs live in the table; a form can't wrap a table row, so they join this form by id. */}
      <form id="add-copy" hidden onSubmit={(e) => { e.preventDefault(); add.mutate() }} />
      <div className="table-scroll">
      <table className="table compact copies">
        <thead><tr><th>Qty</th><th>Finish</th><th>Cond.</th><th>Acquired</th><th className="num">Paid each</th>
          <th className="num">Now</th><th /></tr></thead>
        <tbody>
          {owned.map((o) => {
            const line = o.sourceOrderLine !== null ? purchases.find((p) => p.id === o.sourceOrderLine) : undefined
            return (
              <tr key={o.id}>
                <td>
                  <input type="number" min={1} className="qty-input" aria-label="Quantity" defaultValue={o.quantity}
                         onBlur={(e) => {
                           const q = Number(e.target.value)
                           if (q >= 1 && q !== o.quantity) change.mutate({ id: o.id, quantity: q, condition: o.condition, note: o.note })
                         }} />
                </td>
                <td>{o.foil ? 'Foil' : 'Normal'}</td>
                <td>{o.condition ?? '–'}</td>
                <td>{line ? <Link to={`/settings/orders/${line.orderId}`} title="Open the Cardmarket order">{date(o.acquiredOn)} ↗</Link>
                  : <span title={o.sourceOrderLine ? 'From a Cardmarket order' : 'Added by hand'}>{date(o.acquiredOn)}</span>}</td>
                <td className="num">{money(o.unitPriceCents)}</td>
                <NowCell now={copyValue(card, o.foil)} paid={o.unitPriceCents} />
                <td className="actions"><Button className="row-action" onClick={() => remove.mutate(o.id)} title="Remove from collection">Remove</Button></td>
              </tr>
            )
          })}
        </tbody>
        {elsewhere.length > 0 && (
          <tbody className="elsewhere">
            <tr className="group-row"><td colSpan={7}>Bought, but not in your collection</td></tr>
            {elsewhere.map((p) => (
              <tr key={p.id}>
                <td>{p.quantity}</td>
                <td>{p.foil ? 'Foil' : 'Normal'}</td>
                <td>{p.condition ?? '–'}</td>
                <td><Link to={`/settings/orders/${p.orderId}`} title="Open the Cardmarket order">{date(p.purchasedAt)} ↗</Link></td>
                <td className="num">{money(p.unitPriceCents)}</td>
                <NowCell now={copyValue(card, p.foil)} paid={p.unitPriceCents} />
                <td className="actions"><Badge tone={p.orderStatus ? 'accent' : 'neutral'}>{whyNotOwned(p)}</Badge></td>
              </tr>
            ))}
          </tbody>
        )}
        <tfoot>
          <tr className="add-row">
            <td><input form="add-copy" type="number" min={1} value={qty} onChange={(e) => setQty(Number(e.target.value))} className="qty-input" aria-label="Quantity to add" /></td>
            <td>
              <select form="add-copy" value={foil ? 'foil' : 'normal'} onChange={(e) => setFoil(e.target.value === 'foil')} aria-label="Finish">
                {finishes.normal && <option value="normal">Normal</option>}
                {finishes.foil && <option value="foil">Foil</option>}
              </select>
            </td>
            <td>
              <select form="add-copy" value={condition} onChange={(e) => setCondition(e.target.value)} aria-label="Condition">
                {CONDITIONS.map((c) => <option key={c} value={c}>{c}</option>)}
              </select>
            </td>
            <td><input form="add-copy" type="date" value={acquiredOn} max={today()} onChange={(e) => setAcquiredOn(e.target.value)} aria-label="Acquired" /></td>
            <td className="num"><input form="add-copy" className="money-input" value={price} onChange={(e) => setPrice(e.target.value)}
                                       placeholder="€" title="Paid each (optional)" aria-label="Paid each (optional)" inputMode="decimal" /></td>
            <td className="num muted">{money(copyValue(card, foil))}</td>
            <td className="actions"><Button form="add-copy" type="submit" variant="primary" className="row-action" disabled={add.isPending}>Add</Button></td>
          </tr>
        </tfoot>
      </table>
      </div>
      {add.error && <ErrorBox error={add.error} />}
    </Panel>
  )
}

const cardmarketProduct = (id: number) => `https://www.cardmarket.com/en/Magic/Products?idProduct=${id}`
const cardmarketSearch = (name: string) =>
  `https://www.cardmarket.com/en/Magic/Products/Search?searchString=${encodeURIComponent(name)}`

/**
 * Says how we know which card this Cardmarket product is, and lets you correct it. A sure match only gets a quiet
 * "Wrong printing?" link (the reason is in its tooltip); an unsure one keeps a visible note, since the art may be off.
 */
function IdentityNote({ card, picking, onPick }: { card: CardSummary; picking: boolean; onPick: () => void }) {
  const qc = useQueryClient()
  const info = linkMethodInfo[card.linkMethod] ?? linkMethodInfo.NONE
  const unpin = useMutation({
    mutationFn: () => api.unpinLink(card.idProduct),
    onSuccess: () => qc.invalidateQueries(),
  })
  if (card.linkMethod === 'WITHDRAWN') return null
  const why = `${info.label}: ${card.linkNote ?? info.explain}`
  if (card.linkMethod === 'MANUAL') {
    return (
      <div className="identity-quiet" title={why}>
        <span>Printing pinned by you</span>
        <button className="link-btn" onClick={onPick}>{picking ? 'Close picker' : 'Change'}</button>
        <button className="link-btn" disabled={unpin.isPending} onClick={() => unpin.mutate()}>Undo</button>
      </div>
    )
  }
  if (card.linkCertain) {
    return (
      <div className="identity-quiet">
        <button className="link-btn" onClick={onPick} title={why}>{picking ? 'Close picker' : 'Wrong printing?'}</button>
      </div>
    )
  }
  return (
    <div className="identity variant-note small">
      <div><strong>{info.label}.</strong> {card.linkNote ?? info.explain}</div>
      <div className="muted">The art may not be this exact version, so check Cardmarket. Prices and history are for this product.</div>
      <div><Button size="sm" onClick={onPick}>{picking ? 'Close picker' : 'Pick the right printing'}</Button></div>
    </div>
  )
}

function PrintingPicker({ card, onDone }: { card: CardSummary; onDone: () => void }) {
  const qc = useQueryClient()
  const candidates = useQuery({ queryKey: ['candidates', card.idProduct], queryFn: () => api.linkCandidates(card.idProduct) })
  const pin = useMutation({
    mutationFn: (scryfallId: string) => api.pinLink(card.idProduct, scryfallId),
    onSuccess: () => { qc.invalidateQueries(); onDone() },
  })
  return (
    <section className="printings picker">
      <h2>Which printing is this? <span className="muted">Cardmarket calls it “{card.name}” in {card.setName ?? 'an unknown set'}</span></h2>
      <p className="muted small panel-intro">
        Pick the Scryfall printing that matches. Your pick is kept in your backup and wins over the automatic match,
        also after new catalog downloads. The current match is outlined.
      </p>
      {candidates.isLoading ? <Loading what="Finding printings" /> : candidates.error ? <ErrorBox error={candidates.error} /> : (
        candidates.data!.length === 0 ? <p className="muted">Scryfall has no card with this name.</p> : (
          <div className="strip wrap">
            {candidates.data!.map((c) => {
              const current = c.setCode === card.setCode && c.collectorNumber === card.collectorNumber
              return (
                <button key={c.id} className={`mini pick ${current ? 'current' : ''}`} disabled={pin.isPending}
                        onClick={() => pin.mutate(c.id)} title={`${c.setName} #${c.collectorNumber}`}>
                  <CardImage card={{ name: c.name, imageNormal: c.imageNormal, setName: c.setName }} />
                  <div className="mini-set">{c.setName}</div>
                  <div className="mini-price muted">
                    #{c.collectorNumber} · {c.releasedAt?.slice(0, 4)}{c.promo ? ' · promo' : ''}{c.borderColor && c.borderColor !== 'black' ? ` · ${c.borderColor}` : ''}
                  </div>
                </button>
              )
            })}
          </div>
        )
      )}
      {pin.error && <ErrorBox error={pin.error} />}
    </section>
  )
}
