import CardImage from '../CardImage'
import { Button, Panel, Segmented } from '../ui'
import { FINISH_LABEL } from '../../lib/liveScan'
import type { DuplicateChoice, DuplicateGroup } from '../../lib/scanImport'
import { cardOf } from '../../lib/scanLabel'

/** "You already have some of these": per card, skip, add only the extra copies, or add again. */
export default function OwnedScans({ groups, choice, deck, onChange, onAll }: {
  groups: DuplicateGroup[]; choice: (g: DuplicateGroup) => DuplicateChoice; deck: boolean
  onChange: (key: string, c: DuplicateChoice) => void; onAll: (f: (g: DuplicateGroup) => DuplicateChoice) => void
}) {
  return (
    <Panel title="You already have these" count={groups.length} tone="attention"
           actions={<>
             <Button size="sm" variant="ghost" onClick={() => onAll(() => 'skip')}>Skip all</Button>
             <Button size="sm" variant="ghost" onClick={() => onAll(() => 'all')}>Add all again</Button>
           </>}>
      <p className="small muted">
        These cards are already in your collection (usually from your Cardmarket orders). Skipped scans leave the list;
        the photos stay as test data.{deck && ' Either way, every one of them goes into the deck.'}
      </p>
      <ul className="live-list">
        {groups.map((g) => {
          const p = g.entries[0].photo
          const options: [DuplicateChoice, string][] = [['skip', 'Skip']]
          if (g.extra > 0) options.push(['new', `Add ${g.extra} new`])
          options.push(['all', g.entries.length === 1 ? 'Add again' : `Add all ${g.entries.length}`])
          return (
            <li key={g.key} className="live-row">
              <CardImage card={cardOf(g.entries[0])} className="live-card" />
              <div className="grow">
                <div>{p.name}</div>
                <div className="muted small">
                  {p.setCode?.toUpperCase()} #{p.collectorNumber} · {g.entries[0].finish ? FINISH_LABEL[g.entries[0].finish] : ''}
                </div>
                <div className="small">You have {g.owned} · scanned {g.entries.length}</div>
                <div className="live-finish">
                  <Segmented label={`${p.name}: what to do`} value={choice(g)} options={options}
                             onChange={(v) => onChange(g.key, v)} />
                </div>
              </div>
            </li>
          )
        })}
      </ul>
    </Panel>
  )
}
