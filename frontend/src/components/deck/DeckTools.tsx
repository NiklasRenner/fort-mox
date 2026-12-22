import { useMutation, useQuery } from '@tanstack/react-query'
import { useMemo, useState } from 'react'
import { api } from '../../api/client'
import type { DeckImportReport as ImportReport } from '../../api/types'
import DeckImportReport from '../DeckImportReport'
import { ErrorBox } from '../Loading'
import { Button, Panel } from '../ui'
import { plural } from '../../lib/format'
import { useCopied } from '../../lib/useCopied'
import { useRefreshDeck } from '../../lib/useDeck'

export function ExportPanel({ deckId, onClose }: { deckId: number; onClose: () => void }) {
  const text = useQuery({ queryKey: ['deck-export', deckId], queryFn: () => api.exportDeck(deckId), staleTime: 0 })
  const { copied, copy } = useCopied()
  return (
    <Panel title="Export" tone="box" actions={<>
      <Button variant="primary" disabled={!text.data} onClick={() => void copy(text.data ?? '')}>
        {copied ? 'Copied' : 'Copy'}
      </Button>
      <Button variant="ghost" onClick={onClose}>Close</Button>
    </>}>
      <p className="muted small panel-intro">Moxfield's format: paste it into Moxfield's <b>Import</b> box (or any site that takes "1 Card (SET) 123").
        The maybeboard goes under SIDEBOARD.</p>
      {text.error && <ErrorBox error={text.error} />}
      <textarea className="deck-text" readOnly value={text.data ?? ''} onFocus={(e) => e.target.select()} />
    </Panel>
  )
}

export function ImportPanel({ deckId, onClose }: { deckId: number; onClose: () => void }) {
  const [text, setText] = useState('')
  const [replace, setReplace] = useState(true)
  const [report, setReport] = useState<ImportReport | null>(null)
  const refresh = useRefreshDeck(deckId)
  const run = useMutation({
    mutationFn: () => api.importIntoDeck(deckId, text, replace),
    onSuccess: (r) => {
      setReport(r)
      refresh()
    },
  })
  const lines = useMemo(() => text.split('\n').filter((l) => l.trim()).length, [text])
  if (report) return <DeckImportReport report={report} onDone={onClose} />
  return (
    <Panel title="Import into this deck" tone="box" actions={<Button variant="ghost" onClick={onClose}>Close</Button>}>
      <textarea className="deck-text" value={text} onChange={(e) => setText(e.target.value)} spellCheck={false}
                placeholder="Paste a deck list (Moxfield: Export → Copy plain text)" />
      {run.error && <ErrorBox error={run.error} />}
      <div className="toolbar">
        <label className="check"><input type="checkbox" checked={replace} onChange={(e) => setReplace(e.target.checked)} />
          Replace the deck's cards (otherwise add to them)</label>
        <Button variant="primary" onClick={() => run.mutate()} disabled={lines === 0 || run.isPending}>
          {run.isPending ? 'Importing…' : `Import ${plural(lines, 'line')}`}
        </Button>
      </div>
    </Panel>
  )
}
