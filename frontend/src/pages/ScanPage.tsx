import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router'
import { api } from '../api/client'
import type { ScanSession } from '../api/types'
import IndexStatus from '../components/scan/IndexStatus'
import TrustHelp from '../components/scan/TrustHelp'
import PageArt from '../components/PageArt'
import { Button, ButtonLink, PageHeader, Panel } from '../components/ui'
import { dayTime, plural } from '../lib/format'
import { SCAN_ART } from '../lib/pageArt'
import { unlockScanAudio } from '../lib/scanAudio'
import { useTask } from '../lib/useTask'

/**
 * Scan: one box for the scan session (a deck, say): start one (with a name), continue the open one, or end it. Start
 * and Continue open the live scanner full screen. Scanned cards then wait under Add scanned cards.
 */
export default function ScanPage() {
  const waiting = useQuery({ queryKey: ['scans-to-add'], queryFn: api.scansToAdd }).data?.length ?? 0
  return (
    <div className="stack scan-hub">
      <PageArt {...SCAN_ART} tall />
      <PageHeader title="Scan" subtitle="Scan a pile of cards with the phone, then add them to your collection." />
      <IndexStatus />
      <SessionBox />
      <Panel title={waiting ? `${plural(waiting, 'card')} waiting` : 'No cards waiting'} tone="box"
             actions={<ButtonLink to="/scan/add">Add scanned cards</ButtonLink>}>
        <p className="muted small">Scanned cards wait here until you add them to your collection or a deck.</p>
      </Panel>
      <TrustHelp />
    </div>
  )
}

function SessionBox() {
  const qc = useQueryClient()
  const navigate = useNavigate()
  const q = useQuery({ queryKey: ['scan-session'], queryFn: api.currentScanSession })
  const [naming, setNaming] = useState(false)
  const [name, setName] = useState('')
  // ended here, or in the scanner (which comes back here with it)
  const [ended, setEnded] = useState<ScanSession | null>((useLocation().state as { ended?: ScanSession } | null)?.ended ?? null)
  const { busy, error, run: runTask } = useTask()
  const session = q.data ?? null

  const run = (change: () => Promise<unknown>) => void runTask(async () => {
    await change()
    await qc.invalidateQueries({ queryKey: ['scan-session'] })
    void qc.invalidateQueries({ queryKey: ['scan-sessions'] })
  })
  const open = () => {
    unlockScanAudio() // this tap is the one the phone needs before the scanner may make sounds
    void navigate('/scan/live')
  }
  const start = () => {
    unlockScanAudio()
    run(async () => {
      await api.startScanSession(name.trim() || undefined)
      setName('')
      setNaming(false)
      setEnded(null)
      void navigate('/scan/live')
    })
  }
  const end = () => session && run(async () => setEnded(await api.updateScanSession(session.id, { ended: true })))

  if (q.isPending) return <Panel title="Scan session" tone="box"><p className="muted">…</p></Panel>
  return (
    <Panel title={session && !naming ? session.name : naming ? 'New session' : 'Scan session'} tone="box">
      {session && !naming && (
        <>
          <p className="muted small">{plural(session.scanned, 'card')} · started {dayTime(session.startedAt)}</p>
          <div className="scan-session-actions">
            <Button variant="primary" size="lg" disabled={busy} onClick={open}>Continue</Button>
            <Button size="lg" disabled={busy} onClick={end}>End session</Button>
            <Button variant="ghost" disabled={busy} onClick={() => setNaming(true)}>New session</Button>
          </div>
        </>
      )}
      {naming && (
        <form className="scan-session-name" onSubmit={(e) => { e.preventDefault(); start() }}>
          <label className="field">
            <span className="field-label">Name</span>
            {/* the one thing to do here */}
            {/* eslint-disable-next-line jsx-a11y/no-autofocus */}
            <input autoFocus value={name} placeholder="e.g. Gix deck" enterKeyHint="go" onChange={(e) => setName(e.target.value)} />
          </label>
          <div className="scan-session-actions">
            <Button type="submit" variant="primary" size="lg" disabled={busy}>Start scanning</Button>
            <Button variant="ghost" disabled={busy} onClick={() => setNaming(false)}>Cancel</Button>
          </div>
          {session && <p className="muted small">“{session.name}” is ended first.</p>}
        </form>
      )}
      {!session && !naming && (
        <>
          {ended
            ? <p className="small">Ended “{ended.name}” ({plural(ended.scanned, 'card')}).{ended.scanned > 0 && <> <Link to={`/scan/add?sessions=${ended.id}`}>Add its cards</Link></>}</p>
            : <p className="muted small">One session per deck or pile, so they can be added one at a time.</p>}
          <div className="scan-session-actions">
            <Button variant="primary" size="lg" onClick={() => setNaming(true)}>Start session</Button>
          </div>
        </>
      )}
      {error && <p className="down small">{error}</p>}
    </Panel>
  )
}
