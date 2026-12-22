import TipMark from './TipMark'

/**
 * The deck list's foil star (✦, ✧ for etched) after the name on a card tile. Which foil it is ("Dragon scale foil")
 * shows in its bubble.
 */
export default function FoilMark({ name, etched }: { name: string; etched: boolean }) {
  return (
    <TipMark tip={name} className="foil-mark">
      <span className="mark foil" aria-hidden>{etched ? '✧' : '✦'}</span>
    </TipMark>
  )
}
