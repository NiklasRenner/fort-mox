import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen } from '@testing-library/react'
import { MemoryRouter, useLocation } from 'react-router'
import { afterEach, vi } from 'vitest'
import App from '../App'

/** What the fake backend answers, by "METHOD /path" (without /api and the query). A function is called for each request. */
export type Answers = Record<string, unknown>
interface Sent { method: string; path: string; query: URLSearchParams; body: unknown }

/** An answer that isn't 200, with the backend's message. */
export class Refusal {
  status: number
  message: string
  constructor(status: number, message: string) {
    this.status = status
    this.message = message
  }
}

afterEach(() => {
  cleanup()
  localStorage.clear()
  vi.unstubAllGlobals()
})

/**
 * Opens the whole app at an address, on a fake backend, as a desktop or a phone. A request that has no answer gets a
 * 404 "no answer for ...", which the page shows.
 */
export function openApp(address: string, answers: Answers, { phone = false } = {}) {
  const sent: Sent[] = []
  const known: Answers = { 'GET /status': { busy: [] }, 'GET /cards/tags': [], ...answers }
  vi.stubGlobal('fetch', async (url: string, init?: RequestInit) => {
    const { pathname, searchParams } = new URL(url, 'http://localhost')
    const method = init?.method ?? 'GET'
    const path = pathname.replace(/^\/api/, '')
    sent.push({ method, path, query: searchParams, body: typeof init?.body === 'string' ? JSON.parse(init.body) : undefined })
    const key = `${method} ${path}`
    const found = key in known ? known[key] : new Refusal(404, `no answer for ${key}`)
    const answer: unknown = typeof found === 'function' ? found() : found
    if (answer instanceof Refusal) return new Response(JSON.stringify({ message: answer.message }), { status: answer.status })
    if (answer === undefined) return new Response(null, { status: 204 })
    return new Response(typeof answer === 'string' ? answer : JSON.stringify(answer))
  })
  const scrolls: number[] = []
  vi.stubGlobal('scrollTo', (_x: number, y: number) => { scrolls.push(y) })
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: phone && query.includes('max-width'), media: query, addEventListener() {}, removeEventListener() {},
  }))
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <MemoryRouter initialEntries={[address]}>
        <App />
        <Address />
      </MemoryRouter>
    </QueryClientProvider>,
  )
  return {
    /** the queries of the GETs sent to a path, oldest first */
    asked: (path: string) => sent.filter((s) => s.method === 'GET' && s.path === path).map((s) => Object.fromEntries(s.query)),
    /** everything sent that changes something, as ["METHOD /path", body] */
    changes: () => sent.filter((s) => s.method !== 'GET').map((s) => [`${s.method} ${s.path}`, s.body]),
    /** where the page was told to scroll to, oldest first */
    scrolls,
    /** where the app is now */
    address: () => screen.getByTestId('address').textContent,
  }
}

function Address() {
  const { pathname, search } = useLocation()
  return <i data-testid="address">{pathname + search}</i>
}

/** An element's text with every kind of space made plain. */
export const textOf = (el: Element) => (el.textContent ?? '').replace(/\s+/g, ' ').trim()
