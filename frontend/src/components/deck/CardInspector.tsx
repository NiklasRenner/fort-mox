import { useQuery } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { api } from '../../api/client'
import type { DeckBoard, DeckCard, DeckFinish, DeckView } from '../../api/types'
import CardImage from '../CardImage'
import FlipButton from '../FlipButton'
import { FlipFaces } from '../FlipCard'
import { CloseIcon } from '../icons'
import { ErrorBox, Loading } from '../Loading'
import ManaCost from '../ManaCost'
import { Button, Carousel, Segmented } from '../ui'
import { problems } from '../../lib/deck'
import { money } from '../../lib/format'
import { FINISH_LABEL } from '../../lib/liveScan'
import type { CardChange } from '../../lib/useDeck'

/**
 * The card you clicked: its picture and facts, the printing carousel and finish, its board and copies, and Remove.
 * A side panel next to the list; on a phone a bottom sheet that is only there while a card is open.
 */
export default function CardInspector({ deck, card: c, open, busy, error, onClose, onChange }: {
  deck: DeckView; card: DeckCard; open: boolean; busy: boolean; error: Error | null
  onClose: () => void; onChange: (ch: CardChange) => void
}) {
  const issues = problems(c, deck.deck.format)
  const boards: [DeckBoard, string][] = [['main', 'Deck'], ['maybe', 'Maybe']]
  if (c.canBeCommander || c.board === 'commander') boards.splice(1, 0, ['commander', 'Commander'])
  const panel = useStickyTop()
  useEffect(() => {
    if (!open) return
    const esc = (e: KeyboardEvent) => { if (e.key === 'Escape') onClose() }
    document.addEventListener('keydown', esc)
    return () => document.removeEventListener('keydown', esc)
  }, [open, onClose])
  return (
    <>
      {open && <button type="button" className="sheet-backdrop" aria-label="Close card" onClick={onClose} />}
      <aside ref={panel} className={`deck-inspector ${open ? 'open' : ''} ${busy ? 'busy' : ''}`} aria-label={c.name}>
        <span className="sheet-grip" aria-hidden />
        <button type="button" className="sheet-x" aria-label="Close card" title="Close" onClick={onClose}>
          <CloseIcon />
        </button>
        <div className="inspector-card">
          <InspectorImage card={c} />
          <div className="inspector-facts">
            <h2 className="inspector-name">{c.name}</h2>
            <ManaCost cost={c.manaCost} size={15} />
            {c.typeLine && <span className="inspector-type">{c.typeLine}</span>}
            <span className="muted small num">{c.setName} · {c.setCode?.toUpperCase()} {c.collectorNumber}</span>
            <span className="inspector-price num">
              {c.unitValueCents === null ? <span className="muted" title="Cardmarket has no price for this printing">No price</span> : money(c.unitValueCents)}
              {c.quantity > 1 && c.unitValueCents !== null && <span className="muted small"> × {c.quantity}</span>}
            </span>
            <span className={`small ${c.owned === 0 ? 'attention-text' : 'muted'}`}>
              {c.owned === 0 ? 'Not in your collection' : `You own ${c.owned} · this printing ${c.ownedPrinting}`}
            </span>
            {issues.map((i) => <span key={i} className="small attention-text">! {i}</span>)}
            {c.idProduct && <Link to={`/card/${c.idProduct}`} className="inspector-link small">Open card page →</Link>}
          </div>
        </div>
        <PrintingPicker card={c} onPick={(scryfallId, finish) => onChange({ scryfallId, finish })} />
        <div className="inspector-controls">
          <span className="fact-label">Board</span>
          <Segmented label="Board" value={c.board} options={boards} onChange={(board) => onChange({ board })} />
          <span className="fact-label">Copies</span>
          <span className="inspector-qty">
            <Button size="sm" aria-label="One copy fewer" disabled={c.quantity <= 1} onClick={() => onChange({ quantity: c.quantity - 1 })}>−</Button>
            <QtyInput key={c.quantity} value={c.quantity} onChange={(quantity) => onChange({ quantity })} />
            <Button size="sm" aria-label="One copy more" onClick={() => onChange({ quantity: c.quantity + 1 })}>+</Button>
            <Button size="sm" variant="ghost" className="inspector-remove" onClick={() => onChange({ quantity: 0 })}>Remove</Button>
          </span>
        </div>
        {error && <ErrorBox error={error} />}
        <p className="inspector-keys muted small">In the list: ↑ ↓ move · + − copies · Delete removes</p>
      </aside>
    </>
  )
}

