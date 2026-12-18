import { afterEach, describe, expect, it, vi } from 'vitest'
import { api, connectionState, RETRY } from './client'

const ok = (body: unknown) => new Response(JSON.stringify(body), { status: 200 })

describe('request while the backend is starting', () => {
  const saved = { ...RETRY }
  afterEach(() => { Object.assign(RETRY, saved); vi.unstubAllGlobals() })

  it('waits and retries until the backend answers', async () => {
    RETRY.delaysMs = [1]
    const fetch = vi.fn()
      .mockRejectedValueOnce(new TypeError('connection refused'))
      .mockResolvedValueOnce(new Response('', { status: 502 })) // dev proxy: backend not listening yet
      .mockResolvedValueOnce(ok({ busy: [] }))
    vi.stubGlobal('fetch', fetch)
    const states: string[] = []
    const stop = connectionState.subscribe(() => states.push(connectionState.get()))

    await expect(api.status()).resolves.toEqual({ busy: [] })
    stop()
    expect(fetch).toHaveBeenCalledTimes(3)
    expect(states).toEqual(['waiting', 'ok'])
  })

  it('gives up with a clear message after a while', async () => {
    Object.assign(RETRY, { delaysMs: [1], giveUpAfterMs: 5 })
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('connection refused')))
    await expect(api.status()).rejects.toThrow("Can't reach the backend")
    expect(connectionState.get()).toBe('ok')
  })

  it('does not retry real errors', async () => {
    const fetch = vi.fn().mockResolvedValue(new Response(JSON.stringify({ message: 'No such card' }), { status: 404 }))
    vi.stubGlobal('fetch', fetch)
    await expect(api.card(1)).rejects.toThrow('No such card')
    expect(fetch).toHaveBeenCalledTimes(1)
  })
})
