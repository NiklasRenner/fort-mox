/**
 * The Fort Mox mark: a tapered keep with overhanging battlements, the gem cut out of it as a window, with one bright
 * top facet so it reads as a gem even at 16 px. One shape in currentColor (the text's colour in the top bar).
 * public/favicon.svg is the same drawing in the accent colour.
 */
export default function Logo({ size = 22 }: { size?: number }) {
  return (
    <svg viewBox="0 0 64 64" width={size} height={size} aria-hidden>
      <path fillRule="evenodd" fill="currentColor"
            d="M16 58 L20 30 L14 25 V8 H22.5 V14 H28 V8 H36 V14 H41.5 V8 H50 V25 L44 30 L48 58 Z M32 27 L40 38.5 L32 51 L24 38.5 Z M32 31 L36.8 38 H27.2 Z" />
    </svg>
  )
}
