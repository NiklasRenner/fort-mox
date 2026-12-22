import type { CardDetail, CardSummary } from '../../api/types'
import { BoltIcon } from '../icons'
import { money } from '../../lib/format'
import { formatRows, legalityLabel, playable, type Legality } from '../../lib/formats'
import { cardmarketProduct, printingKey } from '../../lib/listings'
import { copyValue } from '../../lib/value'

const legalityClass: Record<Legality, string> = {
  legal: 'legal', restricted: 'restricted', banned: 'banned', notLegal: 'not-legal', gameChanger: 'game-changer',
  commanderBan: 'restricted', companionBan: 'restricted',
}

/**
 * The box next to the card text: only what the rest of the page doesn't already say. Formats and their legality,
 * short price and collection lines that jump down to the full panels, and links out. On a phone it keeps only the
 * formats the card is legal in and the links, since the panels are a short scroll away.
 */
export default function CardFacts({ detail, plain, foiled, finishes, compact, ownedPrintings }: {
  detail: CardDetail; plain: CardSummary; foiled: CardSummary; finishes: { normal: boolean; foil: boolean }
  compact: boolean; ownedPrintings: Record<string, number>
}) {
  const { card, details, owned } = detail
  const rows = formatRows(details.legalities, details.gameChanger === 1, card.name)
  const links = (
    <div className="facts-block facts-line">
      <span>View on</span>
      <span className="links">
        {details.scryfallUri && <a href={details.scryfallUri} target="_blank" rel="noreferrer">Scryfall ↗</a>}
        {/* Built from our own Cardmarket product id: Scryfall's link carries their referral tags, and for a
            variant printing it points at a different product. */}
        <a href={cardmarketProduct(card.idProduct)} target="_blank" rel="noreferrer">Cardmarket ↗</a>
      </span>
    </div>
  )

  if (compact) {
    const legal = rows.filter((r) => playable(r.legality))
    return (
      <aside className="card-facts compact">
        {rows.length > 0 && (
          <div className="legal-in">
            <span className="muted small">{legal.length ? 'Legal in' : 'Not legal in any format we track'}</span>
            {legal.map((r) => (
              <span key={r.format} className={`format-chip ${legalityClass[r.legality]}`}
                    title={r.legality === 'gameChanger' ? 'Legal, on the Commander game changer list' : legalityLabel[r.legality]}>
                {r.legality === 'gameChanger' && <BoltIcon />}{r.label}{r.legality === 'restricted' && ' (restricted)'}
                {r.legality === 'commanderBan' && ' (banned commander)'}
                {r.legality === 'companionBan' && ' (banned companion)'}
              </span>
            ))}
          </div>
        )}
        {links}
      </aside>
    )
  }

  const here = ownedPrintings[printingKey(card)] ?? owned.reduce((s, o) => s + o.quantity, 0)
  const elsewhere = Object.entries(ownedPrintings).filter(([k]) => k !== printingKey(card))
  const elsewhereCopies = elsewhere.reduce((s, [, n]) => s + n, 0)
  const normalHere = owned.filter((o) => !o.foil).reduce((s, o) => s + o.quantity, 0)
  const foilHere = owned.filter((o) => o.foil).reduce((s, o) => s + o.quantity, 0)
  const split = normalHere + foilHere === here && here > 0
    ? [normalHere && `${normalHere} normal`, foilHere && `${foilHere} foil`].filter(Boolean).join(', ') : null

  return (
    <aside className="card-facts">
      {rows.length > 0 && (
        <table className="formats">
          <caption className="facts-head">Formats</caption>
          <tbody>
            {rows.map((r) => (
              <tr key={r.format}>
                <th scope="row">{r.label}</th>
                <td className={legalityClass[r.legality]}
                    title={r.legality === 'gameChanger' ? 'Legal, and on the Commander game changer list'
                      : r.legality === 'commanderBan' ? 'Legal in the deck, but not as your commander'
                      : r.legality === 'companionBan' ? 'Legal in the deck and as commander, but not as your companion' : undefined}>
                  {r.legality === 'gameChanger' && <BoltIcon />} {legalityLabel[r.legality]}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      <div className="facts-block">
        <div className="facts-head"><span>Price</span><a href="#prices" className="jump">Prices ↓</a></div>
        {finishes.normal && <div className="facts-line"><span>Normal</span><span className="num">{money(copyValue(plain, false))}</span></div>}
        {finishes.foil && <div className="facts-line"><span>Foil</span><span className="num foil-text">{money(copyValue(foiled, true))}</span></div>}
      </div>
      <div className="facts-block">
        <div className="facts-head"><span>Your collection</span><a href="#copies" className="jump">Copies ↓</a></div>
        {here === 0 && elsewhereCopies === 0
          ? <div className="facts-line muted">Not in your collection</div>
          : <>
              <div className="facts-line"><span>This printing</span><span className="num">{here > 0 ? (split ?? here) : <span className="muted">none</span>}</span></div>
              {elsewhereCopies > 0 && (
                <div className="facts-line other"><span>Other printings</span>
                  <span className="num">{elsewhereCopies} {elsewhereCopies === 1 ? 'copy' : 'copies'}{elsewhere.length > 1 && ` in ${elsewhere.length}`}</span></div>
              )}
            </>}
      </div>
      {links}
    </aside>
  )
}
