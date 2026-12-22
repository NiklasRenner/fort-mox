import { useEffect, useState } from 'react'

/**
 * Phones: the deck and card pages are one column, with bottom sheets instead of side panels and add rows. Keep in step
 * with the 699px rules in styles.css.
 */
export const PHONE = '(max-width: 699px)'

/** Whether a CSS media query matches, kept up to date (false where there is no matchMedia, as in tests). */
export function useMedia(query: string): boolean {
  const get = () => typeof window !== 'undefined' && typeof window.matchMedia === 'function' && window.matchMedia(query).matches
  const [matches, setMatches] = useState(get)
  useEffect(() => {
    if (typeof window.matchMedia !== 'function') return
    const list = window.matchMedia(query)
    const on = () => setMatches(list.matches)
    on()
    list.addEventListener('change', on)
    return () => list.removeEventListener('change', on)
  }, [query])
  return matches
}
