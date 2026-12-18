/**
 * A titled box for one group of content. The header row holds the title (with an optional count) on the left and
 * actions on the right. tone "attention" is for a panel that asks you to decide something.
 */
export function Panel({ title, count, actions, tone, className = '', children, as: Tag = 'section' }: {
  title?: React.ReactNode
  count?: number
  actions?: React.ReactNode
  tone?: 'attention'
  className?: string
  children?: React.ReactNode
  as?: 'section' | 'div'
}) {
  return (
    <Tag className={`panel ${tone ?? ''} ${className}`}>
      {(title || actions) && (
        <div className="panel-head">
          {title && <h2>{title}{count !== undefined && <span className="muted"> ({count})</span>}</h2>}
          {actions && <div className="panel-actions">{actions}</div>}
        </div>
      )}
      {children}
    </Tag>
  )
}

/** A titled part inside a panel. */
export function SubSection({ title, children }: { title: React.ReactNode; children: React.ReactNode }) {
  return (
    <div className="subsection">
      <h3>{title}</h3>
      {children}
    </div>
  )
}
