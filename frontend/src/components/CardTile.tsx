import { useState } from 'react'
import { Link } from 'react-router'
import type { CardSummary } from '../api/types'
import { money } from '../lib/format'
import CardImage from './CardImage'
import Change from './Change'
import { linkMethodInfo } from '../lib/linkMethod'
import { tileFoilBadge } from '../lib/listings'
import { copyValue, copyValuePrev } from '../lib/value'
import { FlipFaces } from './FlipCard'
import FlipButton from './FlipButton'

interface Props {
  card: CardSummary
  foil?: boolean
  quantity?: number
  /** Overrides the price shown under the card (e.g. total value of owned copies). */
  price?: number | null
  footer?: React.ReactNode
}

export default function CardTile({ card, foil = false, quantity, price, footer }: Props) {
  // The copy's value and its recent change (lib/value)
  const now = copyValue(card, foil)
  const prev = copyValuePrev(card, foil)
  const info = linkMethodInfo[card.linkMethod] ?? linkMethodInfo.NONE
  const badge = info.badge
  const foilBadge = tileFoilBadge(card, foil)
  const [showBack, setShowBack] = useState(false)
  const turn = (e: React.SyntheticEvent) => { e.preventDefault(); e.stopPropagation(); setShowBack(!showBack) }
  return (
    <Link to={`/card/${card.idProduct}`} className="tile">
      {card.imageBack ? (
        <div className="tile-art">
          <div className="tile-flip">
            <FlipFaces angle={showBack ? 180 : 0}
                       front={<CardImage card={card} foil={foil} />}
                       back={<CardImage card={card} src={card.imageBack} foil={foil} />} />
          </div>
          <FlipButton as="span" showingBack={showBack} onFlip={turn}
                      label={`${card.name}: ${showBack ? 'show front' : 'show back'}`} />
        </div>
      ) : <CardImage card={card} foil={foil} />}
      {quantity !== undefined && quantity > 1 && <span className="qty">×{quantity}</span>}
      {foilBadge && <span className="foil-badge">{foilBadge}</span>}
      {badge && <span className="variant-badge" title={`${info.explain} The price is for this Cardmarket product.`}>{badge}</span>}
      <div className="tile-body">
        <div className="tile-name" title={card.name}>{card.name}</div>
        <div className="tile-set" title={card.setName ?? ''}>{card.setName ?? '—'}</div>
        <div className="tile-price">
          <span>{money(price !== undefined ? price : now)}</span>
          <Change from={prev} to={now} />
        </div>
        {footer}
      </div>
    </Link>
  )
}
