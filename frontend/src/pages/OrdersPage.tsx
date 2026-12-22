import { useQuery } from '@tanstack/react-query'
import { useNavigate } from 'react-router'
import { api } from '../api/client'
import { ErrorBox, Loading } from '../components/Loading'
import { date, money } from '../lib/format'
import { orderStatusLabel } from '../lib/orderStatus'
import { Badge, PageHeader } from '../components/ui'

export default function OrdersPage() {
  const orders = useQuery({ queryKey: ['orders'], queryFn: api.orders })
  const navigate = useNavigate()

  if (orders.isLoading) return <Loading />
  if (orders.error) return <ErrorBox error={orders.error} />
  const list = orders.data!
  // Refunded orders cost nothing in the end; never-received ones did (unless refunded too, then mark them refunded).
  const counted = list.filter((o) => o.status !== 'REFUNDED')
  const total = counted.reduce((s, o) => s + o.totalCents, 0)
  const shipping = counted.reduce((s, o) => s + o.shippingCents + o.feeCents, 0)
  const marked = list.filter((o) => o.status)

  return (
    <div className="stack">
      <PageHeader title="Orders" subtitle={<>
        {list.length} orders · {money(total)} spent, of which {money(shipping)} shipping and fees
        {marked.length > 0 && <> · {marked.length} marked refunded or never received</>}
      </>} />
      <section className="panel flush table-scroll">
      <table className="table hoverable">
        <thead><tr><th>Date</th><th>Seller</th><th className="num">Articles</th><th className="num">Cards</th>
          <th className="num">Shipping</th><th className="num">Total</th><th>Imported from</th></tr></thead>
        <tbody>
          {list.map((o) => (
            <tr key={o.orderId} className={`clickable ${o.status ? 'struck' : ''}`} onClick={() => navigate(`/settings/orders/${o.orderId}`)}>
              <td className="nowrap">{date(o.purchasedAt)}</td>
              <td>
                {o.sellerUsername} <span className="muted small">{o.sellerCountry}</span>
                {o.status && <> <Badge tone="accent">{orderStatusLabel[o.status]}</Badge></>}
              </td>
              <td className="num">{o.articleCount}</td>
              <td className="num">{money(o.merchandiseCents)}</td>
              <td className="num">{money(o.shippingCents + o.feeCents)}</td>
              <td className="num">{money(o.totalCents)}</td>
              <td className="muted small clip"><span className="cell-clip" title={o.sourceFile}>{o.sourceFile}</span></td>
            </tr>
          ))}
        </tbody>
      </table>
      </section>
    </div>
  )
}
