import { useEffect, useState } from 'react'
import { cachedImage } from '../lib/images'

interface Look { focus?: string; tall?: boolean; glow?: boolean }

/**
 * Card art behind the top of a page, the app's only decoration: the art of whatever the page is about (a deck's
 * commander, the newest card, the first row of a list), or a fixed one from lib/pageArt. `focus` is the part of the
 * picture to keep in view; `tall` shows nearly all of it, for a page with little else on its right. `glow` leaves out
 * the picture and keeps only its colours, for a page that already shows the card itself. When the art changes, the new one fades in once it has loaded while the
 * old one fades out; while `src` is undefined (still loading, nothing found) the last one stays. Drawn by styles.css
 * "the page's art"; it sits behind everything in .shell.
 */
export default function PageArt({ src, ...look }: { src: string | null | undefined } & Look) {
  const url = cachedImage(src)
  const [shown, setShown] = useState<string | null>(null)
  const [leaving, setLeaving] = useState<string | null>(null)

  useEffect(() => {
    if (src === undefined || url === shown) return // undefined: not known yet, keep what is there
    const swap = () => { setLeaving(shown === url ? null : shown); setShown(url) }
    if (!url) { swap(); return }
    const image = new Image()
    image.onload = swap
    image.src = url
    return () => { image.onload = null }
  }, [src, url, shown])

  // one keyed list, so the layer that was shown stays the same element and can fade instead of vanishing
  return [leaving, shown].filter((u) => u !== null).map((u) => (
    <Layers key={u} url={u} {...look} leaving={u !== shown} onGone={() => setLeaving(null)} />
  ))
}

function Layers({ url, focus, tall, glow, leaving, onGone }: { url: string; leaving: boolean; onGone: () => void } & Look) {
  return (
    <div className={`page-art ${leaving ? 'leaving' : ''}`} aria-hidden onTransitionEnd={leaving ? onGone : undefined}
         style={{ '--art': `url("${url}")` } as React.CSSProperties}>
      <div className="page-art-glow" />
      {!glow && <div className={`page-art-picture ${tall ? 'tall' : ''}`} style={{ backgroundPosition: focus }} />}
      <div className="page-art-grain" />
    </div>
  )
}
