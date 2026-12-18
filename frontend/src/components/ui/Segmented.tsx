/** A row of mutually exclusive choices (a view switch, a time range). */
export function Segmented<T extends string | number>({ options, value, onChange, label }: {
  options: readonly (readonly [T, string])[]
  value: T
  onChange: (v: T) => void
  /** what is being chosen, for screen readers */
  label?: string
}) {
  return (
    <div className="seg" role="group" aria-label={label}>
      {options.map(([v, text]) => (
        <button key={String(v)} type="button" className={value === v ? 'on' : ''} aria-pressed={value === v}
                onClick={() => onChange(v)}>{text}</button>
      ))}
    </div>
  )
}
