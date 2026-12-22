import type { DeckView } from '../../api/types'
import { averageManaValue, deckSize, manaCurve } from '../../lib/deck'
import { money } from '../../lib/format'

/** The deck's numbers on one line, with a small mana curve; `children` (the deck's actions) goes at its end. */
export default function DeckSummary({ view: { deck, summary, cards }, children }: { view: DeckView; children?: React.ReactNode }) {
  const target = deckSize(deck.format)
  const avg = averageManaValue(cards)
  const curve = manaCurve(cards)
  const max = Math.max(1, ...curve)
  return (
    <div className="deck-summary">
      <Fact label="Cards" value={<>{summary.cards}{target && <span className="muted">/{target}</span>}</>}
            sub={summary.maybe > 0 ? `${summary.maybe} maybe` : target && summary.cards !== target
              ? `${Math.abs(target - summary.cards)} ${summary.cards < target ? 'to go' : 'too many'}` : undefined} />
      <div className="fact deck-summary-curve" title="Mana curve of the non-land cards">
        <span className="fact-label">Curve</span>
        <span className="mini-curve" aria-hidden>
          {curve.map((n, i) => <span key={i} style={{ height: `${Math.max(2, (n / max) * 100)}%` }} />)}
        </span>
      </div>
      <Fact label="Avg mana value" value={avg === null ? '–' : avg.toFixed(2)} />
      <Fact label="Game changers" value={summary.gameChangers} />
      <Fact label="Value" value={money(summary.valueCents)} title="Today's value of the printings you picked" />
      {children}
    </div>
  )
}

function Fact({ label, value, sub, title }: { label: string; value: React.ReactNode; sub?: React.ReactNode; title?: string }) {
  return (
    <div className="fact" title={title}>
      <span className="fact-label">{label}</span>
      <span className="fact-value num">{value}</span>
      {sub && <span className="fact-sub">{sub}</span>}
    </div>
  )
}
