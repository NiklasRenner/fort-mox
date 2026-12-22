import { useMutation, useQueryClient } from '@tanstack/react-query'
import { api } from '../api/client'
import type { DeckBoard, DeckFinish } from '../api/types'

export type CardChange = { quantity?: number; board?: DeckBoard; scryfallId?: string; finish?: DeckFinish }

/** Loads a deck again after a change, and the deck list, whose tiles show its counts and value. */
export function useRefreshDeck(deckId: number) {
  const qc = useQueryClient()
  return () => {
    void qc.invalidateQueries({ queryKey: ['deck', deckId] })
    void qc.invalidateQueries({ queryKey: ['decks'] })
  }
}

/** Saves changes to deck cards, one after the other, and refreshes the deck. */
export function useCardChange(deckId: number) {
  const refresh = useRefreshDeck(deckId)
  return useMutation({
    mutationFn: async (steps: { cardId: number; ch: CardChange }[]) => {
      for (const { cardId, ch } of steps) await api.changeDeckCard(deckId, cardId, ch)
    },
    onSettled: refresh,
  })
}
