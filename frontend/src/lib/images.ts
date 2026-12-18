/**
 * Scryfall image URLs go through the backend's image cache (/api/image), which downloads each picture once into
 * data/images and serves it from there afterwards. Anything else is used as is.
 */
const CACHED_HOSTS = ['https://cards.scryfall.io/', 'https://svgs.scryfall.io/', 'https://backs.scryfall.io/']

export function cachedImage(url: string): string
export function cachedImage(url: string | null | undefined): string | null
export function cachedImage(url: string | null | undefined): string | null {
  if (!url) return null
  return CACHED_HOSTS.some((h) => url.startsWith(h)) ? `/api/image?url=${encodeURIComponent(url)}` : url
}
