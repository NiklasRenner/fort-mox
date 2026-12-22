import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { api } from '../../api/client'
import type { ScanIndexStatus } from '../../api/types'
import { Button, Panel } from '../ui'

/**
 * The card index the scanner compares against: build, pause, progress. {@code always}: also when it's complete
 * (the settings page); elsewhere it only shows while there's something to do.
 */
export default function IndexStatus({ always = false }: { always?: boolean }) {
  const q = useQuery({
    queryKey: ['scan-index'],
    queryFn: api.scanIndex,
    refetchInterval: (query) => (query.state.data?.running ? 5000 : 30000),
  })
  const [busy, setBusy] = useState(false)
  const queryClient = useQueryClient()
  const s = q.data
  if (!s) return null
  const complete = s.indexed >= s.total && s.total > 0
  if (complete && !s.error && !always) return null
  async function act(f: () => Promise<ScanIndexStatus>) {
    setBusy(true)
    try { queryClient.setQueryData(['scan-index'], await f()) } finally { setBusy(false) }
  }
  const pct = s.total ? Math.floor((s.indexed / s.total) * 100) : 0
  return (
    <Panel title="Card index" tone={!s.enabled ? 'attention' : always ? undefined : 'box'}
           actions={complete ? undefined : s.running
             ? <Button size="sm" variant="ghost" disabled={busy} onClick={() => void act(api.pauseScanIndex)}>Pause</Button>
             : <Button size="sm" variant={s.indexed === 0 ? 'primary' : 'secondary'} disabled={busy}
                       onClick={() => void act(api.startScanIndex)}>{s.indexed === 0 ? 'Build index' : 'Resume'}</Button>}>
      <p className="small">
        {complete ? <>All {s.total.toLocaleString()} printings are indexed (front faces, and back faces of double-faced
          cards). New printings are added by themselves after Scryfall updates.</> : s.indexed === 0 && !s.running
          ? <>The scanner recognises a card by comparing it with every printing's picture. That needs a one-off index of
            about {s.total.toLocaleString()} printings, built on the PC in the background: roughly an hour, cards you own first.
            You can keep using the app (and scan) meanwhile, and stop the backend any time: it carries on where it was.</>
          : <>{s.indexed.toLocaleString()} of {s.total.toLocaleString()} printings indexed ({pct}%). {s.running ? s.phase : 'Paused.'}
            {s.etaMinutes != null && s.running && <> About {s.etaMinutes < 90 ? `${s.etaMinutes} min` : `${Math.round(s.etaMinutes / 60)} h`} left.</>}
            {' '}Cards not indexed yet can't be recognised.</>}
      </p>
      {s.running && <div className="live-progress"><div style={{ width: `${pct}%` }} /></div>}
      {s.error && <p className="down small">{s.error}</p>}
    </Panel>
  )
}
