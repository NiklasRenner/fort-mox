import { useMutation, useQueryClient } from '@tanstack/react-query'
import { api } from '../../api/client'
import type { CardSummary } from '../../api/types'
import { Button } from '../ui'
import { linkMethodInfo } from '../../lib/linkMethod'

/**
 * Says how we know which card this Cardmarket product is, and lets you correct it. A sure match only gets a quiet
 * "Wrong printing?" link (the reason is in its tooltip); an unsure one keeps a visible note, since the art may be off.
 */
export default function IdentityNote({ card, picking, onPick }: { card: CardSummary; picking: boolean; onPick: () => void }) {
  const qc = useQueryClient()
  const info = linkMethodInfo[card.linkMethod] ?? linkMethodInfo.NONE
  const unpin = useMutation({
    mutationFn: () => api.unpinLink(card.idProduct),
    onSuccess: () => qc.invalidateQueries(),
  })
  if (card.linkMethod === 'WITHDRAWN') return null
  const why = `${info.label}: ${card.linkNote ?? info.explain}`
  if (card.linkMethod === 'MANUAL') {
    return (
      <div className="identity-quiet" title={why}>
        <span>Printing pinned by you</span>
        <button className="link-btn" onClick={onPick}>{picking ? 'Close picker' : 'Change'}</button>
        <button className="link-btn" disabled={unpin.isPending} onClick={() => unpin.mutate()}>Undo</button>
      </div>
    )
  }
  if (card.linkCertain) {
    return (
      <div className="identity-quiet">
        <button className="link-btn" onClick={onPick} title={why}>{picking ? 'Close picker' : 'Wrong printing?'}</button>
      </div>
    )
  }
  return (
    <div className="identity variant-note small">
      <div><strong>{info.label}.</strong> {card.linkNote ?? info.explain}</div>
      <div className="muted">The art may not be this exact version, so check Cardmarket. Prices and history are for this product.</div>
      <div><Button size="sm" onClick={onPick}>{picking ? 'Close picker' : 'Pick the right printing'}</Button></div>
    </div>
  )
}
