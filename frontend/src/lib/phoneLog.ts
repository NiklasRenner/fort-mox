/**
 * The live scanner's diary: what the phone did and what went wrong, with times. Kept on the phone (also across a
 * reload) and sent to the PC every few seconds, which appends it to data/scans/phone-log.txt. Sending is best
 * effort: what can't be sent now goes with the next batch.
 */
const KEY = 'vault.scan.phoneLog'
const MAX_LINES = 3000
const t0 = performance.now()
let pending: string[] = load()
let timer: ReturnType<typeof setInterval> | null = null
let sending = false

function load(): string[] {
  try { return JSON.parse(localStorage.getItem(KEY) ?? '[]') as string[] } catch { return [] }
}

function save() {
  try { localStorage.setItem(KEY, JSON.stringify(pending)) } catch { /* full: the lines are still in memory */ }
}

const fmt = (v: unknown) => (typeof v === 'number' ? String(Math.round(v)) : JSON.stringify(v))

/** One line: "<time> +<ms since load> <event> key=value …". */
export function phoneLog(event: string, data: Record<string, unknown> = {}) {
  const kv = Object.entries(data).filter(([, v]) => v !== undefined).map(([k, v]) => `${k}=${fmt(v)}`).join(' ')
  pending.push(`${new Date().toISOString()} +${Math.round(performance.now() - t0)} ${event}${kv ? ' ' + kv : ''}`)
  if (pending.length > MAX_LINES) pending = pending.slice(-MAX_LINES)
  save()
}

/** What an error was, for the log: its kind and message. */
export function errorInfo(e: unknown) {
  return e instanceof Error ? { error: e.name, message: e.message } : { error: String(e) }
}

async function flush() {
  if (sending || pending.length === 0) return
  sending = true
  const batch = pending.slice()
  const c = new AbortController()
  const t = setTimeout(() => c.abort(), 5000)
  try {
    const res = await fetch('/api/scans/live/log', { method: 'POST', headers: { 'Content-Type': 'text/plain' },
      body: batch.join('\n'), signal: c.signal })
    if (res.ok) {
      pending = pending.slice(batch.length)
      save()
    }
  } catch { /* try again next time */ } finally {
    clearTimeout(t)
    sending = false
  }
}

/** Starts sending (while the scanner is open). */
export function startPhoneLog() {
  if (!timer) {
    window.addEventListener('error', onError)
    window.addEventListener('unhandledrejection', onRejection)
    document.addEventListener('visibilitychange', onVisibility)
  }
  timer ??= setInterval(() => void flush(), 4000)
}

const onError = (e: ErrorEvent) => phoneLog('page error', { message: e.message, at: `${e.filename}:${e.lineno}` })
const onRejection = (e: PromiseRejectionEvent) => phoneLog('unhandled', errorInfo(e.reason))
const onVisibility = () => phoneLog(document.hidden ? 'page hidden' : 'page shown')

export function stopPhoneLog() {
  void flush()
  if (timer) clearInterval(timer)
  timer = null
  window.removeEventListener('error', onError)
  window.removeEventListener('unhandledrejection', onRejection)
  document.removeEventListener('visibilitychange', onVisibility)
}
