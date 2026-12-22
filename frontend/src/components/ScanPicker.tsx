import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { api } from '../api/client'
import type { ScanCandidate, ScanCard } from '../api/types'
import { useDebounced } from '../lib/useDebounced'
import CardImage from './CardImage'

/** The recogniser's other candidates, then a search over every printing. */
export default function ScanPicker({ suggestions, current, onPick }: {
  suggestions: ScanCandidate[]; current: ScanCard | null; onPick: (c: ScanCard) => void
}) {
  const [q, setQ] = useState(current?.name ?? '')
  const typed = useDebounced(q.trim())
  const results = useQuery({
    queryKey: ['live-scan-search', typed],
    queryFn: async () => (await api.search({ q: typed, unique: false, limit: 24 })).cards.filter((c) => c.printingId),
    enabled: typed.length >= 2,
  })
  const seen = new Set<string>()
  const options: ScanCard[] = []
  for (const s of suggestions) if (!seen.has(s.card.id)) { seen.add(s.card.id); options.push(s.card) }
  for (const c of results.data ?? []) {
    if (!c.printingId || seen.has(c.printingId)) continue
    seen.add(c.printingId)
    options.push({ id: c.printingId, oracleId: null, name: c.name, setCode: c.setCode ?? '', setName: c.setName ?? '',
      collectorNumber: c.collectorNumber ?? '', imageNormal: c.imageNormal, finishes: null })
  }
  return (
    <div className="live-picker">
      <input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Card name…" aria-label="Find the card" />
      <ul>
        {options.slice(0, 24).map((c) => (
          <li key={c.id}>
            <button type="button" className={c.id === current?.id ? 'on' : ''} onClick={() => onPick(c)}
                    title={`${c.name} · ${c.setName} #${c.collectorNumber}`}>
              <CardImage card={{ name: c.name, imageNormal: c.imageNormal, setName: c.setName }} />
              <span className="small">{c.setCode.toUpperCase()} #{c.collectorNumber}</span>
            </button>
          </li>
        ))}
      </ul>
      {results.isFetching && <div className="searching" />}
    </div>
  )
}

