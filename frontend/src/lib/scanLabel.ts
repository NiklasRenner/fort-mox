import type { ScanCard, ScanPhoto, ScanTags, ScanToAdd } from '../api/types'

export const SLEEVES = [['none', 'No sleeve'], ['single', 'Sleeved'], ['double', 'Double']] as const

/** The tags a photo has now, to send back with one change (the update replaces all of them). */
export function tagsOf(p: ScanPhoto): ScanTags {
  return { idProduct: p.idProduct, printingId: p.printingId, finish: p.finish, sleeve: p.sleeve, lighting: p.lighting, notes: p.notes }
}

/** A scan's card, as CardImage wants it. */
export function cardOf(e: ScanToAdd) {
  return { name: e.photo.name ?? '', imageNormal: e.photo.imageNormal, setName: e.photo.setName ?? '' }
}

/** What to look for on a stamped version (Scryfall's numbering: "190p", "190s", "190z"), or null for a regular card. */
export function stampOf(c: ScanCard): string | null {
  const [, suffix] = /^\d+([psz])$/.exec(c.collectorNumber) ?? []
  if (suffix === 'z') return 'Serial number'
  if (!suffix || !c.setCode.toLowerCase().startsWith('p') || c.setCode.length < 4) return null
  return suffix === 'p' ? 'Planeswalker stamp' : 'Date stamp'
}
