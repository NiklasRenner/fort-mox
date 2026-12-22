import { useEffect, useState } from 'react'
import { artColor } from '../lib/artColor'
import { cachedImage } from '../lib/images'
import TipMark from './TipMark'

interface Look { focus?: string; tall?: boolean; colorOnly?: boolean }
interface Art { url: string; artist?: string | null; color: string | null }

/**
 * Card art behind the top of a page, the app's only decoration: the art of whatever the page is about (a deck's
 * commander, the newest card, the first row of a list), or a fixed one from lib/pageArt. `focus` is the part of the
 * picture to keep in view; `tall` shows nearly all of it, for a page with little else on its right. `colorOnly` leaves
 * out the picture and keeps only its colour, for a page that already shows the card itself. Art without the whole card
 * must name its artist (Scryfall's image rules), so a small brush at the top right says who made it. When the art changes, the new one
 * fades in once it has loaded while the old one fades out; while `src` is undefined (still loading, nothing found) the
 * last one stays. Drawn by styles.css "the page's art"; it sits behind everything in .shell.
 */
export default function PageArt({ src, artist, ...look }: { src: string | null | undefined; artist?: string | null } & Look) {
  const url = cachedImage(src)
  const [shown, setShown] = useState<Art | null>(null)
  const [leaving, setLeaving] = useState<Art | null>(null)

  useEffect(() => {
    if (src === undefined || url === (shown?.url ?? null)) return // undefined: not known yet, keep what is there
    const swap = (next: Art | null) => { setLeaving(shown); setShown(next) }
    if (!url) { swap(null); return }
    const image = new Image()
    image.onload = () => swap({ url, artist, color: artColor(image) })
    image.src = url
    return () => { image.onload = null }
  }, [src, url, artist, shown])

  // one keyed list, so the layer that was shown stays the same element and can fade instead of vanishing
  return (
    <>
      {[leaving, shown].filter((a) => a !== null).map((a) => (
        <Layers key={a.url} art={a} {...look} leaving={a !== shown} onGone={() => setLeaving(null)} />
      ))}
      {shown && !look.colorOnly && <Credit artist={shown.artist} />}
    </>
  )
}

function Layers({ art, focus, tall, colorOnly, leaving, onGone }: { art: Art; leaving: boolean; onGone: () => void } & Look) {
  return (
    <div className={`page-art ${leaving ? 'leaving' : ''}`} onTransitionEnd={leaving ? onGone : undefined}
         style={{ '--art': `url("${art.url}")`, '--art-color': art.color ?? undefined } as React.CSSProperties}>
      {art.color && <div className="page-art-color" />}
      {!colorOnly && <div className={`page-art-picture ${tall ? 'tall' : ''}`} style={{ backgroundPosition: focus }} />}
      <div className="page-art-grain" />
    </div>
  )
}

function Credit({ artist }: { artist?: string | null }) {
  return (
    <TipMark tip={`${artist ? `Art: ${artist}. ` : ''}© Wizards of the Coast`} className="page-art-credit">
      <svg viewBox="0 0 24 24" width="14" height="14" aria-hidden fill="none" stroke="currentColor" strokeWidth="2"
           strokeLinecap="round" strokeLinejoin="round">
        <path d="m9.06 11.9 8.07-8.06a2.85 2.85 0 1 1 4.03 4.03l-8.06 8.08" />
        <path d="M7.07 14.94c-1.66 0-3 1.35-3 3.02 0 1.33-2.5 1.52-2 2.02 1.08 1.1 2.49 2.02 4 2.02 2.2 0 4-1.8 4-4.04a3.01 3.01 0 0 0-3-3.02z" />
      </svg>
    </TipMark>
  )
}
