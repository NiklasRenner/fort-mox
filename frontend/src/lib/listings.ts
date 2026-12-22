import type { CardSummary } from '../api/types'
import { pricedFoilOnly } from './value'

// A Scryfall printing can have several Cardmarket listings, split by finish (LotR Holiday Release sells the non-foil and
// the holiday foil separately). These helpers name them and pick the listing whose prices to show for a finish.

/** Finishes, and special foils by Scryfall's promo_types name (same list as the backend's Treatments). */
export const finishLabel: Record<string, string> = {
  nonfoil: 'Non-foil', foil: 'Foil', etched: 'Etched foil',
  doublerainbow: 'Double rainbow foil', surgefoil: 'Surge foil', silverfoil: 'Silver foil', ripplefoil: 'Ripple foil',
  galaxyfoil: 'Galaxy foil', rainbowfoil: 'Rainbow foil', halofoil: 'Halo foil', textured: 'Textured foil',
  stepandcompleat: 'Step-and-compleat foil', fracturefoil: 'Fracture foil', raisedfoil: 'Raised foil',
  manafoil: 'Mana foil', gilded: 'Gilded foil', confettifoil: 'Confetti foil', neonink: 'Neon ink foil',
  oilslick: 'Oil slick foil', invisibleink: 'Invisible ink foil', facetfoil: 'Facet foil', dazzlefoil: 'Dazzle foil',
  dragonscalefoil: 'Dragon scale foil', cosmicfoil: 'Cosmic foil', singularityfoil: 'Singularity foil',
  chocobotrackfoil: 'Chocobo track foil', firstplacefoil: 'First place foil', embossed: 'Embossed foil',
}

/** The special foil's name ("Fracture foil") when a listing's foil is one, else null. */
export function treatmentName(listing: CardSummary): string | null {
  return (listing.foilTreatment && finishLabel[listing.foilTreatment]) || null
}

/**
 * Badge on a card tile: "Foil" or the special foil's name for a foil copy, and the special foil's name for a
 * listing that only sells that foil (so a search shows "Fracture foil" on Krang). Null when there's nothing to say.
 */
export function tileFoilBadge(card: CardSummary, foil: boolean): string | null {
  const special = treatmentName(card)
  if (foil) return special ?? 'Foil'
  const foilOnly = pricedFoilOnly(card)
  const splitOff = card.finish !== null && card.finish !== undefined && card.finish !== 'nonfoil'
  return special && (foilOnly || splitOff) ? special : null
}

/** Whether a listing sells that finish: one split off by finish sells only its own (etched and special foils count as foil). */
export function sells(listing: CardSummary, foil: boolean): boolean {
  if (listing.finish === null || listing.finish === undefined) return true
  return foil ? listing.finish !== 'nonfoil' : listing.finish === 'nonfoil'
}

/** The listing to price a finish by: the card itself when it sells it, else the printing's plain listing of it. */
export function listingFor(card: CardSummary, listings: CardSummary[], foil: boolean): CardSummary {
  if (sells(card, foil)) return card
  // a plain foil before an etched or special one
  const plainFinish = (l: CardSummary) => l.finish === null || l.finish === 'nonfoil' || l.finish === 'foil'
  return listings.find((l) => l.idProduct !== card.idProduct && sells(l, foil) && plainFinish(l))
    ?? listings.find((l) => l.idProduct !== card.idProduct && sells(l, foil))
    ?? card
}

/** Same printing (or, for a listing that only borrows its art, the same listing). */
export function samePrinting(a: CardSummary, b: CardSummary): boolean {
  return a.printingId ? a.printingId === b.printingId : a.idProduct === b.idProduct
}

/** Which finishes this printing comes in, from Scryfall's list (or, without one, from which prices exist). */
export function finishesOf(card: Pick<CardSummary, 'trend' | 'trendFoil'>, scryfallFinishes?: string) {
  const list = scryfallFinishes?.split(',').map((f) => f.trim()).filter(Boolean) ?? []
  if (list.length) return { normal: list.includes('nonfoil'), foil: list.some((f) => f !== 'nonfoil') }
  return { normal: !pricedFoilOnly(card), foil: card.trendFoil !== null || card.trend === null }
}

/** Key of ownedPrintings: the Scryfall printing, or the listing itself when it only borrows art. */
export const printingKey = (c: CardSummary) => c.printingId ?? `product:${c.idProduct}`

/** The printings you own first, each part in the order it came in. {@code owned}: copies per printingKey. */
export function ownedFirst(printings: CardSummary[], owned: Record<string, number>): CardSummary[] {
  const mine = (p: CardSummary) => (owned[printingKey(p)] ?? 0) > 0
  return [...printings.filter(mine), ...printings.filter((p) => !mine(p))]
}

/** The product's page on Cardmarket. */
export const cardmarketProduct = (id: number) => `https://www.cardmarket.com/en/Magic/Products?idProduct=${id}`
