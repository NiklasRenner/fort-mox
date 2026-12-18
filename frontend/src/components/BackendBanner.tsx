import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useSyncExternalStore } from 'react'
import { api, connectionState } from '../api/client'

/**
 * Tells you when the backend is starting or busy (imports, rebuilding card links) so a slow page doesn't look
 * broken. Pages keep working meanwhile; when the work finishes, everything shown is refreshed.
 */
export default function BackendBanner() {
  const connection = useSyncExternalStore(connectionState.subscribe, connectionState.get)
  const qc = useQueryClient()
  const status = useQuery({
    queryKey: ['status'],
    queryFn: api.status,
    refetchInterval: (q) => (q.state.data?.busy?.length ? 3000 : 15_000),
  })
  const busy = status.data?.busy ?? []

  // Busy -> idle: the data changed underneath the pages, so refetch what they show
  const wasBusy = useRef(false)
  useEffect(() => {
    if (wasBusy.current && busy.length === 0) qc.invalidateQueries({ predicate: (q) => q.queryKey[0] !== 'status' })
    wasBusy.current = busy.length > 0
  }, [busy.length, qc])

  if (connection === 'waiting') {
    return <div className="backend-banner" role="status"><span className="spinner" aria-hidden /> Waiting for the backend to start…</div>
  }
  if (busy.length === 0) return null
  return (
    <div className="backend-banner" role="status">
      <span className="spinner" aria-hidden /> Updating data: {busy[0]}{busy.length > 1 ? ` (+${busy.length - 1} more)` : ''}. Pages may be slow until it's done.
    </div>
  )
}
