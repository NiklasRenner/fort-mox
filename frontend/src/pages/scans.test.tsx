// @vitest-environment jsdom
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { openApp, Refusal, textOf } from '../test/app'
import { card, scan, session } from '../test/data'

describe('Scan page', () => {
  const index = { enabled: true, running: false, phase: '', indexed: 10, total: 10, failed: 0, etaMinutes: null, error: null }

  it('starts a named session and opens the scanner', async () => {
    const app = openApp('/scan', {
      'GET /scans/to-add': [scan(1)], 'GET /scans/index': index, 'GET /scans/sessions/current': undefined,
      'POST /scans/sessions': session(),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Start session' }))
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: ' Gix deck ' } })
    fireEvent.click(screen.getByRole('button', { name: 'Start scanning' }))
    await waitFor(() => expect(app.address()).toBe('/scan/live'))
    expect(app.changes()[0]).toEqual(['POST /scans/sessions', { name: 'Gix deck' }])
  })

  it('ends the open session and offers to add its cards', async () => {
    let open = true
    openApp('/scan', {
      'GET /scans/to-add': [], 'GET /scans/index': index,
      'GET /scans/sessions/current': () => (open ? session() : undefined),
      'PATCH /scans/sessions/3': () => {
        open = false
        return session({ endedAt: '2026-12-01T11:00:00Z' })
      },
    })
    expect(await screen.findByText(/^3 cards · started/)).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'End session' }))
    expect(textOf(await screen.findByText(/^Ended/))).toBe('Ended “Gix deck” (3 cards). Add its cards')
    expect(screen.getByRole('link', { name: 'Add its cards' }).getAttribute('href')).toBe('/scan/add?sessions=3')
  })
})

