import { useMutation, useQuery } from '@tanstack/react-query'
import { useRef, useState } from 'react'
import { api } from '../../api/client'
import CardImage from '../CardImage'
import { ErrorBox } from '../Loading'
import { useDebounced } from '../../lib/useDebounced'
import { useRefreshDeck } from '../../lib/useDeck'
import { PHONE } from '../../lib/useMedia'

/** Search-as-you-type over every card; picking one adds a copy to the deck (board, printing and copies change in the side panel). */
export default function AddCard({ deckId, onAdded }: { deckId: number; onAdded: (cardId: number) => void }) {
  const [text, setText] = useState('')
  const q = useDebounced(text.trim(), 250)
  const refresh = useRefreshDeck(deckId)
  const input = useRef<HTMLInputElement>(null)
  const results = useQuery({
    queryKey: ['deck-add-search', q],
    queryFn: async () => (await api.search({ q, unique: true, limit: 8 })).cards,
    enabled: q.length >= 2,
  })
  const add = useMutation({
    mutationFn: (idProduct: number) => api.addDeckCard(deckId, { idProduct, board: 'main' }),
    onSuccess: (added) => {
      setText('')
      input.current?.focus()
      // show the new card in the side panel; on a phone that would cover the list you are adding to, so not there
      if (!window.matchMedia(PHONE).matches) onAdded(added.id)
      refresh()
    },
  })
  const list = q.length >= 2 && q === text.trim() ? results.data ?? [] : []
  return (
    <div className="deck-add">
      <div className="deck-add-bar">
        <label className="deck-add-input">
          <span className="deck-add-plus" aria-hidden>+</span>
          <input ref={input} value={text} onChange={(e) => setText(e.target.value)} aria-label="Add a card"
                 placeholder="Add a card: a name, or a search like t:creature i:wb"
                 onKeyDown={(e) => { if (e.key === 'Enter' && list[0]) add.mutate(list[0].idProduct) }} />
        </label>
      </div>
      {results.error && q.length >= 2 && <ErrorBox error={results.error} />}
      {add.error && <ErrorBox error={add.error} />}
      {list.length > 0 && (
        <ul className="scan-results">
          {list.map((c) => (
            <li key={c.idProduct}>
              <button type="button" onClick={() => add.mutate(c.idProduct)} disabled={add.isPending}>
                <CardImage card={c} src={c.imageArtCrop ?? c.imageNormal} className="thumb" />
                <span className="grow">{c.name} <span className="muted small">{c.setName}</span></span>
                <span className="muted small">Add</span>
              </button>
            </li>
          ))}
        </ul>
      )}
      {q.length >= 2 && results.data?.length === 0 && <p className="muted small">No card matches.</p>}
    </div>
  )
}
