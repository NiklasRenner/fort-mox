import { useState } from 'react'
import { api } from '../../api/client'
import { Badge, Button, Panel } from '../ui'
import { dayTime, plural } from '../../lib/format'
import type { SessionGroup } from '../../lib/scanImport'
import { useTask } from '../../lib/useTask'

/**
 * Which scan sessions to work on: one (a deck at a time) or several together. Only sessions with cards still waiting
 * are offered, oldest first.
 */
export default function SessionPicker({ groups, selected, onChange, onDeleted }: {
  groups: SessionGroup[]; selected: string[]; onChange: (keys: string[]) => void; onDeleted: () => Promise<unknown>
}) {
  const toggle = (k: string) => onChange(selected.includes(k) ? selected.filter((x) => x !== k) : [...selected, k])
  const all = selected.length === groups.length
  return (
    <Panel title="Which scans" actions={groups.length > 1 &&
      <Button size="sm" variant="ghost" onClick={() => onChange(all ? [groups[0].key] : groups.map((g) => g.key))}>
        {all ? 'Just the first' : 'Select all'}
      </Button>}>
      <div className="scan-sessions">
        {groups.map((g) => (
          <div key={g.key} className={`scan-session ${selected.includes(g.key) ? 'on' : ''}`}>
            <label className="scan-session-pick">
              <input type="checkbox" checked={selected.includes(g.key)} onChange={() => toggle(g.key)} />
              <span className="grow">
                <span className="scan-session-name">{g.session?.name ?? 'Earlier scans'}</span>
                <span className="muted small">
                  {plural(g.entries.length, 'card')}{g.session && <> · {dayTime(g.session.startedAt)}</>}
                  {g.session && !g.session.endedAt && <> · <Badge tone="accent">Scanning now</Badge></>}
                </span>
              </span>
            </label>
            <DeleteSession group={g} onDeleted={onDeleted} />
          </div>
        ))}
      </div>
    </Panel>
  )
}

/** Two steps, no browser dialog: Delete, then "Delete N cards?" to confirm. */
function DeleteSession({ group, onDeleted }: { group: SessionGroup; onDeleted: () => Promise<unknown> }) {
  const [asking, setAsking] = useState(false)
  const { busy, error, run } = useTask()
  const remove = () => run(async () => {
    await api.deleteScanSession(group.key)
    await onDeleted()
  })
  if (!asking) return <Button size="sm" variant="ghost" onClick={() => setAsking(true)}>Delete</Button>
  return (
    <span className="scan-session-delete">
      {error && <span className="small error-text">{error}</span>}
      <Button size="sm" variant="ghost" disabled={busy} onClick={() => setAsking(false)}>Keep</Button>
      <Button size="sm" variant="danger" disabled={busy} onClick={() => void remove()}>
        {busy ? 'Deleting…' : `Delete ${plural(group.entries.length, 'card')}`}
      </Button>
    </span>
  )
}
