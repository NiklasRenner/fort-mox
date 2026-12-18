import type { CardSummary } from '../api/types'
import { useFlip } from '../lib/useFlip'
import CardImage from './CardImage'

/**
 * A double-faced card you can spin: drag sideways and it turns in 3D with your finger or mouse, and when you let
 * go it settles flat on whichever face is closer. A click, tap or Enter/Space flips it. (Only the grid tiles have a flip button.)
 */
export default function FlipCard({ card, front, back, foil, doubleFaced = true }: {
  card: CardSummary
  front: string | null
  back: string
  foil: boolean
  /** false: the back is the card's printed back, not a second face (no foil shine there either) */
  doubleFaced?: boolean
}) {
  const { angle, dragging, showingBack, flip, handlers } = useFlip(() => flip())

  return (
    <div className="flip-wrap">
      <div className={`flip ${dragging ? 'dragging' : ''}`} role="button" tabIndex={0}
           aria-label={`${card.name}: drag or press to turn the card over`} aria-pressed={showingBack}
           title={doubleFaced ? 'Click or drag to see the other face' : 'Click or drag to turn over'}
           {...handlers}
           onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); flip() } }}>
        <FlipFaces angle={angle}
                   front={<CardImage card={card} src={front} className="large" foil={foil} />}
                   back={<CardImage card={card} src={back} className="large" foil={foil && doubleFaced} />} />
      </div>
    </div>
  )
}

export function FlipFaces({ angle, front, back }: { angle: number; front: React.ReactNode; back: React.ReactNode }) {
  return (
    <div className="flip-inner" style={{ transform: `rotateY(${angle}deg)` }}>
      <div className="flip-face">{front}</div>
      <div className="flip-face back">{back}</div>
    </div>
  )
}
