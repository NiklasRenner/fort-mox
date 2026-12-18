export function Loading({ what = 'Loading' }: { what?: string }) {
  return <div className="loading"><span className="spinner" aria-hidden /> {what}…</div>
}

export function ErrorBox({ error }: { error: unknown }) {
  const message = error instanceof Error ? error.message : String(error)
  return (
    <div className="error">
      <strong>Something went wrong.</strong> {message}
    </div>
  )
}
