import { Link } from 'react-router'
import type { CardSummary } from '../../api/types'
import { Panel } from '../ui'
import { money } from '../../lib/format'
import { cardmarketProduct, finishLabel } from '../../lib/listings'
import { pricedFoilOnly } from '../../lib/value'

/** Cardmarket sells this one printing as several listings, one per finish. */
export default function ListingsPanel({ card, listings }: { card: CardSummary; listings: CardSummary[] }) {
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
