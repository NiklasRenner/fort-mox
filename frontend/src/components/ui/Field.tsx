/**
 * A label above its control(s), with an optional hint below. Inputs and selects need no wrapper component: the
 * stylesheet gives every native input, select and textarea the same height, border and focus ring.
 */
export function Field({ label, hint, children, as: Tag = 'div' }: {
  label: React.ReactNode
  hint?: React.ReactNode
  children: React.ReactNode
  /** 'label' when it wraps a single input, so clicking the label focuses it */
  as?: 'div' | 'label'
}) {
  return (
    <Tag className="field">
      <span className="field-label">{label}</span>
      {children}
      {hint && <span className="field-hint">{hint}</span>}
    </Tag>
  )
}
