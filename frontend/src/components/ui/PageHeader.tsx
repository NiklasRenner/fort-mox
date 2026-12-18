import { Link } from 'react-router'

/** Every page starts with this: title, a muted line saying what the page is for, and the page's actions on the right. */
export function PageHeader({ title, subtitle, back, actions }: {
  title: React.ReactNode
  subtitle?: React.ReactNode
  back?: { to: string; label: string }
  actions?: React.ReactNode
}) {
  return (
    <header className="page-head">
      <div className="page-head-text">
        {back && <Link to={back.to} className="back-link">← {back.label}</Link>}
        <h1>{title}</h1>
        {subtitle && <p className="muted">{subtitle}</p>}
      </div>
      {actions && <div className="page-head-actions">{actions}</div>}
    </header>
  )
}
