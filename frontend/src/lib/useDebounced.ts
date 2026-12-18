import { useEffect, useState } from 'react'

/** Returns `value`, but only after it has stopped changing for `delayMs` (the usual search-as-you-type delay). */
export function useDebounced<T>(value: T, delayMs = 300): T {
  const [debounced, setDebounced] = useState(value)
  useEffect(() => {
    const t = setTimeout(() => setDebounced(value), delayMs)
    return () => clearTimeout(t)
  }, [value, delayMs])
  return debounced
}
