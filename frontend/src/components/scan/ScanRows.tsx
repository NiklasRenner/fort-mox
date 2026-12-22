import { useState } from 'react'
import { api } from '../../api/client'
import type { ScanCard, ScanFinish, ScanToAdd } from '../../api/types'
import CardImage from '../CardImage'
import ScanPicker from '../ScanPicker'
import { Badge, Button, Segmented } from '../ui'
import { FINISH_LABEL, finishesOf } from '../../lib/liveScan'
import type { RepeatChoice, RepeatGroup } from '../../lib/scanImport'
import { cardOf, stampOf, tagsOf } from '../../lib/scanLabel'
import { useTask } from '../../lib/useTask'

/** A scan that wasn't recognised (or can't be added as it is): the photo, big enough to see, and the card search. */
export function FixRow({ entry, onChanged }: { entry: ScanToAdd; onChanged: () => void }) {
  const { busy, error, save, remove } = useSaveScan(entry, onChanged)
  const card = cardOfScan(entry)
  return (
    <li className="live-row needs fix-row">
      <a href={api.scanImageUrl(entry.photo)} target="_blank" rel="noreferrer" className="fix-photo" title="Open the photo">
        <img src={api.scanImageUrl(entry.photo)} alt="The scanned photo" />
      </a>
      <div className="grow">
        <div>{card ? card.name : 'Not recognised'}</div>
        {card && <div className="muted small">{card.setCode.toUpperCase()} #{card.collectorNumber}</div>}
        {entry.problem && entry.problem !== 'Pick the card' && <div className="live-tags"><Badge tone="down">{entry.problem}</Badge></div>}
        {error && <div className="down small">{error}</div>}
        <ScanPicker suggestions={[]} current={card} onPick={(c) => void save(c.id, null)} />
        <div className="scan-row-actions">
          <Button size="sm" variant="ghost" disabled={busy} onClick={() => void remove()}>Remove this scan</Button>
        </div>
      </div>
    </li>
  )
}

/** The scanner knows the card but not which version (regular or stamped promo, or a reprint): the photo and the choices. */
export function VersionRow({ entry, onChanged }: { entry: ScanToAdd; onChanged: () => void }) {
  const { busy, error, pickVersion } = useSaveScan(entry, onChanged)
  return (
    <li className="live-row needs fix-row">
      <a href={api.scanImageUrl(entry.photo)} target="_blank" rel="noreferrer" className="fix-photo" title="Open the photo">
        <img src={api.scanImageUrl(entry.photo)} alt="The scanned photo" />
      </a>
      <div className="grow">
        <div>{entry.photo.name}</div>
        {error && <div className="down small">{error}</div>}
        <ul className="version-options" aria-label={`Versions of ${entry.photo.name}`}>
          {entry.versions.map((c, i) => (
            <li key={c.id}>
              <button type="button" disabled={busy} title={`${c.name} · ${c.setName} #${c.collectorNumber}`}
                      onClick={() => void pickVersion(c.id)}>
                <CardImage card={{ name: c.name, imageNormal: c.imageNormal, setName: c.setName }} />
                <span className="small">{c.setCode.toUpperCase()} #{c.collectorNumber}</span>
                <span className="small muted">{stampOf(c) ?? 'Regular'}</span>
                {i === 0 && <Badge>Suggested</Badge>}
              </button>
            </li>
          ))}
        </ul>
      </div>
    </li>
  )
}

/** One card read several times in a row: its photos, and keep one or all. */
export function RepeatRow({ group, value, onChange }: { group: RepeatGroup; value: RepeatChoice; onChange: (v: RepeatChoice) => void }) {
  const first = group.entries[0]
  const n = group.entries.length
  return (
    <li className="live-row">
      <CardImage card={cardOf(first)} className="live-card" />
      <div className="grow">
        <div>{first.photo.name}</div>
        <div className="muted small">{first.photo.setCode?.toUpperCase()} #{first.photo.collectorNumber} · scanned {n} times in a row</div>
        <div className="repeat-photos">
          {group.entries.map((e) => (
            <a key={e.photo.id} href={api.scanImageUrl(e.photo)} target="_blank" rel="noreferrer" title="Open the photo">
              <img src={api.scanImageUrl(e.photo)} alt="" />
            </a>
          ))}
        </div>
        <div className="live-finish">
          <Segmented label={`${first.photo.name}: how many`} value={value}
                     options={[['one', 'Keep 1'], ['all', `Keep all ${n}`]] as const} onChange={onChange} />
        </div>
      </div>
    </li>
  )
}

/** A recognised card: its finish, and a way to change the card if it's the wrong one. */
export function FinishRow({ entry, onChanged }: { entry: ScanToAdd; onChanged: () => void }) {
  const { busy, error, save, remove } = useSaveScan(entry, onChanged)
  const [picking, setPicking] = useState(false)
  const card = cardOfScan(entry)
  if (!card) return null
  const finishes = finishesOf(card)
  return (
    <li className="live-row finish-row">
      <CardImage card={card} className="live-card" />
      <div className="grow">
        <div className="finish-row-head">
          <span className="grow">
            <span>{card.name}</span>
            <span className="muted small"> · {card.setCode.toUpperCase()} #{card.collectorNumber}</span>
          </span>
          <Button size="sm" variant="ghost" onClick={() => setPicking(!picking)}>{picking ? 'Close' : 'Wrong card?'}</Button>
        </div>
        <div className="live-finish">
          {finishes.length > 1
            ? <Segmented label={`${card.name}: finish`} value={entry.finish ?? finishes[0]}
                         options={finishes.map((f) => [f, FINISH_LABEL[f]] as const)}
                         onChange={(f) => { if (!busy && f !== entry.finish) void save(card.id, f) }} />
            : <span className="small muted">{FINISH_LABEL[finishes[0]]} only</span>}
        </div>
        {error && <div className="down small">{error}</div>}
        {picking && (
          <>
            <ScanPicker suggestions={[]} current={card} onPick={(c) => { setPicking(false); void save(c.id, null) }} />
            <div className="scan-row-actions">
              <a className="btn ghost small" href={api.scanImageUrl(entry.photo)} target="_blank" rel="noreferrer">Photo</a>
              <Button size="sm" variant="ghost" disabled={busy} onClick={() => void remove()}>Remove this scan</Button>
            </div>
          </>
        )}
      </div>
    </li>
  )
}

/** Saves a scan's card and finish; finish null lets the backend pick the printing's default (foil-only: foil). */
function useSaveScan(entry: ScanToAdd, onChanged: () => void) {
  const { busy, error, run } = useTask()
  const change = (f: () => Promise<unknown>) => run(async () => {
    await f()
    onChanged()
  })
  const save = (printingId: string | null, finish: ScanFinish | null) =>
    change(() => api.updateScan(entry.photo.id, { ...tagsOf(entry.photo), printingId, finish, confirmed: true }))
  /** the finish is kept when it's the suggested version, else left to the backend (it may not come in that finish) */
  const pickVersion = (printingId: string) => {
    const finish = printingId === entry.photo.printingId ? entry.photo.finish : null
    return change(() => api.updateScan(entry.photo.id,
      { ...tagsOf(entry.photo), printingId, finish, confirmed: true, versionPicked: true }))
  }
  const remove = () => change(() => api.skipScan(entry.photo.id))
  return { busy, error, save, pickVersion, remove }
}

function cardOfScan({ photo }: ScanToAdd): ScanCard | null {
  return photo.printingId
    ? { id: photo.printingId, oracleId: null, name: photo.name ?? '', setCode: photo.setCode ?? '', setName: photo.setName ?? '',
        collectorNumber: photo.collectorNumber ?? '', imageNormal: photo.imageNormal, finishes: photo.finishes }
    : null
}