describe('Add scanned cards', () => {
  const twice = { printingId: 'same', name: 'Dark Ritual' }
  const list = [
    scan(1, { name: 'Gix' }, { canBeCommander: true }),
    scan(2, { printingId: null, name: null }),
    scan(3, twice), scan(4, twice),
    scan(5, { name: 'Sol Ring' }, { owned: 2 }),
  ]
  const answers = {
    'GET /scans/to-add': list, 'GET /scans/sessions': [session()], 'GET /decks': [],
    'GET /cards/search': { cards: [card()], count: 1 },
  }
  const step = async (name: RegExp) =>
    fireEvent.click(within(await screen.findByRole('list', { name: 'Steps' })).getByRole('button', { name }))

  it('goes through the steps and adds what was decided, as a deck too', async () => {
    const app = openApp('/scan/add', {
      ...answers, 'POST /scans/to-add/accept': { added: 2, skipped: 2, notAdded: [], deckId: 5, deckCards: 3 },
    })
    expect(textOf(await screen.findByText(/picked/))).toBe('5 scans picked: 1 need a card, 1 card scanned twice in a row.')
    await step(/Already owned/)
    expect(screen.getByText('You have 2 · scanned 1')).toBeTruthy()
    await step(/Deck & add/)
    expect(textOf(screen.getByText(/into your collection/))).toBe(
      '2 cards into your collection, 1 skipped as already owned, 1 repeat removed; 1 still need a fix and stay on the list.')
    fireEvent.click(screen.getByLabelText('Also save these as a deck'))
    expect(screen.getByLabelText<HTMLInputElement>('Deck name').value).toBe('Gix deck')
    fireEvent.click(document.querySelector('.commander-options button')!)
    expect(screen.getByRole('button', { name: 'Remove Gix as commander' })).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'Add 2 cards and save the deck' }))
    expect(textOf(await screen.findByRole('status')))
      .toBe('Added 2 cards to your collection, took 2 off the list. 3 cards went into the deck: Open deck')
    expect(app.changes()).toEqual([['POST /scans/to-add/accept',
      { add: [1, 3], skip: [5], remove: [4], deck: { newName: 'Gix deck', format: 'commander', commanders: [1] } }]])
  })

  it('keeps every copy when you say so', async () => {
    const app = openApp('/scan/add', {
      ...answers, 'POST /scans/to-add/accept': { added: 4, skipped: 0, notAdded: [], deckId: null, deckCards: 0 },
    })
    await step(/Fix/)
    fireEvent.click(screen.getByRole('button', { name: 'Keep all 2' }))
    await step(/Already owned/)
    fireEvent.click(screen.getByRole('button', { name: 'Add all again' }))
    await step(/Deck & add/)
    fireEvent.click(screen.getByRole('button', { name: 'Add 4 cards' }))
    await waitFor(() => expect(app.changes()).toHaveLength(1))
    const [, body] = app.changes()[0] as [string, { add: number[]; skip: number[]; remove: number[] }]
    expect({ ...body, add: body.add.toSorted() }).toEqual({ add: [1, 3, 4, 5], skip: [], remove: [] })
  })

  it('fixes a scan that was not recognised, and says why a save failed', async () => {
    let refuse = true
    const app = openApp('/scan/add', {
      ...answers, 'PUT /scans/2': () => (refuse ? new Refusal(400, 'Unknown card') : list[1].photo),
      'POST /scans/to-add/2/skip': undefined,
    })
    await step(/Fix/)
    fireEvent.change(screen.getByLabelText('Find the card'), { target: { value: 'sol ring' } })
    const found = await screen.findByTitle('Sol Ring · Commander Masters #410')
    fireEvent.click(found)
    expect(await screen.findByText('Unknown card')).toBeTruthy()
    refuse = false
    fireEvent.click(found)
    await waitFor(() => expect(screen.queryByText('Unknown card')).toBeNull())
    expect(app.changes().at(-1)).toMatchObject(
      ['PUT /scans/2', { printingId: 'ring-cmm', finish: null, sleeve: 'none', confirmed: true }])
    const remove = screen.getByRole<HTMLButtonElement>('button', { name: 'Remove this scan' })
    await waitFor(() => expect(remove.disabled).toBe(false))
    fireEvent.click(remove)
    await waitFor(() => expect(app.changes().at(-1)![0]).toBe('POST /scans/to-add/2/skip'))
  })

  it('asks which version a scan is when the scanner could not tell', async () => {
    const version = (id: string, setCode: string, collectorNumber: string) => ({
      id, oracleId: 'o', name: 'Bear', setCode, setName: 'Set', collectorNumber, imageNormal: null, finishes: 'nonfoil,foil' })
    const bear = scan(6, { name: 'Bear', printingId: 'regular', finish: 'foil' },
      { versions: [version('regular', 'mh3', '190'), version('promo', 'pmh3', '190p')] })
    let list = [bear]
    const app = openApp('/scan/add', {
      ...answers, 'GET /scans/to-add': () => list, 'PUT /scans/6': () => { list = [{ ...bear, versions: [] }]; return bear.photo },
    })
    expect(textOf(await screen.findByText(/picked/))).toBe('1 scan picked: 1 need a version.')
    await step(/Deck & add/)
    expect(screen.getByText(/1 without a version picked go in as the suggested one/)).toBeTruthy()
    await step(/Fix/)
    const [suggested, promo] = within(screen.getByRole('list', { name: 'Versions of Bear' })).getAllByRole('button')
    expect(textOf(suggested)).toContain('RegularSuggested')
    expect(textOf(promo)).toContain('Planeswalker stamp')
    fireEvent.click(suggested)
    await waitFor(() => expect(screen.queryByText('Which version?')).toBeNull())
    expect(app.changes()).toMatchObject([['PUT /scans/6', { printingId: 'regular', finish: 'foil', versionPicked: true }]])
  })

  it('changes a finish', async () => {
    const app = openApp('/scan/add', { ...answers, 'PUT /scans/1': list[0].photo })
    await step(/Finishes/)
    fireEvent.click(screen.getAllByRole('button', { name: 'Foil' })[0])
    await waitFor(() => expect(app.changes()).toMatchObject(
      [['PUT /scans/1', { printingId: 'printing-1', finish: 'foil', confirmed: true }]]))
  })

  it('asks before deleting a session', async () => {
    const app = openApp('/scan/add', { ...answers, 'DELETE /scans/sessions/3': { dropped: 5 } })
    fireEvent.click(await screen.findByRole('button', { name: 'Delete' }))
    expect(app.changes()).toEqual([])
    fireEvent.click(screen.getByRole('button', { name: 'Delete 5 cards' }))
    await waitFor(() => expect(app.changes()).toEqual([['DELETE /scans/sessions/3', undefined]]))
  })
})
