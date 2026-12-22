import type { LinkMethod } from '../api/types'

/**
 * How sure we are that a Cardmarket product shows the right Scryfall card, from most to least certain.
 * The backend's CardLinker decides the method (and LinkMethod whether it is certain); this file only words it for people.
 */
export const linkMethodInfo: Record<LinkMethod, { label: string; badge: string | null; explain: string }> = {
  CARDMARKET_ID: {
    label: 'Exact', badge: null,
    explain: 'Scryfall lists this exact Cardmarket product id.',
  },
  MANUAL: {
    label: 'Pinned by you', badge: null,
    explain: 'You picked this printing yourself.',
  },
  SAME_NUMBER: {
    label: 'Same number', badge: null,
    explain: 'Cardmarket’s collector number (from your order) and the name point at exactly one Scryfall printing. Cardmarket just sells that printing as more than one product, for example the etched foil.',
  },
  FREED_PRINTING: {
    label: 'Left-over printing', badge: null,
    explain: 'Scryfall gave this printing’s Cardmarket id to a listing in another expansion by mistake (a gold-bordered World Championship card), so it goes to the listing here that has no id. With several such listings, which takes which printing follows Cardmarket’s product order.',
  },
  OTHER_LISTING: {
    label: 'Same printing', badge: null,
    explain: 'Scryfall has one printing with this name in the set, and another Cardmarket listing already carries its id. Cardmarket sells it more than once (a stamp or foil treatment), so it is that card.',
  },
  SPECIAL_FOIL: {
    label: 'Special foil', badge: null,
    explain: 'An extra foil treatment of this printing (for MH3 Commander: ripple foil; LotR Holiday Release: silver foil). Cardmarket sells it as its own listing; Scryfall has one printing for both.',
  },
  WITHDRAWN: {
    label: 'Banned 2020', badge: 'Banned',
    explain: 'One of the seven cards Wizards of the Coast banned in 2020 for racist and culturally offensive content. Shown without art or a Scryfall link.',
  },
  SAME_SET: {
    label: 'Same set', badge: 'Variant',
    explain: 'Cardmarket has a version Scryfall doesn’t list (a promo, alternate frame or numbered variant). We used the card from the same set.',
  },
  TWIN_SET: {
    label: 'Other printing', badge: null,
    explain: 'This Cardmarket expansion is another printing of a Scryfall set with the same card list (for example a foreign white-bordered or black-bordered edition). The art is from that set.',
  },
  NAME_ONLY: {
    label: 'Name only', badge: '≈ Art',
    explain: 'We couldn’t tie this expansion to a Scryfall set, so the art is the card’s regular printing.',
  },
  NONE: {
    label: 'Not found', badge: 'No art',
    explain: 'No Scryfall card has this name.',
  },
}

export const linkMethodOrder: LinkMethod[] = ['CARDMARKET_ID', 'MANUAL', 'SAME_NUMBER', 'FREED_PRINTING', 'OTHER_LISTING', 'SPECIAL_FOIL', 'TWIN_SET', 'WITHDRAWN', 'SAME_SET', 'NAME_ONLY', 'NONE']
