// @vitest-environment jsdom
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { openApp } from '../test/app'
import { card, cardDetail } from '../test/data'

const art = 'https://cards.scryfall.io/art/front/a/b/ab.webp'

describe('Page art', () => {
  // jsdom loads no pictures: say each one has loaded
  beforeEach(() => vi.stubGlobal('Image', class { onload: (() => void) | null = null; set src(_: string) { setTimeout(() => this.onload?.()) } }))

  it('names the artist of cropped art', async () => {
    const riser = card({ imageArtCrop: art, artist: 'Nic Klein' })
    openApp('/market', {
      'GET /market/movers': {
        from: '2026-12-13', to: '2026-12-20', fallers: [],
        risers: [{ card: riser, foil: false, fromCents: 100, toCents: 150, changePct: 50 }],
      },
    })
    const brush = await screen.findByRole('button', { name: 'Art: Nic Klein. © Wizards of the Coast' })
    fireEvent.click(brush) // a tap, on a phone
    expect(brush.className).toContain('open')
    fireEvent.pointerDown(document.body)
    await waitFor(() => expect(brush.className).not.toContain('open'))
  })

  it('names the artist of the fixed art too', async () => {
    openApp('/decks', { 'GET /decks': [] })
    expect(await screen.findByRole('button', { name: 'Art: Nic Klein. © Wizards of the Coast' })).toBeTruthy()
  })

  it('leaves the picture out on the card page, which shows the whole card', async () => {
    openApp('/card/1', { 'GET /cards/1': cardDetail({ card: card({ imageArtCrop: art }) }) })
    await waitFor(() => expect(document.querySelector('.page-art')).toBeTruthy())
    expect(document.querySelector('.page-art-picture')).toBeNull()
    expect(document.querySelector('.page-art-credit')).toBeNull()
  })
})
