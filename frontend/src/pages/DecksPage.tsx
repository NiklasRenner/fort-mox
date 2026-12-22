import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useNavigate } from 'react-router'
import { api } from '../api/client'
import type { DeckView } from '../api/types'
import { ErrorBox, Loading } from '../components/Loading'
import ManaCost from '../components/ManaCost'
import PageArt from '../components/PageArt'
import { Button, ButtonLink, PageHeader } from '../components/ui'
import { deckSize, formatLabel, identityCost } from '../lib/deck'
import { date, money } from '../lib/format'
import { cachedImage } from '../lib/images'
import { DECKS_ART } from '../lib/pageArt'

/** Your decks, newest change first. */
export default function DecksPage() {
  const decks = useQuery({ queryKey: ['decks'], queryFn: api.decks })
  const navigate = useNavigate()
  const qc = useQueryClient()
  const create = useMutation({
    mutationFn: () => api.createDeck({ name: 'Untitled deck' }),
    onSuccess: ({ id }) => {
      qc.invalidateQueries({ queryKey: ['decks'] })
      navigate(`/decks/${id}`)
    },
  })

  return (
    <div className="stack">
      <PageArt {...DECKS_ART} />
      <PageHeader title="Decks" subtitle="Build decks from any card, see what you already own, and move them to and from Moxfield."
                  actions={<>
                    <ButtonLink to="/decks/import">Import from Moxfield</ButtonLink>
                    <Button variant="primary" onClick={() => create.mutate()} disabled={create.isPending}>New deck</Button>
                  </>} />
      {create.error && <ErrorBox error={create.error} />}
      {decks.isLoading && <Loading />}
      {decks.error && <ErrorBox error={decks.error} />}
      {decks.data?.length === 0 && (
        <div className="hero-empty">
          <h2>No decks yet</h2>
          <p>Start an empty deck, or paste a deck list exported from Moxfield (Export → Copy plain text).</p>
          <ButtonLink to="/decks/import" variant="primary">Import from Moxfield</ButtonLink>
        </div>
      )}
      {decks.data && decks.data.length > 0 && (
        <div className="deck-grid">
          {decks.data.map((d) => <DeckTile key={d.deck.id} view={d} />)}
        </div>
      )}
    </div>
  )
}

function DeckTile({ view: { deck, summary } }: { view: DeckView }) {
  const art = cachedImage(summary.commanderArt)
  const target = deckSize(deck.format)
  return (
    <Link to={`/decks/${deck.id}`} className="deck-tile">
      <div className="deck-tile-art">
        {art ? <img src={art} alt="" loading="lazy" /> : <span className="muted small">No cards yet</span>}
      </div>
      <div className="deck-tile-body">
        <div className="deck-tile-name">
          <span>{deck.name}</span>
          <ManaCost cost={identityCost(summary.colorIdentity)} size={14} />
        </div>
        <div className="muted small ellipsis">{summary.commanders.join(' & ') || formatLabel(deck.format)}</div>
        <div className="deck-tile-facts">
          <span className="num">{summary.cards}{target && `/${target}`} cards</span>
          <span className="num">{money(summary.valueCents, { short: true })}</span>
          <span className="num" title="Copies your collection has (any printing)">
            {summary.cards === 0 ? 0 : Math.round((summary.ownedCards / summary.cards) * 100)}% owned
          </span>
        </div>
        <div className="muted small">Changed {date(deck.updatedAt)}</div>
      </div>
    </Link>
  )
}
