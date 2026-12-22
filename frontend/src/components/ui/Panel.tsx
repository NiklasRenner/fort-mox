/**
 * A titled group of content, straight on the page. The header row holds the title (with an optional count) on the left
 * and actions on the right. tone "box" puts it on the app's one see-through box, for something you work in (a form, a
 * tool, filters); "attention" is that box with an accent edge, for a panel that asks you to decide something.
 */
export function Panel({ title, count, actions, tone, className = '', children, id }: {
  title?: React.ReactNode
  count?: number
  actions?: React.ReactNode
  tone?: 'box' | 'attention'
  className?: string
  children?: React.ReactNode
  /** anchor for an in-page jump link */
  id?: string
}) {
  return (
    <section id={id} className={`panel ${tone ?? ''} ${className}`}>
      {(title || actions) && (
        <div className="panel-head">
          {title && <h2>{title}{count !== undefined && <span className="muted"> ({count})</span>}</h2>}
          {actions && <div className="panel-actions">{actions}</div>}
        </div>
      )}
      {children}
    </section>
  )
}
