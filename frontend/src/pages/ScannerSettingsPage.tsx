import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { api } from '../api/client'
import type { ScanSleeve } from '../api/types'
import IndexStatus from '../components/scan/IndexStatus'
import TrustHelp from '../components/scan/TrustHelp'
import { Field, PageHeader, Panel, Segmented } from '../components/ui'
import { SLEEVES } from '../lib/scanLabel'
import { SLEEVE_KEY } from '../lib/liveScan'

/** Settings > Scanner: the card index, the phone's certificate, and the scans kept as test data. */
export default function ScannerSettingsPage() {
  const overview = useQuery({ queryKey: ['scans', 0], queryFn: () => api.scans(0) })
  const [sleeve, setSleeve] = useState<ScanSleeve>(() => (localStorage.getItem(SLEEVE_KEY) as ScanSleeve) || 'none')
  const data = overview.data
  return (
    <div className="stack">
      <PageHeader title="Scanner" subtitle="What the card scanner needs, and what it keeps." />
      <IndexStatus always />
      <Panel title="Test data">
        <p className="small">
          {data ? <>{data.total.toLocaleString()} scanned photos are kept on the PC in <code>{data.folder}</code>, with what the
            scanner guessed and what you settled on, to test changes to recognition against.</> : '…'}
        </p>
        <Field label="Sleeve" hint="Saved with scans from this device from now on, to see whether sleeves hurt recognition. It doesn't change the result.">
          <Segmented label="Sleeve" value={sleeve} options={SLEEVES}
                     onChange={(v) => { setSleeve(v); localStorage.setItem(SLEEVE_KEY, v) }} />
        </Field>
      </Panel>
      <TrustHelp />
    </div>
  )
}
