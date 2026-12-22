import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { useParams } from 'react-router'
import { api } from '../api/client'
import AddCard from '../components/deck/AddCard'
import CardInspector from '../components/deck/CardInspector'
import DeckActions, { type DeckTool } from '../components/deck/DeckActions'
import DeckHeader from '../components/deck/DeckHeader'
import DeckList from '../components/deck/DeckList'
import DeckStats from '../components/deck/DeckStats'
import DeckSummary from '../components/deck/DeckSummary'
import { ExportPanel, ImportPanel } from '../components/deck/DeckTools'
import { ErrorBox, Loading } from '../components/Loading'
import PageArt from '../components/PageArt'
import { Segmented } from '../components/ui'
import { GROUP_BY, SORT_BY, type GroupBy, type SortBy } from '../lib/deck'
import { useCardChange } from '../lib/useDeck'
import { useStoredChoice } from '../lib/useStoredChoice'

/**
 * One deck. The list shows every card in its type group, the groups side by side in as many columns as fit; clicking
 * a card opens it in the side panel (a bottom sheet on a phone), where its printing, finish, board and copies change.
 * Editing lives there once instead of on every row, so the rows stay short. Layout rules: docs in styles.css "decks".
 */
export default function DeckPage() {
  const id = Number(useParams().id)
  const deck = useQuery({ queryKey: ['deck', id], queryFn: () => api.deck(id) })
  const [selectedId, setSelectedId] = useState<number | null>(null)
  const [tool, setTool] = useState<DeckTool | null>(null)
  const [stats, setStats] = useState(false)
  const [groupBy, setGroupBy] = useStoredChoice<GroupBy>('deck.groupBy', GROUP_BY.map(([v]) => v), 'type')
  const [sortBy, setSortBy] = useStoredChoice<SortBy>('deck.sortBy', SORT_BY.map(([v]) => v), 'name')
  const change = useCardChange(id)

  if (deck.isLoading) return <Loading what="Shuffling up" />
  if (deck.error) return <ErrorBox error={deck.error} />
  if (!deck.data) return null
  const view = deck.data
  const selected = view.cards.find((c) => c.id === selectedId) ?? null
  // with nothing picked the side panel shows the commander (a phone shows no sheet until you tap a card)
  const shown = selected ?? view.cards.find((c) => c.board === 'commander') ?? view.cards[0] ?? null

  return (
    <div className={`deck-page ${stats ? 'stats-on' : ''}`}>
      <PageArt src={view.summary.commanderArt} artist={view.summary.commanderArtist} />
      <DeckHeader view={view} />
      <DeckSummary view={view}>
        <DeckActions deckId={id} tool={tool} setTool={setTool} stats={stats} setStats={setStats} />
      </DeckSummary>
      {tool === 'export' && <ExportPanel deckId={id} onClose={() => setTool(null)} />}
      {tool === 'import' && <ImportPanel deckId={id} onClose={() => setTool(null)} />}
      <div className="deck-tabs">
        <Segmented label="Show" value={stats ? 'stats' : 'cards'} onChange={(v) => setStats(v === 'stats')}
                   options={[['cards', `Cards ${view.summary.cards}`], ['stats', 'Stats']]} />
      </div>
      {stats && <DeckStats view={view} />}
      <div className="deck-work">
        <div className="deck-main">
          <div className="deck-toolbar">
            <AddCard deckId={id} onAdded={setSelectedId} />
            <label className="deck-choice"><span>Group</span>
              <select value={groupBy} onChange={(e) => setGroupBy(e.target.value as GroupBy)}>
                {GROUP_BY.map(([v, label]) => <option key={v} value={v}>{label}</option>)}
              </select>
            </label>
            <label className="deck-choice"><span>Sort</span>
              <select value={sortBy} onChange={(e) => setSortBy(e.target.value as SortBy)}>
                {SORT_BY.map(([v, label]) => <option key={v} value={v}>{label}</option>)}
              </select>
            </label>
          </div>
          {view.cards.length === 0
            ? <p className="empty">No cards yet. Search above to add some, or import a list.</p>
            : <DeckList view={view} groupBy={groupBy} sortBy={sortBy} selectedId={shown?.id ?? null}
                        busyId={change.isPending ? change.variables?.at(-1)?.cardId ?? null : null}
                        onSelect={setSelectedId} onChange={(cardId, ch) => change.mutate([{ cardId, ch }])} />}
        </div>
        {shown && (
          <CardInspector key={shown.id} deck={view} card={shown} open={selected !== null} busy={change.isPending}
                         error={change.error} onClose={() => setSelectedId(null)}
                         onChange={(ch) => {
                           // a deck has one commander: the one it had goes back into the deck
                           const out = ch.board === 'commander'
                             ? view.cards.filter((c) => c.board === 'commander' && c.id !== shown.id).map((c) => ({ cardId: c.id, ch: { board: 'main' as const } }))
                             : []
                           change.mutate([...out, { cardId: shown.id, ch }])
                           if (ch.quantity === 0) setSelectedId(null)
                         }} />
        )}
      </div>
    </div>
  )
}
