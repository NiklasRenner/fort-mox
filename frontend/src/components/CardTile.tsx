import { useState } from 'react'
import { Link } from 'react-router'
import type { CardSummary } from '../api/types'
import { money } from '../lib/format'
import CardImage from './CardImage'
import Change from './Change'
import { linkMethodInfo } from '../lib/linkMethod'
import { finishLabel, tileFoilBadge } from '../lib/listings'
import { copyValue, copyValuePrev } from '../lib/value'
import { FlipFaces } from './FlipCard'
import FlipButton from './FlipButton'
import FoilMark from './FoilMark'

interface Props {
  card: CardSummary
  foil?: boolean
  quantity?: number
  /** In catalogue results: copies you own of this printing (or card), shown as a marker when more than 0. */
  owned?: number
}

export default function CardTile({ card, foil = false, quantity, owned }: Props) {
  // The copy's value and its recent change (lib/value)
  const now = copyValue(card, foil)
  const prev = copyValuePrev(card, foil)
  const info = linkMethodInfo[card.linkMethod] ?? linkMethodInfo.NONE
  const badge = info.badge
  const foilBadge = tileFoilBadge(card, foil)
  const etched = card.finish === 'etched'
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
      {/* everything about the copy goes under the picture, so the card itself stays readable */}
      <div className="tile-body">
        <div className="tile-head">
          <span className="tile-title">
            <span className="tile-name" title={card.name}>{card.name}</span>
            {foilBadge && <FoilMark name={etched ? finishLabel.etched : foilBadge} etched={etched} />}
          </span>
          {quantity !== undefined && quantity > 1 && <span className="tile-qty">×{quantity}</span>}
          {owned !== undefined && owned > 0 && <span className="tile-qty owned" title={`You own ${owned}`}>{owned} owned</span>}
        </div>
        <div className="tile-set" title={card.setName ?? undefined}>
          {badge && <><span className="attention-text" title={`${info.explain} The price is for this Cardmarket product.`}>{badge}</span> · </>}
          {card.setName ?? '—'}
        </div>
        <div className="tile-price">
          <span>{money(now)}</span>
          <Change from={prev} to={now} />
        </div>
      </div>
    </Link>
  )
}
