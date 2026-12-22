import { useEffect, useLayoutEffect, useRef } from 'react'
import { useLocation, useNavigationType } from 'react-router'

/** How long a page that is still loading gets to grow back to where you were. */
const WAIT_MS = 3000

/**
 * Where the window is scrolled to when you move around: another page (or another card, or deck) starts at the top, and
 * the browser's back and forward return to where you were. A change within a page, such as a filter or a search that
 * only changes the address's query, never scrolls.
 */
export function useScrollPlace() {
  const { key, pathname } = useLocation()
  const type = useNavigationType()
  const places = useRef(new Map<string, number>())
  const here = useRef({ key, pathname })

  useEffect(() => {
    const remember = () => { places.current.set(here.current.key, window.scrollY) }
    window.addEventListener('scroll', remember, { passive: true })
    return () => window.removeEventListener('scroll', remember)
  }, [])

  useLayoutEffect(() => {
    const samePage = here.current.pathname === pathname
    if (samePage && here.current.key !== key) places.current.set(key, window.scrollY)
    here.current = { key, pathname }
    if (samePage) return
    if (type !== 'POP') { window.scrollTo(0, 0); return }
    return goBackTo(places.current.get(key) ?? 0)
  }, [key, pathname, type])
}

/** Scrolls there now, or as soon as the page is long enough, unless you start scrolling yourself first. */
function goBackTo(y: number) {
  window.scrollTo(0, y)
  if (typeof ResizeObserver === 'undefined' || Math.abs(window.scrollY - y) < 2) return
  const stop = () => {
    observer.disconnect()
    clearTimeout(timer)
    for (const e of ['wheel', 'touchstart', 'keydown', 'pointerdown']) window.removeEventListener(e, stop)
  }
  const observer = new ResizeObserver(() => {
    window.scrollTo(0, y)
    if (Math.abs(window.scrollY - y) < 2) stop()
  })
  const timer = setTimeout(stop, WAIT_MS)
  for (const e of ['wheel', 'touchstart', 'keydown', 'pointerdown']) window.addEventListener(e, stop, { passive: true })
  observer.observe(document.body)
  return stop
}
