import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { api } from '../../api/client'
import type { ScanToAdd } from '../../api/types'
import CardImage from '../CardImage'
import { Field, Segmented } from '../ui'
import { FORMATS, hasCommander } from '../../lib/deck'
import { plural } from '../../lib/format'
import { commanderChoices, defaultDeckName, type DeckChoice } from '../../lib/scanImport'
import { cardOf } from '../../lib/scanLabel'

/**
 * "Also save these as a deck": scan a whole deck in one session and register it while adding the cards. Every scan that
 * names a card goes in, also the ones you skip for the collection because you already have them.
 */
export default function DeckOptions({ value, onChange, cards, defaultName }: {
  value: DeckChoice; onChange: (d: DeckChoice) => void; cards: ScanToAdd[]; defaultName?: string
}) {
  const decks = useQuery({ queryKey: ['decks'], queryFn: api.decks, enabled: value.on })
  const set = (patch: Partial<DeckChoice>) => onChange({ ...value, ...patch })
  const existing = decks.data?.find((d) => d.deck.id === value.deckId)
  const commanderDeck = hasCommander(value.mode === 'new' ? value.format : existing?.deck.format)

  return (
    <div className="stack scan-deck">
      <label className="check">
        <input type="checkbox" checked={value.on}
               onChange={(e) => set({ on: e.target.checked, name: value.name || defaultName || defaultDeckName() })} />
        Also save these as a deck
      </label>
      {value.on && (
        <>
          <p className="small muted">
            All {plural(cards.length, 'card')} go into the deck, also the ones you already own and skip for the collection.
          </p>
          <Segmented label="Which deck" value={value.mode} options={[['new', 'New deck'], ['existing', 'Existing deck']] as const}
                     onChange={(mode) => set({ mode })} />
          {value.mode === 'new' ? (
            <div className="scan-deck-fields">
              <Field label="Deck name" as="label">
                <input value={value.name} onChange={(e) => set({ name: e.target.value })} />
              </Field>
              <Field label="Format" as="label">
                <select value={value.format} onChange={(e) => set({ format: e.target.value })}>
                  {FORMATS.map(([v, label]) => <option key={v} value={v}>{label}</option>)}
                </select>
              </Field>
            </div>
          ) : (
            <Field label="Deck" as="label">
              <select value={value.deckId ?? ''} onChange={(e) => set({ deckId: e.target.value ? Number(e.target.value) : null })}>
                <option value="">Pick a deck…</option>
                {decks.data?.map((d) => <option key={d.deck.id} value={d.deck.id}>{d.deck.name}</option>)}
              </select>
            </Field>
          )}
          {commanderDeck && (
            <CommanderPicker cards={cards} value={value.commanders} onChange={(commanders) => set({ commanders })} />
          )}
        </>
      )}
    </div>
  )
}

/**
 * The commander (or two, for partners): the chosen ones as chips, then the scans' legendary creatures to tap, or type
 * to find any card among the scans.
 */
function CommanderPicker({ cards, value, onChange }: { cards: ScanToAdd[]; value: number[]; onChange: (ids: number[]) => void }) {
  const [typed, setTyped] = useState('')
  const chosen = value.map((id) => cards.find((e) => e.photo.id === id)).filter((e): e is ScanToAdd => !!e)
  const chosenPrintings = new Set(chosen.map((e) => e.photo.printingId))
  const options = commanderChoices(cards, typed).filter((e) => !chosenPrintings.has(e.photo.printingId)).slice(0, 12)
  return (
    <Field label="Commander" hint={chosen.length ? 'Everything else goes in the main deck.' : 'Pick your commander (both, for partners).'}>
      {chosen.length > 0 && (
        <div className="commander-chosen">
          {chosen.map((e) => (
            <span key={e.photo.id} className="commander-chip">
              <CardImage card={cardOf(e)} className="commander-thumb" />
              <span className="grow">{e.photo.name}</span>
              <button type="button" aria-label={`Remove ${e.photo.name} as commander`}
                      onClick={() => onChange(value.filter((id) => id !== e.photo.id))}>×</button>
            </span>
          ))}
        </div>
      )}
      <input type="search" value={typed} onChange={(e) => setTyped(e.target.value)}
             placeholder={chosen.length ? 'Add a partner…' : 'Search these cards…'} aria-label="Find the commander" />
      {options.length > 0 ? (
        <ul className="commander-options">
          {options.map((e) => (
            <li key={e.photo.id}>
              <button type="button" onClick={() => { onChange([...value, e.photo.id]); setTyped('') }}>
                <CardImage card={cardOf(e)} className="commander-thumb" />
                <span className="grow">{e.photo.name}</span>
                {!e.canBeCommander && <span className="muted small">not legendary</span>}
              </button>
            </li>
          ))}
        </ul>
      ) : (typed || !chosen.length) && (
        <p className="muted small">{typed ? 'No card of that name in these scans.' : 'No legendary creature in these scans: type a name.'}</p>
      )}
    </Field>
  )
}
