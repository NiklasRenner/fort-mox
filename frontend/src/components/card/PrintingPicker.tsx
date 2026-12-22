import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from '../../api/client'
import type { CardSummary } from '../../api/types'
import CardImage from '../CardImage'
import { ErrorBox, Loading } from '../Loading'

export default function PrintingPicker({ card, onDone }: { card: CardSummary; onDone: () => void }) {
  const qc = useQueryClient()
  const candidates = useQuery({ queryKey: ['candidates', card.idProduct], queryFn: () => api.linkCandidates(card.idProduct) })
  const pin = useMutation({
    mutationFn: (scryfallId: string) => api.pinLink(card.idProduct, scryfallId),
    onSuccess: () => { qc.invalidateQueries(); onDone() },
  })
  return (
    <section className="printings picker">
      <h2>Which printing is this? <span className="muted">Cardmarket calls it “{card.name}” in {card.setName ?? 'an unknown set'}</span></h2>
      <p className="muted small panel-intro">
        Pick the Scryfall printing that matches. Your pick is kept in your backup and wins over the automatic match,
        also after new catalog downloads. The current match is outlined.
      </p>
      {candidates.isLoading ? <Loading what="Finding printings" /> : candidates.error ? <ErrorBox error={candidates.error} /> : (
        candidates.data!.length === 0 ? <p className="muted">Scryfall has no card with this name.</p> : (
          <div className="strip wrap">
            {candidates.data!.map((c) => {
              const current = c.setCode === card.setCode && c.collectorNumber === card.collectorNumber
              return (
                <button key={c.id} className={`mini pick ${current ? 'current' : ''}`} disabled={pin.isPending}
                        onClick={() => pin.mutate(c.id)} title={`${c.setName} #${c.collectorNumber}`}>
                  <CardImage card={{ name: c.name, imageNormal: c.imageNormal, setName: c.setName }} />
                  <div className="mini-set">{c.setName}</div>
                  <div className="mini-price muted">
                    #{c.collectorNumber} · {c.releasedAt?.slice(0, 4)}{c.promo ? ' · promo' : ''}{c.borderColor && c.borderColor !== 'black' ? ` · ${c.borderColor}` : ''}
                  </div>
                </button>
              )
            })}
          </div>
        )
      )}
      {pin.error && <ErrorBox error={pin.error} />}
    </section>
  )
}
