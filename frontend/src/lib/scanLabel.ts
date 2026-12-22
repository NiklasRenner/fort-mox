import type { ScanPhoto, ScanTags, ScanToAdd } from '../api/types'

export const SLEEVES = [['none', 'No sleeve'], ['single', 'Sleeved'], ['double', 'Double']] as const

/** The tags a photo has now, to send back with one change (the update replaces all of them). */
export function tagsOf(p: ScanPhoto): ScanTags {
  return { idProduct: p.idProduct, printingId: p.printingId, finish: p.finish, sleeve: p.sleeve, lighting: p.lighting, notes: p.notes }
}

/** A scan's card, as CardImage wants it. */
export function cardOf(e: ScanToAdd) {
  return { name: e.photo.name ?? '', imageNormal: e.photo.imageNormal, setName: e.photo.setName ?? '' }
}
