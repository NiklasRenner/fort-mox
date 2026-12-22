import type { DeckImportReport as Report } from '../api/types'
import { Button, ButtonLink, Panel } from './ui'

/** What an import did: how many cards, which lines were left out and which were read differently. */
export default function DeckImportReport({ report, onDone }: { report: Report; onDone?: () => void }) {
  return (
    <Panel title={`Imported ${report.cards} cards`} tone={report.problems.length > 0 ? 'attention' : undefined}
           actions={onDone ? <Button variant="primary" onClick={onDone}>Done</Button>
             : <ButtonLink variant="primary" to={`/decks/${report.deckId}`}>Open the deck</ButtonLink>}>
      {report.problems.length === 0 && report.notes.length === 0 && <p className="muted">Every line was found, printing and finish as written.</p>}
      {report.problems.length > 0 && (
        <div className="subsection">
          <h3>Left out ({report.problems.length})</h3>
          <ul className="import-lines">
            {report.problems.map((p) => <li key={p.lineNo}><code>{p.raw.trim()}</code><span className="error-text">{p.message}</span></li>)}
          </ul>
        </div>
      )}
      {report.notes.length > 0 && (
        <div className="subsection">
          <h3>Worth a look ({report.notes.length})</h3>
          <ul className="import-lines">
            {report.notes.map((p, i) => <li key={i}><code>{p.raw.trim()}</code><span className="muted">{p.message}</span></li>)}
          </ul>
        </div>
      )}
    </Panel>
  )
}
