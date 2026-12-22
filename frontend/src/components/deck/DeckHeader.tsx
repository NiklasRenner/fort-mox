import { useMutation } from '@tanstack/react-query'
import { useState } from 'react'
import { api } from '../../api/client'
import type { DeckView } from '../../api/types'
import ManaCost from '../ManaCost'
import { Button, PageHeader } from '../ui'
import { FORMATS, identityCost } from '../../lib/deck'
import { useRefreshDeck } from '../../lib/useDeck'

/** The deck's name (click to rename), colours, commander and format. */
export default function DeckHeader({ view }: { view: DeckView }) {
  const { deck, summary } = view
  const refresh = useRefreshDeck(deck.id)
  const [editing, setEditing] = useState(false)
  const [name, setName] = useState(deck.name)
  const save = useMutation({
    mutationFn: (d: { name: string; format: string }) => api.updateDeck(deck.id, { ...d, description: deck.description }),
    onSuccess: () => {
      setEditing(false)
      refresh()
    },
  })

  const title = editing ? (
    <form className="deck-rename" onSubmit={(e) => { e.preventDefault(); save.mutate({ name, format: deck.format }) }}>
      <input autoFocus value={name} onChange={(e) => setName(e.target.value)} aria-label="Deck name"
             onKeyDown={(e) => { if (e.key === 'Escape') { setEditing(false); setName(deck.name) } }} />
      <Button type="submit" size="sm" variant="primary">Save</Button>
    </form>
  ) : (
    <button type="button" className="deck-title" title="Rename" onClick={() => setEditing(true)}>{deck.name}</button>
  )

  return (
    <PageHeader title={title}
                subtitle={<span className="deck-sub">
                  <ManaCost cost={identityCost(summary.colorIdentity)} size={16} />
                  {summary.commanders.length > 0 && <span className="deck-commanders">{summary.commanders.join(' & ')}</span>}
                  <select value={deck.format} aria-label="Format" className="deck-format"
                          onChange={(e) => save.mutate({ name: deck.name, format: e.target.value })}>
                    {FORMATS.map(([v, label]) => <option key={v} value={v}>{label}</option>)}
                  </select>
                </span>} />
  )
}