/** The card's picture; a double-faced card gets the same turn-over button as the search tiles. */
function InspectorImage({ card: c }: { card: DeckCard }) {
  const [back, setBack] = useState(false)
  const foil = c.finish !== 'nonfoil'
  const face = { name: c.name, imageNormal: c.imageNormal, setName: c.setName }
  if (!c.imageBack) return <CardImage card={face} foil={foil} />
  return (
    <div className="tile-art inspector-art">
      <div className="tile-flip">
        <FlipFaces angle={back ? 180 : 0} front={<CardImage card={face} foil={foil} />}
                   back={<CardImage card={face} src={c.imageBack} foil={foil} />} />
      </div>
      <FlipButton showingBack={back} onFlip={() => setBack(!back)} label={`${c.name}: ${back ? 'show front' : 'show back'}`} />
    </div>
  )
}

/** Every paper printing of the card; picking one keeps the finish if that printing has it. */
function PrintingPicker({ card, onPick }: { card: DeckCard; onPick: (scryfallId: string, finish: DeckFinish) => void }) {
  const printings = useQuery({
    queryKey: ['deck-printings', card.oracleId],
    queryFn: () => api.deckPrintings(card.oracleId!),
    enabled: card.oracleId !== null,
  })
  const [finish, setFinish] = useState<DeckFinish>(card.finish)
  const finishes = (card.finishes.length ? card.finishes : ['nonfoil']) as DeckFinish[]
  return (
    <div className="deck-picker">
      <div className="inspector-controls">
        <span className="fact-label">Finish</span>
        {finishes.length === 1
          ? <span className="small">{FINISH_LABEL[finishes[0]]} only</span>
          : <Segmented label="Finish" value={finish} options={finishes.map((f) => [f, FINISH_LABEL[f]] as const)}
                       onChange={(f) => { setFinish(f); if (f !== card.finish) onPick(card.scryfallId, f) }} />}
      </div>
      <span className="fact-label">Printing{printings.data ? ` · ${printings.data.length}` : ''}</span>
      {printings.isLoading && <Loading />}
      {printings.data && (
        <Carousel label="Printings">
          {printings.data.map((p) => {
            const has = (p.finishes ?? 'nonfoil').split(',') as DeckFinish[]
            return (
              <button key={p.id} type="button" className={`mini pick ${p.id === card.scryfallId ? 'current' : ''}`}
                      title={`${p.setName}, ${p.setCode.toUpperCase()} ${p.collectorNumber}`}
                      onClick={() => onPick(p.id, has.includes(finish) ? finish : has[0])}>
                <CardImage card={{ name: p.name, imageNormal: p.imageNormal, setName: p.setName }} />
                <span className="mini-set">{p.setCode.toUpperCase()} {p.collectorNumber}</span>
              </button>
            )
          })}
        </Carousel>
      )}
    </div>
  )
}

/** Copies of one card, saved when you leave the box or press Enter (0 removes the card). Keyed by the quantity, so a saved change resets it. */
function QtyInput({ value, onChange }: { value: number; onChange: (q: number) => void }) {
  const [text, setText] = useState(String(value))
  const commit = () => {
    const q = Number(text)
    if (text.trim() === '' || !Number.isInteger(q) || q < 0) setText(String(value))
    else if (q !== value) onChange(q)
  }
  return (
    <input type="number" min={0} value={text} aria-label="Copies" className="qty-input"
           onChange={(e) => setText(e.target.value)} onBlur={commit}
           onKeyDown={(e) => { if (e.key === 'Enter') (e.target as HTMLInputElement).blur() }} />
  )
}

/**
 * Keeps the side panel in view without a scrollbar of its own. It sticks under the top bar; when it is taller than the
 * window, its sticky top goes negative by the difference, so scrolling the page first brings its bottom into view and
 * then it stays put (an inner scrollbar was what showed at high screen scaling). Sets --sticky-top on the element.
 */
function useStickyTop() {
  const ref = useRef<HTMLElement>(null)
  useEffect(() => {
    const el = ref.current
    if (!el) return
    const update = () => {
      const bar = parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--topbar-h')) || 60
      const gap = 16
      el.style.setProperty('--sticky-top', `${Math.min(bar + gap, window.innerHeight - el.offsetHeight - gap)}px`)
    }
    update()
    window.addEventListener('resize', update)
    const observer = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(update)
    observer?.observe(el)
    return () => { window.removeEventListener('resize', update); observer?.disconnect() }
  }, [])
  return ref
}
