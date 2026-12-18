// @vitest-environment jsdom
import { act, renderHook } from '@testing-library/react'
import { useState } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useUrlSyncedInput } from './useUrlSyncedInput'

/** A fake URL whose updates land `lagMs` late, like a router busy rendering results on a slow PC. */
function useLaggyUrl(initial: string, lagMs: number) {
  const [url, setUrl] = useState(initial)
  const write = (v: string) => { setTimeout(() => setUrl(v), lagMs) }
  return { url, write, setUrl }
}

function setup(initial: string, lagMs: number) {
  return renderHook(() => {
    const u = useLaggyUrl(initial, lagMs)
    const [draft, setDraft] = useUrlSyncedInput(u.url, u.write, 300)
    return { ...u, draft, setDraft }
  })
}

describe('useUrlSyncedInput', () => {
  beforeEach(() => { vi.useFakeTimers() })
  afterEach(() => { vi.useRealTimers() })

  const typeKeys = (r: ReturnType<typeof setup>['result'], keys: string[], gapMs: number) => {
    for (const k of keys) {
      act(() => r.current.setDraft((d) => (k === '⌫' ? d.slice(0, -1) : d + k)))
      act(() => { vi.advanceTimersByTime(gapMs) })
    }
  }

  it('never loses letters when URL updates arrive late', () => {
    for (const gap of [50, 150, 320, 400, 700]) {
      for (const lag of [0, 200, 500, 1200]) {
        const { result, unmount } = setup('doom', lag)
        // delete two letters and retype them, pausing between keys (the reported bug)
        typeKeys(result, ['⌫', '⌫', 'o', 'm'], gap)
        act(() => { vi.advanceTimersByTime(3000) })
        expect(result.current.draft, `gap ${gap} lag ${lag}`).toBe('doom')
        expect(result.current.url).toBe('doom')

        typeKeys(result, ['⌫', '⌫', '⌫', '⌫', 'd', 'o', 'o', 'm'], gap)
        act(() => { vi.advanceTimersByTime(3000) })
        expect(result.current.draft, `gap ${gap} lag ${lag}`).toBe('doom')
        unmount()
      }
    }
  })

  it('takes outside URL changes (back button, links) into the box', () => {
    const { result } = setup('bolt', 0)
    act(() => result.current.setUrl('doom'))
    expect(result.current.draft).toBe('doom')
  })
})
