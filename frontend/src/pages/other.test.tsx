// @vitest-environment jsdom
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import type { Status } from '../api/types'
import { openApp, textOf } from '../test/app'
import { card, entry, order, orderLine } from '../test/data'

describe('Home', () => {
  const summary = {
    cards: 4, uniquePrintings: 2, valueCents: 1200, paidCents: 500, pricedValueCents: 900, valuePrevCents: 1000,
    priceDate: '2026-12-20', previousPriceDate: '2026-11-20',
  }

  it('shows the value, what you paid and the cards that moved', async () => {
    openApp('/', { 'GET /collection/summary': summary, 'GET /collection': [entry(card())], 'GET /collection/value-history': [] })
    expect(textOf((await screen.findByText('Gain since bought')).closest('a')!)).toBe('Gain since bought+4,00 €+80.0%')
    expect(textOf(screen.getByText(/^Since 20/).closest('a')!)).toBe('Since 20. nov. 2026+2,00 €+20.0%')
    expect(screen.getByText('Recently added')).toBeTruthy()
    expect(screen.getByText('Rising this month')).toBeTruthy()
    expect(screen.queryByText(/^paid/)).toBeNull()
  })

  it('helps you start when there is nothing yet', async () => {
    openApp('/', { 'GET /collection/summary': { ...summary, cards: 0 }, 'GET /collection': [], 'GET /collection/value-history': [] })
    expect(await screen.findByText('Your fort is empty')).toBeTruthy()
  })
})

describe('Market', () => {
  it('lists risers and fallers', async () => {
    const mover = (idProduct: number, name: string, changePct: number) =>
      ({ card: card({ idProduct, name }), foil: false, fromCents: 100, toCents: 150, changePct })
    openApp('/market', {
      'GET /market/movers': {
        from: '2026-12-13', to: '2026-12-20', risers: [mover(1, 'Riser', 50)], fallers: [mover(2, 'Faller', -50)],
      },
    })
    expect((await screen.findAllByText('Riser')).length).toBeGreaterThan(0)
    expect(screen.getAllByText('Faller').length).toBeGreaterThan(0)
  })
})

describe('Orders', () => {
  it('leaves refunded orders out of what you spent', async () => {
    openApp('/settings/orders', { 'GET /orders': [order(), order({ orderId: '9002', status: 'REFUNDED', totalCents: 9999 })] })
    expect(textOf(await screen.findByText(/orders ·/)))
      .toBe('2 orders · 5,60 € spent, of which 1,60 € shipping and fees · 1 marked refunded or never received')
  })

  it('marks an order refunded', async () => {
    const detail = { order: order(), lines: [orderLine(), orderLine({ id: 32, name: 'Sleeves', kind: 'OTHER' })] }
    const app = openApp('/settings/orders/9001', {
      'GET /orders/9001': detail,
      'PUT /orders/9001/status': { ...detail, order: order({ status: 'REFUNDED', statusNote: 'fake' }) },
    })
    expect(await screen.findByText('in collection')).toBeTruthy()
    expect(screen.getByText('Other items')).toBeTruthy()
    fireEvent.change(screen.getByLabelText('Note'), { target: { value: 'fake' } })
    fireEvent.click(screen.getByRole('button', { name: 'Mark refunded' }))
    expect(await screen.findByText('set aside')).toBeTruthy()
    expect(app.changes()).toEqual([['PUT /orders/9001/status', { status: 'REFUNDED', note: 'fake' }]])
  })
})

describe('Import', () => {
  const status: Status = {
    products: 3, cardmarketProducts: 3, scryfallCards: 2, orders: 1, orderLines: 2, collectionCards: 4, busy: [],
    prices: { snapshots: 2, first: '2026-12-19', last: '2026-12-20' },
    sync: { autoDownload: false, running: false, lastMessage: 'Idle', scryfallSyncedAt: null, tagsSyncedAt: null },
  }

  it('asks whether the cards from orders should go into the collection', async () => {
    const line = {
      id: 31, idProduct: 1, name: 'Sol Ring', expansion: null, quantity: 2, foil: false, unitPriceCents: 80, purchasedAt: '2026-01-10',
    }
    const app = openApp('/settings/import', {
      'GET /status': status, 'GET /ingest/config': { inboxDir: 'C:/inbox' }, 'GET /ingest/files': [],
      'GET /collection/pending': { lines: 1, cards: 2, preview: [line] },
      'POST /collection/pending/accept': { added: 1 },
    })
    expect(await screen.findByText('Add 2 cards to your collection?')).toBeTruthy()
    expect(screen.getByText('2× Sol Ring')).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'Add to collection' }))
    await waitFor(() => expect(app.changes().map(([what]) => what)).toEqual(['POST /collection/pending/accept']))
  })

  it('scans a folder and reports what happened to each file', async () => {
    const app = openApp('/settings/import', {
      'GET /status': status,
      'GET /ingest/config': { inboxDir: 'C:/inbox' },
      'GET /ingest/files': [],
      'GET /collection/pending': { lines: 0, cards: 0, preview: [] },
      'POST /ingest/scan': { id: 'job' },
      'GET /ingest/jobs/job': {
        id: 'job', startedAt: '2026-12-20T10:00:00Z', total: 1, processed: 1, current: null, done: true,
        results: [{
          fileName: 'orders.csv', kind: 'ORDER_CSV', status: 'DUPLICATE', message: 'Identical file', sourceFileId: 1,
          newRecords: 0, duplicateRecords: 2,
        }],
      },
    })
    fireEvent.change(await screen.findByLabelText('Folder to scan'), { target: { value: 'C:/orders' } })
    fireEvent.click(screen.getByRole('button', { name: 'Scan folder' }))
    expect(await screen.findByText('Already had it')).toBeTruthy()
    expect(app.changes()).toEqual([['POST /ingest/scan', { path: 'C:/orders' }]])
  })
})

describe('Backup', () => {
  const status = {
    keyReady: true, publicKey: 'ecdsa-sha2-nistp256 AAAA vault-backup', remoteUrl: null, awaitingChoice: false,
    changesPending: false, running: false, lastSyncAt: null, lastError: null, lastErrorAt: null,
  }
  const [newest, first] = [
    { id: 'a'.repeat(40), message: 'Auto sync', time: '2026-12-20T10:00:00Z' },
    { id: 'b'.repeat(40), message: 'First backup', time: '2026-12-01T10:00:00Z' },
  ]

  it('connects a repository', async () => {
    const app = openApp('/settings/backup', { 'GET /backup/status': status, 'POST /backup/connect': status })
    fireEvent.change(await screen.findByLabelText('Repository address'), { target: { value: ' https://github.com/you/x ' } })
    fireEvent.click(screen.getByRole('button', { name: 'Connect' }))
    await waitFor(() => expect(app.changes()).toEqual([['POST /backup/connect', { url: 'https://github.com/you/x' }]]))
  })

  it('asks before restoring an earlier version', async () => {
    const app = openApp('/settings/backup', {
      'GET /backup/status': { ...status, remoteUrl: 'git@github.com:you/x.git' },
      'GET /backup/history': [newest, first],
      [`POST /backup/restore/${first.id}`]: { changed: true },
    })
    expect(await screen.findByText('Up to date')).toBeTruthy()
    fireEvent.click(await screen.findByRole('button', { name: 'Restore…' }))
    expect(app.changes()).toEqual([])
    fireEvent.click(screen.getByRole('button', { name: 'Restore' }))
    expect(await screen.findByText(/^Restored\./)).toBeTruthy()
  })
})
