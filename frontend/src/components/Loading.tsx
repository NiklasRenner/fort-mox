import { errorText } from '../lib/errors'

export function Loading({ what = 'Loading' }: { what?: string }) {
  return <div className="loading"><span className="spinner" aria-hidden /> {what}…</div>
}

export function ErrorBox({ error }: { error: unknown }) {
  return (
    <div className="error">
      <strong>Something went wrong.</strong> {errorText(error)}
    </div>
  )
}
