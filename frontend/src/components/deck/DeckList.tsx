import { useMemo, useState } from 'react'
import type { DeckCard, DeckView } from '../../api/types'
import { BoltIcon } from '../icons'
import ManaCost from '../ManaCost'
import {
  columnCount, flowColumns, frontName, grouped, groupValue, problems, splitColumns, type CardGroup, type GroupBy,
  type SortBy,
} from '../../lib/deck'
import { money } from '../../lib/format'
import type { CardChange } from '../../lib/useDeck'
import { useWidth } from '../../lib/useWidth'

/** The groups in 1 to 3 columns, as many as the width allows. ↑ ↓ move between cards, + and − change copies, Delete removes. */
export default function DeckList({ view, groupBy, sortBy, selectedId, busyId, onSelect, onChange }: {
  view: DeckView; groupBy: GroupBy; sortBy: SortBy; selectedId: number | null; busyId: number | null
  onSelect: (id: number) => void; onChange: (cardId: number, ch: CardChange) => void
}) {
  const [box, setBox] = useState<HTMLDivElement | null>(null)
  const width = useWidth(box)
  const groups = useMemo(() => grouped(view.cards, groupBy, sortBy), [view.cards, groupBy, sortBy])
  // type groups stay whole in a column; without them the one big group runs on from column to column
  const columns = (groupBy === 'none' ? flowColumns : splitColumns)(groups, width ? columnCount(width) : 1)
  const order = groups.flatMap((g) => g.cards)

  const onKeyDown = (e: React.KeyboardEvent) => {
    if (e.altKey || e.ctrlKey || e.metaKey) return
    const at = order.findIndex((c) => c.id === selectedId)
    const card = order[at]
    const go = (i: number) => {
      const next = order[Math.max(0, Math.min(order.length - 1, i))]
      onSelect(next.id)
      box?.querySelector<HTMLElement>(`[data-card="${next.id}"]`)?.focus()
    }
    if (e.key === 'ArrowDown') go(at + 1)
    else if (e.key === 'ArrowUp') go(at - 1)
    else if (card && (e.key === '+' || e.key === '=')) onChange(card.id, { quantity: card.quantity + 1 })
    else if (card && e.key === '-' && card.quantity > 1) onChange(card.id, { quantity: card.quantity - 1 })
    else if (card && e.key === 'Delete') { onChange(card.id, { quantity: 0 }); if (order[at + 1] ?? order[at - 1]) go(order[at + 1] ? at + 1 : at - 1) }
    else return
    e.preventDefault()
  }

  return (
    <div className="deck-columns" ref={setBox} style={{ gridTemplateColumns: `repeat(${columns.length}, minmax(0, 1fr))` }} onKeyDown={onKeyDown}>
      {columns.map((col, i) => (
        <div key={i} className="deck-column">
          {col.map((g) => <DeckGroup key={g.group} group={g} format={view.deck.format} selectedId={selectedId} busyId={busyId} onSelect={onSelect} />)}
        </div>
      ))}
    </div>
  )
}

function DeckGroup({ group: g, format, selectedId, busyId, onSelect }: {
  group: CardGroup; format: string; selectedId: number | null; busyId: number | null; onSelect: (id: number) => void
}) {
  return (
    <section className="deck-group" aria-label={g.continued ? `${g.group}, continued` : `${g.group}, ${g.count}`}>
      <h2 className="deck-group-head">
        {g.continued
          ? <span className="muted">{g.group}, continued</span>
          : <><span>{g.group}</span><span className="num muted">{g.count}</span>
            <span className="num muted deck-group-value">{money(groupValue(g.whole ?? g.cards))}</span></>}
      </h2>
      {g.cards.map((c) => (
        <DeckRow key={c.id} card={c} format={format} selected={c.id === selectedId} busy={c.id === busyId} onSelect={onSelect} />
      ))}
    </section>
  )
}

/** One card: copies, name with its marks, cost, printing and price. The whole row is a button that opens the card. */
function DeckRow({ card: c, format, selected, busy, onSelect }: {
  card: DeckCard; format: string; selected: boolean; busy: boolean; onSelect: (id: number) => void
}) {
  const issues = problems(c, format)
  return (
    <button type="button" data-card={c.id} aria-pressed={selected}
            className={`deck-row ${selected ? 'selected' : ''} ${busy ? 'busy' : ''} ${c.owned === 0 ? 'missing' : ''}`}
            onClick={() => onSelect(c.id)}>
      <span className="deck-row-qty num">{c.quantity}</span>
      <span className="deck-row-name">
        <span className="clip-text">{frontName(c.name)}</span>
        <CardMarks card={c} issues={issues} />
      </span>
      <span className="deck-row-cost"><ManaCost cost={c.manaCost?.split(' // ')[0]} size={14} /></span>
      <span className="deck-row-set num">{c.setCode?.toUpperCase()} {c.collectorNumber}</span>
      <span className="deck-row-price num">
        {c.unitValueCents === null ? <span className="muted" title="Cardmarket has no price for this printing">–</span> : money(c.unitValueCents * c.quantity)}
      </span>
    </button>
  )
}

/**
 * Small icons after a card's name, each with its meaning in the tooltip and for screen readers: ✦ foil (blue, the
 * card page's foil star), ✧ etched foil, a bolt for the Commander game changer list, a ring when you own no copy and
 * ! when it breaks a rule of the format (in the accent colour: they want your attention).
 */
function CardMarks({ card: c, issues }: { card: DeckCard; issues: string[] }) {
  return (
    <span className="marks">
      {c.finish === 'foil' && <span className="mark foil" title="Foil" role="img" aria-label="Foil">✦</span>}
      {c.finish === 'etched' && <span className="mark foil" title="Etched foil" role="img" aria-label="Etched foil">✧</span>}
      {c.gameChanger && (
        <span className="mark" title="On the Commander game changer list" role="img" aria-label="Game changer">
          <BoltIcon />
        </span>
      )}
      {c.owned === 0 && <span className="mark attention" title="Not in your collection" role="img" aria-label="Missing">○</span>}
      {issues.length > 0 && <span className="mark attention" title={issues.join('\n')} role="img" aria-label={issues.join(', ')}>!</span>}
    </span>
  )
}
