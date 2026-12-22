import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { api } from '../api/client'
import CardFacts from '../components/card/CardFacts'
import CopiesPanel from '../components/card/CopiesPanel'
import IdentityNote from '../components/card/IdentityNote'
import ListingsPanel from '../components/card/ListingsPanel'
import PricesPanel from '../components/card/PricesPanel'
import PrintingPicker from '../components/card/PrintingPicker'
import PrintingsPanel from '../components/card/PrintingsPanel'
import TypeLine from '../components/card/TypeLine'
import CardImage from '../components/CardImage'
import FlipCard from '../components/FlipCard'
import { ErrorBox, Loading } from '../components/Loading'
import ManaCost, { RulesText } from '../components/ManaCost'
import PageArt from '../components/PageArt'
import { Badge } from '../components/ui'
import { finishesOf, listingFor, treatmentName } from '../lib/listings'
import { PHONE, useMedia } from '../lib/useMedia'
import { pricedFoilOnly } from '../lib/value'

export default function CardPage() {
  const id = Number(useParams().id)
  const detail = useQuery({ queryKey: ['card', id], queryFn: () => api.card(id) })
  const [foil, setFoil] = useState<boolean | null>(null)
  const [picking, setPicking] = useState(false)
  const phone = useMedia(PHONE)

  const data = detail.data
  const finishes = data ? finishesOf(data.card, data.details.finishes) : { normal: true, foil: true }
  // Start on foil when that's what you own, or all the printing comes in.
  const ownsFoilOnly = !!data && data.owned.length > 0 && data.owned.every((o) => o.foil)
  const showFoil = !finishes.foil ? false : !finishes.normal ? true
    : foil ?? (ownsFoilOnly || (!!data && pricedFoilOnly(data.card)))
  // When Cardmarket splits this printing by finish, each finish is priced (and charted) by its own listing
  const plain = data ? listingFor(data.card, data.listings, false) : undefined
  const foiled = data ? listingFor(data.card, data.listings, true) : undefined

  if (detail.isLoading) return <Loading what="Fetching card" />
  if (detail.error) return <ErrorBox error={detail.error} />
  const { card, details, listings, printings, owned } = data!
  const ownedPrintings = data!.ownedPrintings ?? {}

  const treatment = foiled ? treatmentName(foiled) : null
  const hasBack = !!(details.imageBack || (details.cardBack && card.imageNormal))

  return (
    <div className="card-page">
      <PageArt src={card.imageArtCrop} colorOnly />
      <section className="card-band">
        <aside className="card-visual">
          {hasBack
            ? <FlipCard card={card} front={details.imageLarge ?? card.imageNormal}
                        back={(details.imageBack ?? details.cardBack)!} foil={showFoil} doubleFaced={!!details.imageBack} />
            : <CardImage card={card} src={details.imageLarge ?? card.imageNormal} className="large" foil={showFoil} />}
          <div className="card-visual-foot">
            {details.artist && <span className="muted small">Illustrated by {details.artist}</span>}
            <IdentityNote card={card} picking={picking} onPick={() => setPicking(!picking)} />
          </div>
        </aside>

        <div className="card-text">
          <div className="title-row">
            <h1>{card.name}</h1>
            <ManaCost cost={details.manaCost} size={22} />
          </div>
          {details.flavorName && <div className="flavor-name" title="The name printed on this card">Printed as “{details.flavorName}”</div>}
          <div className="meta">
            {card.setCode || card.setName
              ? <Link to={`/cards?scope=all&q=${encodeURIComponent(card.setCode ? `s:${card.setCode}` : `s="${card.setName}"`)}`}
                      title={`Search every card in ${card.setName ?? card.setCode}`}>{card.setName ?? card.setCode}</Link>
              : 'Unknown set'}
            {card.collectorNumber && <> · <span className="num">#{card.collectorNumber}</span></>}
            {card.rarity && <> · <span className="rarity">{card.rarity}</span></>}
            {card.releasedAt && <> · <span className="num">{card.releasedAt.slice(0, 4)}</span></>}
            {treatment && (
              <span className="treatment" title="Scryfall lists this printing's foil as a special treatment">
                <span className="treatment-mark" aria-hidden>✦</span> <strong>{treatment}</strong>
              </span>
            )}
          </div>
          {details.typeLine && <TypeLine typeLine={details.typeLine} stats={details.stats} />}
          {details.oracleText && <div className="oracle"><RulesText text={details.oracleText} /></div>}
          {details.flavorText && <div className="flavor">{details.flavorText}</div>}
          {data!.tags.length > 0 && (
            <div className="card-tags" title="What the card does, from Scryfall Tagger. Click to find cards that do the same.">
              <span className="muted small">Does</span>
              {data!.tags.map((t) => <Link key={t} to={`/cards?scope=all&q=${encodeURIComponent('otag:' + t)}`}><Badge>{t}</Badge></Link>)}
            </div>
          )}
        </div>

        <CardFacts detail={data!} plain={plain!} foiled={foiled!} finishes={finishes} compact={phone} ownedPrintings={ownedPrintings} />
      </section>

      {picking && <PrintingPicker card={card} onDone={() => setPicking(false)} />}

      <div className="card-market">
        <PricesPanel listing={(showFoil ? foiled : plain)!} foil={showFoil} finishes={finishes} onFoil={setFoil} owned={owned} phone={phone} />
        {printings.length > 1 && <PrintingsPanel card={card} printings={printings} owned={ownedPrintings} />}
      </div>

      {listings.length > 1 && <ListingsPanel card={card} listings={listings} />}

      <CopiesPanel detail={data!} phone={phone} />
    </div>
  )
}
