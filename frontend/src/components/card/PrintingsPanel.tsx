import { Link } from 'react-router'
import type { CardSummary } from '../../api/types'
import { money, plural } from '../../lib/format'
import { ownedFirst, printingKey, samePrinting } from '../../lib/listings'
import { copyValue } from '../../lib/value'
import CardImage from '../CardImage'
import { Carousel, Panel } from '../ui'

/**
 * Every printing of the card in one row, the ones you own first. The outlined one is the printing
 * you are looking at; how many you own is under the picture (×2), as on the Cards page.
 */
export default function PrintingsPanel({ card, printings, owned }: {
  card: CardSummary
  printings: CardSummary[]
  /** copies per printing key (lib/listings) */
  owned: Record<string, number>
}) {
  const copies = (p: CardSummary) => owned[printingKey(p)] ?? 0
  const sorted = ownedFirst(printings, owned)
  const mine = sorted.filter((p) => copies(p) > 0).length
  return (
    <Panel title="Printings" count={printings.length} className="card-printings"
           actions={mine > 0 && <span className="muted small">You own {mine === printings.length ? 'all of them' : plural(mine, 'printing')}</span>}>
      <Carousel label="Printings">
        {sorted.map((p) => (
          <Link key={p.idProduct} to={`/card/${p.idProduct}`}
                className={`mini ${samePrinting(p, card) ? 'current' : ''}`}
                title={`${p.setName ?? ''}${p.collectorNumber ? ` #${p.collectorNumber}` : ''}${copies(p) > 0 ? ` · you own ${copies(p)}` : ''}`}>
            <CardImage card={p} />
            <div className="mini-set">{p.setName}</div>
            <div className="mini-price">
              <span>{money(copyValue(p, false))}</span>
              {copies(p) > 0 && <span className="mini-qty">×{copies(p)}</span>}
            </div>
          </Link>
        ))}
      </Carousel>
    </Panel>
  )
}
