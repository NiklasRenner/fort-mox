/** A row of mutually exclusive choices (a view switch, a time range). */
export function Segmented<T extends string | number>({ options, value, onChange, label, disabled }: {
  options: readonly (readonly [T, string])[]
  value: T
  onChange: (v: T) => void
  /** what is being chosen, for screen readers */
  label?: string
  /** options that can't be picked here (shown struck out, with the reason as tooltip) */
  disabled?: Partial<Record<T, string>>
}) {
  return (
    <div className="seg" role="group" aria-label={label}>
      {options.map(([v, text]) => {
        const off = disabled?.[v]
        return (
          <button key={String(v)} type="button" className={value === v ? 'on' : ''} aria-pressed={value === v}
                  disabled={!!off} title={off || undefined} onClick={() => onChange(v)}>{text}</button>
        )
      })}
    </div>
  )
}
