// @vitest-environment jsdom
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { openApp, textOf } from '../test/app'
import { card, deckCard, deckView } from '../test/data'

const gix = deckCard({
  id: 10, board: 'commander', name: 'Gix, Yawgmoth Praetor', typeLine: 'Legendary Creature — Phyrexian Praetor',
  scryfallId: 'gix', oracleId: 'oracle-gix', cmc: 3, manaCost: '{1}{B}{B}', canBeCommander: true, unitValueCents: 500,
})
const ring = deckCard({ quantity: 2, tooMany: true })
const swamp = deckCard({
  id: 12, name: 'Swamp', typeLine: 'Basic Land — Swamp', scryfallId: 'swamp', oracleId: 'oracle-swamp', cmc: 0, manaCost: '',
  quantity: 30, finish: 'foil', owned: 0, ownedPrinting: 0, unitValueCents: null,
})
const sheoldred = deckCard({
  id: 13, board: 'maybe', name: 'Sheoldred', typeLine: 'Legendary Creature — Phyrexian Praetor', scryfallId: 'sheo',
  oracleId: 'oracle-sheo', cmc: 4, canBeCommander: true, gameChanger: true,
})
const printing = {
  id: 'ring-cmm', oracleId: 'oracle-ring', name: 'Sol Ring', setCode: 'cmm', setName: 'Commander Masters', collectorNumber: '410',
  releasedAt: null, finishes: 'nonfoil,foil', imageNormal: null,
}
const view = deckView([gix, ring, swamp, sheoldred])
const answers = {
  'GET /decks/5': view,
  'GET /decks': [view],
  'GET /decks/printings/oracle-gix': [],
  'GET /decks/printings/oracle-sheo': [],
  'GET /decks/printings/oracle-swamp': [],
  'GET /decks/printings/oracle-ring': [printing,
    { ...printing, id: 'ring-etched', setCode: 'cmr', setName: 'Commander Legends', collectorNumber: '1', finishes: 'etched' }],
  'PATCH /decks/5/cards/10': undefined,
  'PATCH /decks/5/cards/11': undefined,
  'PATCH /decks/5/cards/12': undefined,
  'PATCH /decks/5/cards/13': undefined,
}
/** a card's row in the list, once the deck is there */
const row = (name: string) => waitFor(() => {
  const found = [...document.querySelectorAll('.deck-row')].find((r) => textOf(r).includes(name))
  if (!found) throw new Error(`no row for ${name}`)
  return found
})
const inspector = (name: string) => screen.getByRole('complementary', { name })

describe('Decks page', () => {
  it('shows each deck with its numbers', async () => {
    openApp('/decks', answers)
    expect(textOf(await screen.findByRole('link', { name: /Test deck/ })))
      .toBe('No cards yetTest deckGix, Yawgmoth Praetor33/100 cards12,34 €3% ownedChanged 3. feb. 2026')
  })

  it('counts a Duel Commander deck to 100 too, and names its format', async () => {
    openApp('/decks', { ...answers, 'GET /decks': [deckView([ring], { format: 'duel' })] })
    expect(textOf(await screen.findByRole('link', { name: /Test deck/ }))).toContain('Duel2/100 cards')
  })

  it('makes a new deck and opens it', async () => {
    const app = openApp('/decks', { ...answers, 'POST /decks': { id: 5 } })
    fireEvent.click(await screen.findByRole('button', { name: 'New deck' }))
    await waitFor(() => expect(app.address()).toBe('/decks/5'))
    expect(app.changes()).toEqual([['POST /decks', { name: 'Untitled deck' }]])
  })
})

