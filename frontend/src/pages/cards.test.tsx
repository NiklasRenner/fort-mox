// @vitest-environment jsdom
import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { openApp, Refusal, textOf } from '../test/app'
import { isoDay } from '../lib/format'
import { card, cardDetail, entry, item, orderLine } from '../test/data'

const ring = card()
const bolt = card({
  idProduct: 2, name: 'Lightning Bolt', setCode: 'lea', setName: 'Alpha', oracleId: 'oracle-bolt', printingId: 'bolt-lea',
})
const collection = [
  entry(ring, { quantity: 3 }),
  entry(bolt, { foil: true, unitValueCents: null, valueCents: null, unitValuePrevCents: null, pricedQuantity: 0 }),
]
const rows = () => within(screen.getByRole('table')).getAllByRole('row').slice(1).map(textOf)

describe('Cards page, your cards', () => {
  const all = '2 of 2 cards · 4 copies'

  it('lists the collection with the value of one copy of the printing shown', async () => {
    openApp('/cards', { 'GET /collection': collection })
    expect(await screen.findByText(all)).toBeTruthy()
    expect(textOf(screen.getByText('1,20 €').parentElement!)).toBe('1,20 €+20.0%')
  })

  it('marks a foil with a star that names the foil when tapped, without opening the card', async () => {
    const app = openApp('/cards', { 'GET /collection': [entry(card({ foilTreatment: 'dragonscalefoil' }), { foil: true })] })
    const star = await screen.findByRole('button', { name: 'Dragon scale foil' })
    fireEvent.click(star)
    expect(star.className).toContain('open')
    expect(app.address()).toBe('/cards')
    fireEvent.pointerDown(document.body)
    expect(star.className).not.toContain('open')
  })

  it('shows the same as a table, and remembers that', async () => {
    openApp('/cards', { 'GET /collection': collection })
    await screen.findByText(all)
    fireEvent.click(screen.getByRole('button', { name: 'Table' }))
    expect(rows()).toHaveLength(2)
    expect(rows()).toContain('Sol RingCMM #41031,20 €3,60 €1,50 €+2,10 €+20.0%')
    expect(rows()).toContain('Lightning BoltFoilLEA #4101–––––')
    expect(localStorage.getItem('fortmox.cards.view')).toBe('table')
  })

  it('narrows to what the backend says matches the query', async () => {
    const app = openApp('/cards?q=ring', { 'GET /collection': collection, 'GET /cards/owned-matches': { ids: [1], preferred: [] } })
    expect(await screen.findByText('1 of 2 cards · 3 copies')).toBeTruthy()
    expect(app.asked('/cards/owned-matches')).toEqual([{ q: 'ring' }])
    fireEvent.click(screen.getByRole('button', { name: 'Clear' }))
    expect(await screen.findByText(all)).toBeTruthy()
    expect(app.address()).toBe('/cards')
  })

  it('shows the filters for your copies as chips, and a chip removes its filter', async () => {
    const app = openApp('/cards?finish=foil', { 'GET /collection': collection })
    expect(await screen.findByText('1 of 2 cards · 1 copies')).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'Remove filter: Foil copies' }))
    expect(await screen.findByText(all)).toBeTruthy()
    expect(app.address()).toBe('/cards')
  })

  it("says what's wrong with a query the backend can't read", async () => {
    openApp('/cards?q=x:1', { 'GET /collection': collection, 'GET /cards/owned-matches': new Refusal(400, 'Unknown filter "x:"') })
    expect(await screen.findByText(/Unknown filter "x:"/)).toBeTruthy()
  })

  it('writes the search filters into the query', async () => {
    const app = openApp('/cards', { 'GET /collection': collection, 'GET /cards/owned-matches': { ids: [], preferred: [] } })
    const q = () => new URLSearchParams(app.address()!.split('?')[1]).get('q')
    await screen.findByText(all)
    fireEvent.click(screen.getByRole('button', { name: 'Filters' }))
    fireEvent.click(screen.getByRole('button', { name: '1–10 €' }))
    await waitFor(() => expect(q()).toBe('p:1-10'))
    fireEvent.click(screen.getByRole('button', { name: 'mythic' }))
    await waitFor(() => expect(q()).toContain('r:mythic'))
    fireEvent.change(screen.getByLabelText('Value each min'), { target: { value: '2,50' } })
    await waitFor(() => expect(q()).toContain('p:2.5-10'))
  })
})

