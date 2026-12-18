import type { CardSummary } from '../api/types'

type Values = Pick<CardSummary, 'value' | 'valueFoil' | 'valuePrev' | 'valueFoilPrev'>

/**
 * What one copy is worth: its own finish's value, else the other finish's (foil-only printings have no non-foil
 * price). Mirrors the backend's prices.Valuation.copyValue; the value itself (higher of trend and low) comes from the
 * backend and is never worked out here.
 */
export function copyValue(card: Pick<CardSummary, 'value' | 'valueFoil'>, foil: boolean): number | null {
  return foil ? (card.valueFoil ?? card.value) : (card.value ?? card.valueFoil)
}

/** The same copy's value on the comparison date (the "recent change" window). */
export function copyValuePrev(card: Values, foil: boolean): number | null {
  return copyValue({ value: card.valuePrev, valueFoil: card.valueFoilPrev }, foil)
}

/** Whether Cardmarket only prices this listing as foil (no non-foil trend, but a foil one). */
export function pricedFoilOnly(card: Pick<CardSummary, 'trend' | 'trendFoil'>): boolean {
  return card.trend === null && card.trendFoil !== null
}