describe('Deck page', () => {
  it('groups the cards by type, marks them, and shows the commander in the side panel', async () => {
    openApp('/decks/5', answers)
    await row('Swamp')
    expect([...document.querySelectorAll('.deck-group')].map((g) => g.getAttribute('aria-label')))
      .toEqual(['Commander, 1', 'Artifacts, 2', 'Lands, 30', 'Maybeboard, 1'])
    const marks = within(await row('Swamp') as HTMLElement).getAllByRole('img').map((i) => i.getAttribute('aria-label'))
    expect(marks).toEqual(['Foil', 'Missing'])
    expect(textOf(inspector('Gix, Yawgmoth Praetor'))).toContain('You own 1 · this printing 1')
    expect(textOf(document.querySelector('.fact')!)).toBe('Cards33/1001 maybe')
  })

  it('remembers how you group the cards', async () => {
    openApp('/decks/5', answers)
    fireEvent.change(await screen.findByLabelText('Group'), { target: { value: 'none' } })
    expect(localStorage.getItem('deck.groupBy')).toBe('none')
    expect(document.querySelector('[aria-label="Lands, 30"]')).toBeNull()
  })

  it('changes copies, finish and printing of the card you open', async () => {
    const app = openApp('/decks/5', answers)
    fireEvent.click(await row('Sol Ring'))
    const panel = within(inspector('Sol Ring'))
    fireEvent.click(panel.getByRole('button', { name: 'One copy more' }))
    await waitFor(() => expect(app.changes()).toEqual([['PATCH /decks/5/cards/11', { quantity: 3 }]]))
    fireEvent.click(panel.getByRole('button', { name: 'Foil' }))
    await waitFor(() => expect(app.changes().at(-1)![1]).toEqual({ scryfallId: 'ring-cmm', finish: 'foil' }))
    // a printing that has no foil is taken in the finish it has
    fireEvent.click(await panel.findByTitle('Commander Legends, CMR 1'))
    await waitFor(() => expect(app.changes().at(-1)![1]).toEqual({ scryfallId: 'ring-etched', finish: 'etched' }))
    const copies = panel.getByLabelText<HTMLInputElement>('Copies')
    fireEvent.change(copies, { target: { value: '' } })
    fireEvent.blur(copies)
    expect(copies.value).toBe('2')
    expect(app.changes()).toHaveLength(3)
  })

  it('puts the old commander back in the deck when you pick a new one', async () => {
    const app = openApp('/decks/5', answers)
    fireEvent.click(await row('Sheoldred'))
    fireEvent.click(within(inspector('Sheoldred')).getByRole('button', { name: 'Commander' }))
    await waitFor(() => expect(app.changes()).toEqual([
      ['PATCH /decks/5/cards/10', { board: 'main' }], ['PATCH /decks/5/cards/13', { board: 'commander' }]]))
  })

  it('works from the keyboard: arrows move, + adds a copy, Delete removes, Escape closes', async () => {
    const app = openApp('/decks/5', answers)
    const ringRow = await row('Sol Ring')
    fireEvent.click(ringRow)
    fireEvent.keyDown(ringRow, { key: '+' })
    await waitFor(() => expect(app.changes()).toEqual([['PATCH /decks/5/cards/11', { quantity: 3 }]]))
    fireEvent.keyDown(ringRow, { key: 'ArrowDown' })
    expect(inspector('Swamp')).toBeTruthy()
    fireEvent.keyDown(await row('Swamp'), { key: 'Delete' })
    await waitFor(() => expect(app.changes().at(-1)).toEqual(['PATCH /decks/5/cards/12', { quantity: 0 }]))
    fireEvent.keyDown(document, { key: 'Escape' })
    expect(inspector('Gix, Yawgmoth Praetor')).toBeTruthy()
  })

  it('adds a card from the search', async () => {
    const app = openApp('/decks/5', {
      ...answers, 'POST /decks/5/cards': { id: 14 },
      'GET /cards/search': { cards: [card({ idProduct: 77, name: 'Dark Ritual' })], count: 1 },
    })
    fireEvent.change(await screen.findByLabelText('Add a card'), { target: { value: 'ritual' } })
    fireEvent.click(await screen.findByRole('button', { name: /Dark Ritual/ }))
    await waitFor(() => expect(app.changes()).toEqual([['POST /decks/5/cards', { idProduct: 77, board: 'main' }]]))
  })

  it('renames the deck', async () => {
    const app = openApp('/decks/5', { ...answers, 'PUT /decks/5': undefined })
    fireEvent.click(await screen.findByRole('button', { name: 'Test deck' }))
    fireEvent.change(screen.getByLabelText('Deck name'), { target: { value: 'Praetors' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(app.changes()).toEqual([
      ['PUT /decks/5', { name: 'Praetors', format: 'commander', description: null }]]))
  })

  it('exports the deck as text to copy', async () => {
    const writeText = vi.fn(async () => {})
    openApp('/decks/5', { ...answers, 'GET /decks/5/export': '1 Sol Ring (CMM) 410' })
    vi.stubGlobal('navigator', { clipboard: { writeText } })
    fireEvent.click(await screen.findByRole('button', { name: 'More: import, export, delete' }))
    fireEvent.click(screen.getByRole('menuitem', { name: 'Export to Moxfield' }))
    expect(await screen.findByDisplayValue('1 Sol Ring (CMM) 410')).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'Copy' }))
    expect(await screen.findByRole('button', { name: 'Copied' })).toBeTruthy()
    expect(writeText).toHaveBeenCalledWith('1 Sol Ring (CMM) 410')
  })

  it('imports a list and says which lines it could not read', async () => {
    const app = openApp('/decks/5', {
      ...answers,
      'POST /decks/5/import': { deckId: 5, cards: 1, problems: [{ lineNo: 3, raw: '1 Nope', message: 'No card with this name' }], notes: [] },
    })
    fireEvent.click(await screen.findByRole('button', { name: 'More: import, export, delete' }))
    fireEvent.click(screen.getByRole('menuitem', { name: 'Import a list' }))
    fireEvent.change(screen.getByPlaceholderText(/Paste a deck list/), { target: { value: '1 Sol Ring\n\n1 Nope' } })
    fireEvent.click(screen.getByRole('button', { name: 'Import 2 lines' }))
    expect(await screen.findByText(/No card with this name/)).toBeTruthy()
    expect(app.changes()).toEqual([['POST /decks/5/import', { text: '1 Sol Ring\n\n1 Nope', replace: true }]])
  })

  it('asks before deleting the deck', async () => {
    const app = openApp('/decks/5', { ...answers, 'DELETE /decks/5': undefined })
    fireEvent.click(await screen.findByRole('button', { name: 'More: import, export, delete' }))
    fireEvent.click(screen.getByRole('menuitem', { name: 'Delete deck…' }))
    expect(app.changes()).toEqual([])
    fireEvent.click(screen.getByRole('menuitem', { name: 'Delete for good' }))
    await waitFor(() => expect(app.address()).toBe('/decks'))
    expect(app.changes()).toEqual([['DELETE /decks/5', undefined]])
  })

  it('shows statistics and links to what is missing', async () => {
    openApp('/decks/5', answers)
    await row('Sol Ring')
    fireEvent.click(screen.getByRole('button', { name: 'Stats', expanded: false }))
    expect(screen.getByRole('img', { name: 'Mana curve: 0, 2, 0, 1, 0, 0, 0, 0' })).toBeTruthy()
    expect(screen.getByRole('link', { name: /Show the missing cards/ }).getAttribute('href'))
      .toBe('/search?q=deck%3A%22Test%20deck%22%20!is%3Aownedcard')
  })
})
