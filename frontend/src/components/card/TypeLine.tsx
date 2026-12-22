import { Fragment } from 'react'

/** "Loyalty" or "Defense" before a lone number; power/toughness speaks for itself. */
function statName(type: string) {
  return /Planeswalker/.test(type) ? 'Loyalty ' : /Battle/.test(type) ? 'Defense ' : ''
}

/** The type line with each face's power/toughness, loyalty or defense after its type. */
export default function TypeLine({ typeLine, stats }: { typeLine: string; stats?: string | null }) {
  const values = stats?.split(' // ') ?? []
  return (
    <div className="type-line">
      {typeLine.split(' // ').map((type, i) => (
        <Fragment key={i}>
          {i > 0 && <span className="muted">{'//'}</span>}
          <span className="type-face">
            {type}
            {values[i] && (
              <span className="type-stat num" title={values[i].includes('/') ? 'Power / toughness' : undefined}>
                {!values[i].includes('/') && statName(type)}{values[i]}
              </span>
            )}
          </span>
        </Fragment>
      ))}
    </div>
  )
}
