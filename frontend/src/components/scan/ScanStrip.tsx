import type { LiveScanResult, ScanCard, ScanPhoto } from '../../api/types'
import { cachedImage } from '../../lib/images'

/** A picture taken in the scanner, and what became of it. */
export interface ScanRow {
  key: number
  thumb: string
  /** reading: sent, no answer yet */
  state: 'reading' | 'done' | 'error'
  /** the first try got lost; sent again */
  retrying?: boolean
  /** the same printing as the card before, without the card having left the frame: a second copy, or a double */
  again?: boolean
  error?: string
  live?: LiveScanResult
  photo?: ScanPhoto
  /** the card the scanner read */
  card?: ScanCard | null
}

/** The last few cards in the viewfinder, newest on the left: still reading, sure, check, or not recognised. */
export default function ScanStrip({ rows }: { rows: ScanRow[] }) {
  if (!rows.length) return null
  return (
    <ol className="live-strip" aria-label="Last cards">
      {rows.map((r) => {
        const v = r.live?.result.verdict
        const tone = r.state === 'reading' ? 'reading'
          : r.state === 'error' || !r.card ? 'bad' : v === 'SURE' && !(r.live?.result.printings?.length && !r.live.result.printingRead) ? 'good' : 'check'
        const label = r.state === 'reading' ? 'Reading…' : r.again ? `${r.card?.name}: same as the one before (a second copy?)`
          : r.card ? r.card.name : 'Not recognised: scan it again'
        return (
          <li key={r.key} className={`live-chip ${tone}`} title={label}>
            <img src={cachedImage(r.card?.imageNormal) ?? r.thumb} alt={label} />
            {r.again && <span>×2</span>}
          </li>
        )
      })}
    </ol>
  )
}
