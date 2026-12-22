import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { api } from '../api/client'
import { ErrorBox } from '../components/Loading'
import DeckImportReport from '../components/DeckImportReport'
import PageArt from '../components/PageArt'
import { Button, Field, PageHeader, Panel } from '../components/ui'
import { FORMATS } from '../lib/deck'
import { DECKS_ART } from '../lib/pageArt'

/** A new deck from pasted text: Moxfield's export ("1 Sol Ring (CMM) 703 *F*"), Arena's, or plain card names. */
export default function DeckImportPage() {
  const [name, setName] = useState('')
  const [format, setFormat] = useState('commander')
  const [text, setText] = useState('')
  const qc = useQueryClient()
  const run = useMutation({
    mutationFn: () => api.importDeck({ name: name.trim() || guessName(text), format, text }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['decks'] }),
  })

  return (
    <div className="stack">
      <PageArt {...DECKS_ART} />
      <PageHeader title="Import a deck" back={{ to: '/decks', label: 'Decks' }}
                  subtitle={<>In Moxfield: <b>More → Export → Copy plain text</b>, then paste it here. Set codes and collector
                    numbers keep your exact printings; *F* is foil, *E* etched. The commander is the first card; the
                    sideboard becomes the maybeboard.</>} />
      {run.data ? <DeckImportReport report={run.data} /> : (
        <Panel>
          <div className="toolbar">
            <Field label="Name" as="label"><input value={name} onChange={(e) => setName(e.target.value)} placeholder={guessName(text)} /></Field>
            <Field label="Format" as="label">
              <select value={format} onChange={(e) => setFormat(e.target.value)}>
                {FORMATS.map(([v, label]) => <option key={v} value={v}>{label}</option>)}
              </select>
            </Field>
          </div>
          <Field label="Deck list" as="label">
            <textarea className="deck-text" value={text} onChange={(e) => setText(e.target.value)} spellCheck={false}
                      placeholder={'1 Caesar, Legion\'s Emperor (PIP) 529 *F*\n1 Arcane Signet (PIP) 356\n…\n\nSIDEBOARD:\n1 Grave Pact (CMD) 85'} />
          </Field>
          {run.error && <ErrorBox error={run.error} />}
          <div className="toolbar">
            <Button variant="primary" onClick={() => run.mutate()} disabled={!text.trim() || run.isPending}>
              {run.isPending ? 'Importing…' : 'Import'}
            </Button>
          </div>
        </Panel>
      )}
    </div>
  )
}

/** A deck needs a name: the first card's (the commander, in a Moxfield export), else "Imported deck". */
function guessName(text: string): string {
  const first = text.split('\n').map((l) => l.trim()).find((l) => /^\d+x?\s+\S/.test(l))
  const card = first?.replace(/^\d+x?\s+/, '').replace(/\s+\(.*$/, '').replace(/\s+\*.*$/, '').split(/\s+\/\s+|,/)[0]
  return card ? `${card} deck` : 'Imported deck'
}
