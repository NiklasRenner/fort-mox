import { describe, expect, it } from 'vitest'
import { cachedImage } from './images'

describe('cachedImage', () => {
  it('routes Scryfall images through the local cache', () => {
    expect(cachedImage('https://cards.scryfall.io/normal/front/a/b/ab.jpg?123'))
      .toBe('/api/image?url=https%3A%2F%2Fcards.scryfall.io%2Fnormal%2Ffront%2Fa%2Fb%2Fab.jpg%3F123')
  })
  it('leaves other URLs and empty values alone', () => {
    expect(cachedImage('https://img.example/x.jpg')).toBe('https://img.example/x.jpg')
    expect(cachedImage(null)).toBeNull()
  })
})
