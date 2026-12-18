import { useEffect, useRef, useState } from 'react'
import { useDebounced } from './useDebounced'

/**
 * A text box whose value is mirrored into the URL once typing pauses (search as you type).
 *
 * The box is the source of truth while you type. The URL value is only pulled back into the box when it changed
 * from outside (back button, a link), never when it is one of our own writes arriving late. Router updates can
 * land after you've typed more, and treating them as outside changes used to overwrite what you typed
 * ("doom" became "do").
 */
export function useUrlSyncedInput(urlValue: string, write: (value: string) => void, delayMs = 300) {
  const [draft, setDraft] = useState(urlValue)
  const typed = useDebounced(draft.trim(), delayMs)
  const pendingWrites = useRef<string[]>([])

  useEffect(() => {
    // Compare with where the URL is heading, not where it is: an earlier write may still be on its way.
    const pending = pendingWrites.current
    if (typed === (pending.length ? pending[pending.length - 1] : urlValue)) return
    pending.push(typed)
    write(typed)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [typed])

  useEffect(() => {
    const ours = pendingWrites.current.indexOf(urlValue)
    if (ours >= 0) {
      pendingWrites.current.splice(0, ours + 1) // this write and any older ones it replaced have landed
      return
    }
    pendingWrites.current = []
    setDraft((current) => (current.trim() === urlValue ? current : urlValue))
  }, [urlValue])

  return [draft, setDraft] as const
}
