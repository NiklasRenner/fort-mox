import { Link } from 'react-router'
import type { DeckCard, DeckView } from '../../api/types'
import { Panel } from '../ui'
import { averageManaValue, deckTerm, frontName, manaCurve, ownership, typeCounts } from '../../lib/deck'
import { money } from '../../lib/format'

/** The full curve, how many cards of each type (other faces too), and what you own of the deck. */
export default function DeckStats({ view }: { view: DeckView }) {
  const { summary, cards } = view
  const types = typeCounts(cards)
  const most = Math.max(1, ...types.map((t) => t.withBacks))
  const missing = cards.filter((c) => c.board !== 'maybe' && c.owned === 0)
    .sort((a, b) => (b.unitValueCents ?? 0) * b.quantity - (a.unitValueCents ?? 0) * a.quantity)
  const own = ownership(cards)
  return (
    <div className="deck-stats">
      <ManaCurve cards={cards} />
      <Panel title="Card types" className="deck-stat-panel">
        <div className="type-bars">
          {types.map((t) => (
            <div key={t.group} className="type-bar" title={t.withBacks > t.count ? `${t.count} by the front face, ${t.withBacks} counting the other face of double-faced cards` : undefined}>
              <span>{t.group}</span>
              <span className="type-bar-track">
                <span style={{ width: `${(t.count / most) * 100}%` }} />
                {t.withBacks > t.count && <span className="back" style={{ width: `${((t.withBacks - t.count) / most) * 100}%` }} />}
              </span>
              <span className="num">{t.count}{t.withBacks > t.count && <span className="muted"> ({t.withBacks})</span>}</span>
            </div>
          ))}
        </div>
        {types.some((t) => t.withBacks > t.count) && <p className="muted small">In brackets and lighter: counting the back faces of double-faced cards too.</p>}
      </Panel>
      <Panel title="Your collection" className="deck-stat-panel">
        <div className="own-bars">
          <OwnBar label="Any printing" have={own.anyPrinting} of={own.cards} title="Copies you own of each card, in whatever printing" />
          <OwnBar label="This printing" have={own.exactPrinting} of={own.cards} title="Copies you own of the very printing the deck names, either finish" />
        </div>
        <p className="muted small">{own.anyPrinting === own.cards
          ? own.exactPrinting === own.cards ? 'You own every card in the printing the deck names.' : 'You own every card, some in another printing.'
          : `${own.cards - own.anyPrinting} missing in any printing, ${money(summary.missingValueCents)} to complete.`}</p>
        {own.anyPrinting < own.cards && (
          <Link className="small" to={`/search?q=${encodeURIComponent(`${deckTerm(view.deck)} !is:ownedcard`)}`}>Show the missing cards in search →</Link>
        )}
        {missing.length > 0 && (
          <div className="top-cards">
            {missing.slice(0, 6).map((c) => (
              <div key={c.id}><span className="clip-text">{frontName(c.name)}</span><span className="num">{c.unitValueCents === null ? '–' : money(c.unitValueCents * c.quantity)}</span></div>
            ))}
            {missing.length > 6 && <span className="muted small">and {missing.length - 6} more</span>}
          </div>
        )}
      </Panel>
    </div>
  )
}

function OwnBar({ label, have, of, title }: { label: string; have: number; of: number; title: string }) {
  return (
    <div className="type-bar own-bar" title={title}>
      <span>{label}</span>
      <span className="type-bar-track"><span style={{ width: `${of ? (have / of) * 100 : 0}%` }} /></span>
      <span className="num">{have}<span className="muted">/{of}</span></span>
    </div>
  )
}

function ManaCurve({ cards }: { cards: DeckCard[] }) {
  const curve = manaCurve(cards)
  const max = Math.max(1, ...curve)
  const avg = averageManaValue(cards)
  return (
    <Panel title="Mana curve" className="deck-stat-panel">
      <div className="curve" role="img" aria-label={`Mana curve: ${curve.join(', ')}`}>
        {curve.map((n, i) => (
          <div key={i} className="curve-col">
            <span className="num small">{n || ''}</span>
            <div className="curve-bar" style={{ height: `${(n / max) * 100}%` }} />
            <span className="muted small">{i === 7 ? '7+' : i}</span>
          </div>
        ))}
      </div>
      <p className="muted small">Non-land cards in the deck, by mana value{avg !== null && `. Average ${avg.toFixed(2)}`}.</p>
    </Panel>
  )
}