describe('Cards page, all cards', () => {
  it('searches the catalogue and marks what you own', async () => {
    const app = openApp('/cards?scope=all&sort=value&all=1', {
      'GET /collection': collection,
      'GET /cards/search': { cards: [ring, card({ idProduct: 9, name: 'Mana Crypt', value: null })], count: 2 },
    })
    expect(await screen.findByText('2 printings')).toBeTruthy()
    expect(screen.getByText('Cards without a price are left out.')).toBeTruthy()
    expect(app.asked('/cards/search')).toEqual([{ unique: 'false', sort: 'PRICE_DESC', limit: '60' }])
    fireEvent.click(screen.getByRole('button', { name: 'Table' }))
    await waitFor(() => expect(rows()[0]).toBe('Sol RingCMM #410uncommon20231,20 €3'))
  })
})

describe('Card page', () => {
  const history = [
    { date: '2026-01-01', estimated: false, trend: 100, low: 90, avg30: 95, trendFoil: 280, avg30Foil: 270 },
    { date: '2026-01-02', estimated: false, trend: 120, low: 100, avg30: 97, trendFoil: 300, avg30Foil: 275 },
  ]
  const detail = cardDetail({
    owned: [item(), item({ id: 8, quantity: 1, sourceOrderLine: 31 })],
    purchases: [
      orderLine(),
      orderLine({ id: 32, orderId: '9002', quantity: 4, collectionStatus: 'DECLINED', inCollection: 0 }),
      orderLine({ id: 33, orderId: '9003', orderStatus: 'REFUNDED', inCollection: 0 }),
    ],
    printings: [ring, card({ idProduct: 3, setName: 'Alpha', printingId: 'ring-lea' })],
    ownedPrintings: { 'ring-cmm': 3, 'ring-lea': 1 },
  })
  const answers = { 'GET /cards/1': detail, 'GET /cards/1/history': history }
  const opened = () => screen.findByRole('heading', { name: 'Sol Ring' })

  it('shows the card, its prices, formats and what you own', async () => {
    openApp('/card/1', answers)
    await opened()
    const formats = within(screen.getByRole('table', { name: 'Formats' })).getAllByRole('row').map(textOf)
    expect(formats).toEqual(['Standard Not legal', 'Pioneer Not legal', 'Modern Not legal', 'Legacy Banned', 'Vintage Restricted',
      'Commander Legal', 'Duel Banned', 'Pauper Not legal'])
    expect(textOf(screen.getByRole('button', { name: /^Trend/ }))).toBe('Trend1,20 €')
    expect(textOf(await screen.findByText(/^since/))).toBe('+20.0% since 1. jan. 2026')
    await waitFor(() => expect(textOf(screen.getByRole('button', { name: /^30-day avg/ }))).toBe('30-day avg0,97 €'))
    expect(textOf(screen.getByText('Your collection').closest('.facts-block')!))
      .toBe('Your collectionCopies ↓This printing3 normalOther printings1 copy')
    expect(screen.getByRole('link', { name: 'ramp' }).getAttribute('href')).toBe('/cards?scope=all&q=otag%3Aramp')
  })

  it('lists the printings you own first, with how many', async () => {
    openApp('/card/1', { ...answers, 'GET /cards/1': { ...detail,
      printings: [card({ idProduct: 4, setName: 'Beta', printingId: 'ring-leb' }), ...detail.printings] } })
    await opened()
    const names = [...screen.getByRole('group', { name: 'Printings' }).querySelectorAll('a')].map((a) => textOf(a.querySelector('.mini-set')!) + ' ' + textOf(a.querySelector('.mini-price')!))
    expect(names).toEqual(['Commander Masters 1,20 €×3', 'Alpha 1,20 €×1', 'Beta 1,20 €'])
  })

  it("shows each face's power and toughness, or loyalty, after its type", async () => {
    openApp('/card/1', { ...answers, 'GET /cards/1': { ...detail, details: { ...detail.details,
      typeLine: 'Legendary Creature — Human Wizard // Legendary Planeswalker — Jace', stats: '0/2 // 5' } } })
    await opened()
    expect([...document.querySelectorAll('.type-face')].map((f) => [...f.childNodes].map((n) => n.textContent)))
      .toEqual([['Legendary Creature — Human Wizard', '0/2'], ['Legendary Planeswalker — Jace', 'Loyalty 5']])
  })

  it('links the set to a search for that set only: by code, or by the whole name when it has no code', async () => {
    const noCode = cardDetail({ card: card({ idProduct: 2, setCode: null, setName: 'Kaldheim' }) })
    openApp('/card/1', answers)
    expect((await screen.findByTitle(/^Search every card in/)).getAttribute('href')).toBe('/cards?scope=all&q=s%3Acmm')
    cleanup()
    openApp('/card/2', { 'GET /cards/2': noCode, 'GET /cards/2/history': history })
    expect((await screen.findByTitle(/^Search every card in/)).getAttribute('href')).toBe('/cards?scope=all&q=s%3D%22Kaldheim%22')
  })

  it('starts at the top when you switch printing, but not when a filter changes the address', async () => {
    const app = openApp('/card/1', { ...answers, 'GET /cards/3': detail, 'GET /cards/3/history': history, 'GET /collection': collection })
    await opened()
    expect(app.scrolls).toEqual([])
    fireEvent.click(screen.getByRole('group', { name: 'Printings' }).querySelector('a[href="/card/3"]')!)
    await waitFor(() => expect(app.address()).toBe('/card/3'))
    expect(app.scrolls).toEqual([0])
    fireEvent.click(screen.getByRole('link', { name: 'Cards' }))
    fireEvent.change(await screen.findByLabelText('Sort'), { target: { value: 'name' } })
    await waitFor(() => expect(app.address()).toBe('/cards?sort=name'))
    expect(app.scrolls).toEqual([0, 0])
    fireEvent.click(screen.getByRole('link', { name: 'Cards' }))
    expect(app.scrolls).toEqual([0, 0, 0])
  })

  it('switches to foil prices', async () => {
    openApp('/card/1', answers)
    await opened()
    fireEvent.click(screen.getByRole('button', { name: 'Foil' }))
    expect(textOf(screen.getByRole('button', { name: /^Trend/ }))).toMatch(/^Trend3,00 €/)
    expect(screen.getByText(/^Foil prices from Cardmarket/)).toBeTruthy()
  })

  it('lists your copies, and the order lines that are not in the collection with the reason', async () => {
    const app = openApp('/card/1', { ...answers, 'DELETE /collection/items/7': undefined, 'PUT /collection/items/7': undefined })
    await opened()
    const copies = document.querySelector('table.copies')!
    expect([...copies.querySelectorAll('tbody tr')].map(textOf)).toEqual([
      'NormalNM10. jan. 20260,80 €+0,40 €Remove',
      'NormalNM10. jan. 2026 ↗0,80 €+0,40 €Remove',
      'Bought, but not in your collection',
      '4NormalNM10. jan. 2026 ↗0,80 €+0,40 €Not added',
      '1NormalNM10. jan. 2026 ↗0,80 €+0,40 €Refunded',
    ])
    const quantity = screen.getAllByLabelText('Quantity')[0]
    fireEvent.change(quantity, { target: { value: '5' } })
    fireEvent.blur(quantity)
    await waitFor(() => expect(app.changes()).toEqual([
      ['PUT /collection/items/7', { id: 7, quantity: 5, condition: 'NM', note: null }]]))
    fireEvent.click(screen.getAllByRole('button', { name: 'Remove' })[0])
    await waitFor(() => expect(app.changes().at(-1)![0]).toBe('DELETE /collection/items/7'))
  })

  it('adds a copy by hand', async () => {
    const app = openApp('/card/1', { ...answers, 'POST /collection/items': { id: 99 } })
    fireEvent.change(await screen.findByLabelText('Quantity to add'), { target: { value: '2' } })
    expect(screen.getByLabelText('Condition')).toHaveProperty('value', 'EX')
    expect(screen.getByLabelText('Acquired')).toHaveProperty('value', isoDay())
    expect(screen.getByLabelText('Acquired')).toHaveProperty('required', true)
    fireEvent.change(screen.getByLabelText('Condition'), { target: { value: 'GD' } })
    fireEvent.change(screen.getByLabelText('Acquired'), { target: { value: '2026-03-04' } })
    fireEvent.change(screen.getByLabelText('Paid each (optional)'), { target: { value: '1,50' } })
    fireEvent.submit(document.querySelector('#add-copy')!)
    await waitFor(() => expect(app.changes()).toEqual([['POST /collection/items',
      { idProduct: 1, quantity: 2, foil: false, condition: 'GD', acquiredOn: '2026-03-04', unitPriceCents: 150 }]]))
  })

  it('on a phone, the copies are a list and adding one opens a sheet', async () => {
    const app = openApp('/card/1', { ...answers, 'POST /collection/items': { id: 99 } }, { phone: true })
    await opened()
    expect([...document.querySelectorAll('.copy-list li')].map(textOf)).toEqual([
      '2× Normal · NM0,80 € +0,40 €10. jan. 2026 · by handRemove',
      '1× Normal · NM0,80 € +0,40 €10. jan. 2026 ↗Remove',
      '4× Normal · NM0,80 €10. jan. 2026 ↗Not added',
      '1× Normal · NM0,80 €10. jan. 2026 ↗Refunded',
    ])
    expect(textOf(screen.getByText('Legal in').parentElement!)).toBe('Legal inVintage (restricted)Commander')
    fireEvent.click(screen.getByRole('button', { name: '+ Add a copy' }))
    const sheet = screen.getByRole('form', { name: 'Add a copy' })
    fireEvent.change(within(sheet).getByLabelText('Quantity'), { target: { value: '3' } })
    fireEvent.click(within(sheet).getByRole('button', { name: 'Add 3 copies' }))
    await waitFor(() => expect(app.changes()).toMatchObject([['POST /collection/items', { quantity: 3, unitPriceCents: null }]]))
    await waitFor(() => expect(screen.queryByRole('form', { name: 'Add a copy' })).toBeNull())
  })

  it('lets you pin another printing', async () => {
    const beta = {
      id: 'other', name: 'Sol Ring', setName: 'Beta', setCode: 'leb', collectorNumber: '270', releasedAt: '1993-10-04',
      imageNormal: null, promo: false, borderColor: 'black', cardmarketId: null,
    }
    const app = openApp('/card/1', { ...answers, 'PUT /cards/1/link': undefined, 'GET /cards/1/candidates': [beta] })
    fireEvent.click(await screen.findByRole('button', { name: 'Wrong printing?' }))
    fireEvent.click(await screen.findByTitle('Beta #270'))
    await waitFor(() => expect(app.changes()).toEqual([['PUT /cards/1/link', { scryfallId: 'other' }]]))
    expect(await screen.findByRole('button', { name: 'Wrong printing?' })).toBeTruthy()
  })
})
