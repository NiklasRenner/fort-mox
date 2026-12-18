import type { CardSummary } from '../api/types'
import { cachedImage } from '../lib/images'

/** Card art with a graceful placeholder when Scryfall has no image for this product. */
export default function CardImage({ card, src, className = '', foil = false }: {
  card: Pick<CardSummary, 'name' | 'imageNormal' | 'setName'> & { linkMethod?: CardSummary['linkMethod'] }
  src?: string | null
  className?: string
  foil?: boolean
}) {
  const url = cachedImage(src ?? card.imageNormal)
  return (
    <div className={`card-img ${foil ? 'foil' : ''} ${className}`}>
      {url ? (
        <img src={url} alt={card.name} loading="lazy" />
      ) : (
        <div className="card-placeholder">
          <span className="ph-name">{card.name}</span>
          <span className="ph-set">{card.setName ?? 'Unknown set'}</span>
          <span className="ph-note">{card.linkMethod === 'WITHDRAWN' ? 'Banned by Wizards in 2020 for racist content. Art not shown.' : 'No image'}</span>
        </div>
      )}
    </div>
  )
}
