import { useEffect, useState } from 'react'

/** The width of an element in px, kept up to date as it resizes (0 until it is measured). */
export function useWidth(el: HTMLElement | null): number {
  const [width, setWidth] = useState(0)
  useEffect(() => {
    if (!el || typeof ResizeObserver === 'undefined') return
    // the observer also reports the first size right after observe()
    const observer = new ResizeObserver(([entry]) => setWidth(Math.round(entry.contentRect.width)))
    observer.observe(el)
    return () => observer.disconnect()
  }, [el])
  return width
}
