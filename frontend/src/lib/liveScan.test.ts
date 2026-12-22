import { describe, expect, it } from 'vitest'
import { SteadyDetector, finishesOf, guideInFrame } from './liveScan'

const flat = (v: number) => new Uint8Array(N).fill(v)
const table = () => Uint8Array.from({ length: N }, (_, i) => (Math.floor(i / 48 / 8) % 2) * 60 + 40)
// 48 x 66 samples: a striped 'card' (bands of 4 pixels, so they survive the 2 x 2 blur) and a flat background
const N = 48 * 66
const card = (shift = 0) => Uint8Array.from({ length: N }, (_, i) => (Math.floor(((i % 48) + shift * 4) / 4) % 4) * 70)

describe('guideInFrame', () => {
  it('maps the guide through object-fit: cover', () => {
    // 1080x1920 portrait video in a 400x400 box: scaled to 400 wide, 711 high, cropped top and bottom
    const g = guideInFrame({ x: 100, y: 60, w: 200, h: 280 }, 400, 400, 1080, 1920)
    expect(g.x).toBeCloseTo(0.25)
    expect(g.w).toBeCloseTo(0.5)
    const s = 400 / 1080
    expect(g.y).toBeCloseTo((60 + (1920 * s - 400) / 2) / s / 1920)
    expect(g.h).toBeCloseTo(280 / s / 1920)
  })
})

describe('SteadyDetector', () => {
  it('captures once after holding still, then waits for a different card', () => {
    const d = new SteadyDetector({ stillMs: 300 })
    expect(d.push(card(), 0)).toBe('moving')
    expect(d.push(card(), 100)).toBe('steady')
    expect(d.push(card(), 300)).toBe('steady')
    expect(d.push(card(), 400)).toBe('capture')
    expect(d.push(card(), 500)).toBe('waiting')
    expect(d.push(card(), 5000)).toBe('waiting')
    // next card: moving, then steady again, then captured
    expect(d.push(card(3), 5100)).toBe('moving')
    expect(d.push(card(3), 5200)).toBe('steady')
    expect(d.push(card(3), 5600)).toBe('capture')
  })

  it('does not capture an empty guide', () => {
    const d = new SteadyDetector({ stillMs: 100 })
    for (let t = 0; t < 1000; t += 100) expect(d.push(flat(90), t)).toBe('empty')
  })

  it('after a shot without a card, tries the same view again at the next steady moment', () => {
    const d = new SteadyDetector({ stillMs: 100 })
    d.push(table(), 0)
    d.push(table(), 100)
    expect(d.push(table(), 200)).toBe('capture')
    expect(d.push(table(), 300)).toBe('waiting')
    d.retry() // the PC found no card in it (a dark full-art card can look like the table)
    expect(d.push(table(), 400)).toBe('steady')
    expect(d.push(table(), 500)).toBe('capture')
  })

  it('knows whether the card left the guide between two shots', () => {
    const d = new SteadyDetector({ stillMs: 100 })
    const shoot = (img: Uint8Array, t: number) => { d.push(img, t); d.push(img, t + 100); return d.push(img, t + 200) }
    expect(shoot(card(), 0)).toBe('capture')
    expect(d.cardSeen()).toBe(true) // the first card
    // nudged a little: the picture changes enough for a new shot, but the card never left
    const nudged = Uint8Array.from(card(), (v, i) => (i % 48 < 26 ? Math.min(255, v + 50) : v))
    expect(shoot(nudged, 1000)).toBe('capture')
    expect(d.cardSeen()).toBe(false)
    // taken away (the table shows), then the next card
    d.push(table(), 2000)
    expect(shoot(card(3), 3000)).toBe('capture')
    expect(d.cardSeen()).toBe(true)
  })

  it('in dim light, shoots the next card after a swap even when it looks much the same', () => {
    const d = new SteadyDetector({ stillMs: 100 })
    const dim = (swap: number) => Uint8Array.from(card(), (v, i) => 40 + v / 4 + (i % 48 < 24 ? swap * 25 : 0)) // dark room
    const shoot = (img: Uint8Array, t: number) => { d.push(img, t); d.push(img, t + 100); return d.push(img, t + 200) }
    expect(shoot(dim(0), 0)).toBe('capture')
    expect(d.push(dim(0), 300)).toBe('waiting') // still the same card
    // swapped: the picture moves (a lot, for how little contrast there is), but the next card looks much the same
    expect(d.push(dim(1), 400)).not.toBe('waiting')
    expect(shoot(dim(0), 500)).toBe('capture')
  })

  it('starts over when the picture moves', () => {
    const d = new SteadyDetector({ stillMs: 300 })
    d.push(card(), 0)
    d.push(card(), 100)
    expect(d.push(card(5), 200)).toBe('moving')
    expect(d.push(card(5), 300)).toBe('steady')
    expect(d.push(card(5), 500)).toBe('steady')
    expect(d.push(card(5), 600)).toBe('capture')
  })
})

describe('finishesOf', () => {
  it('lists known finishes in order, and normal + foil when unknown', () => {
    expect(finishesOf({ finishes: 'foil,nonfoil' })).toEqual(['nonfoil', 'foil'])
    expect(finishesOf({ finishes: 'etched' })).toEqual(['etched'])
    expect(finishesOf({ finishes: null })).toEqual(['nonfoil', 'foil'])
  })
})
