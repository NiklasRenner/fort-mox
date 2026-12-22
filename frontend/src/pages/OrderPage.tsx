import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { api } from '../api/client'
import type { OrderStatus } from '../api/types'
import { ErrorBox, Loading } from '../components/Loading'
import { date, money } from '../lib/format'
import { orderStatusLabel } from '../lib/orderStatus'
import { Button, PageHeader, Panel } from '../components/ui'

/** One order: what was in it, where its cards are, and marking it refunded / never received. */
export default function OrderPage() {
  const { id = '' } = useParams()
  const qc = useQueryClient()
  const detail = useQuery({ queryKey: ['order', id], queryFn: () => api.order(id) })
  const [note, setNote] = useState('')
  const mark = useMutation({
    mutationFn: ({ status }: { status: OrderStatus | null }) => api.setOrderStatus(id, status, note),
    onSuccess: (d) => {
      qc.setQueryData(['order', id], d)
      // the collection, card pages, search "owned" and orders list all change
      qc.invalidateQueries({ predicate: (q) => q.queryKey[0] !== 'order' })
    },
  })

  if (detail.isLoading) return <Loading />
  if (detail.error) return <ErrorBox error={detail.error} />
  const { order: o, lines } = detail.data!
  const cards = lines.filter((l) => l.kind === 'SINGLE')
  const other = lines.filter((l) => l.kind !== 'SINGLE')

  return (
    <div className="stack order-page">
      <PageHeader title={`Order ${o.orderId}`} back={{ to: '/settings/orders', label: 'All orders' }}
                  subtitle={<>
                    {date(o.purchasedAt)} · from {o.sellerUsername} <span className="small">({o.sellerCountry})</span> ·
                    imported from <span className="small">{o.sourceFile}</span>
                  </>}
                  actions={<div className="order-total">
                    <div className="big">{money(o.totalCents)}</div>
                    <div className="muted small">{money(o.merchandiseCents)} cards · {money(o.shippingCents + o.feeCents)} shipping and fees</div>
                  </div>} />

      {o.status ? (
        <section className="panel attention marked">
          <div>
            <b>{orderStatusLabel[o.status]}</b>
            {o.statusAt && <span className="muted small"> · marked {date(o.statusAt)}</span>}
            {o.statusNote && <p className="small">{o.statusNote}</p>}
            <p className="muted small">
              The {o.collectionCards} card{o.collectionCards === 1 ? '' : 's'} from this order don't count as part of your
              collection or its value. Nothing is deleted: undo this and they're back as they were.
            </p>
          </div>
          <Button disabled={mark.isPending} onClick={() => mark.mutate({ status: null })}>Undo</Button>
        </section>
      ) : (
        <section className="panel mark-order">
          <div className="muted small">
            Fake cards and got refunded, or it never arrived? Mark the order and its cards leave your collection.
          </div>
          <div className="toolbar">
            <input className="grow" aria-label="Note" value={note} onChange={(e) => setNote(e.target.value)} placeholder="Note (optional), e.g. fake, refunded by Cardmarket" />
            <Button disabled={mark.isPending} onClick={() => mark.mutate({ status: 'REFUNDED' })}>Mark refunded</Button>
            <Button disabled={mark.isPending} onClick={() => mark.mutate({ status: 'NOT_RECEIVED' })}>Mark never received</Button>
          </div>
        </section>
      )}
      {mark.error && <ErrorBox error={mark.error} />}

      <Panel title="Cards" count={cards.reduce((n, l) => n + l.quantity, 0)}>
        <table className="table compact">
          <thead><tr><th>Card</th><th>Set</th><th>Qty</th><th>Finish</th><th>Cond.</th><th>Language</th>
            <th className="num">Paid each</th><th>Collection</th></tr></thead>
          <tbody>
            {cards.map((l) => (
              <tr key={l.id}>
                <td><Link to={`/card/${l.idProduct}`}>{l.name}</Link></td>
                <td className="muted">{l.expansion}</td>
                <td>{l.quantity}</td>
                <td>{l.foil ? 'Foil' : ''}</td>
                <td>{l.condition}</td>
                <td>{l.language}</td>
                <td className="num">{money(l.unitPriceCents)}</td>
                <td className="small">{collectionLabel(l.inCollection, l.collectionStatus, !!o.status)}</td>
              </tr>
            ))}
          </tbody>
        </table>
        {other.length > 0 && (
          <>
            <h3>Other items</h3>
            <ul className="lines">
              {other.map((l) => <li key={l.id}><span>{l.quantity}×</span><span>{l.name}</span><span className="num">{money(l.unitPriceCents)}</span></li>)}
            </ul>
          </>
        )}
      </Panel>
    </div>
  )
}

function collectionLabel(inCollection: number, status: string | null, marked: boolean) {
  if (inCollection > 0) return marked ? <span className="muted">set aside</span> : <span className="up">in collection</span>
  if (status === 'DECLINED') return <span className="muted">not added</span>
  if (status === 'ADDED') return <span className="muted">removed later</span>
  return <span className="muted">not decided</span>
}
