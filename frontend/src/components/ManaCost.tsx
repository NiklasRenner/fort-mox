import { cachedImage } from '../lib/images'

/** Scryfall's picture of a symbol, by what is between its braces: "2", "U", "W/B". */
const symbolImage = (symbol: string) => cachedImage(`https://svgs.scryfall.io/card-symbols/${symbol.replace('/', '')}.svg`)

/** Renders "{2}{U}{U}" with Scryfall's official symbol images. */
export default function ManaCost({ cost, size = 16 }: { cost?: string | null; size?: number }) {
  if (!cost) return null
  const faces = cost.split(' // ')
  return (
    <span className="mana">
      {faces.map((face, fi) => (
        <span key={fi}>
          {fi > 0 && <span className="mana-sep">//</span>}
          {[...face.matchAll(/\{([^}]+)\}/g)].map((m, i) => (
            <img
              key={i}
              src={symbolImage(m[1])}
              alt={`{${m[1]}}`}
              width={size}
              height={size}
              loading="lazy"
            />
          ))}
        </span>
      ))}
    </span>
  )
}

/** Inline symbols inside rules text, e.g. "{T}: Add {G}." */
export function RulesText({ text }: { text?: string | null }) {
  if (!text) return null
  return (
    <>
      {text.split('\n').map((line, li) => (
        <p key={li}>
          {line.split(/(\{[^}]+\})/g).map((part, i) =>
            /^\{[^}]+\}$/.test(part) ? (
              <img
                key={i}
                className="sym"
                src={symbolImage(part.slice(1, -1))}
                alt={part}
                width={14}
                height={14}
              />
            ) : (
              <span key={i}>{part}</span>
            ),
          )}
        </p>
      ))}
    </>
  )
}
