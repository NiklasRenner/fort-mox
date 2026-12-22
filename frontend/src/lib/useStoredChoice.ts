import { useState } from 'react'

/** A choice from a fixed list that the browser remembers (Group and Sort), falling back to the default. */
export function useStoredChoice<T extends string>(key: string, allowed: T[], fallback: T): [T, (v: T) => void] {
  const [value, setValue] = useState<T>(() => {
    try {
      const saved = localStorage.getItem(key) as T | null
      return saved !== null && allowed.includes(saved) ? saved : fallback
    } catch { return fallback }
  })
  const set = (v: T) => {
    setValue(v)
    try { localStorage.setItem(key, v) } catch { /* private mode: remembered for this visit only */ }
  }
  return [value, set]
}
