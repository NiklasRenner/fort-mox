// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter, useLocation, useParams } from 'react-router'
import App from './App'

// Pages are replaced by stand-ins that say where they are: this test is about routing only.
vi.mock('./components/Layout', async () => {
  const { Outlet } = await import('react-router')
  return { default: () => <Outlet /> }
})
const { stub } = vi.hoisted(() => ({
  stub: (name: string) => ({ default: function Stub() { return <p>{name} {useLocation().pathname}</p> } }),
}))
vi.mock('./pages/ImportPage', () => stub('import'))
vi.mock('./pages/OrdersPage', () => stub('orders'))
vi.mock('./pages/OrderPage', () => ({ default: function Order() { return <p>order {useParams().id} {useLocation().pathname}</p> } }))
vi.mock('./pages/CardDataPage', () => stub('card-data'))
vi.mock('./pages/BackupPage', () => stub('backup'))
vi.mock('./pages/HomePage', () => stub('home'))
vi.mock('./pages/CardsPage', () => ({ default: function Cards() { const l = useLocation(); return <p>cards {l.pathname}{l.search}</p> } }))
vi.mock('./pages/MarketPage', () => stub('market'))
vi.mock('./pages/ScanPage', () => stub('scan'))
vi.mock('./pages/CardPage', () => stub('card'))

function at(path: string) {
  render(<MemoryRouter initialEntries={[path]}><App /></MemoryRouter>)
}

describe('settings routes', () => {
  afterEach(cleanup)

  it.each([
    ['/settings', 'import /settings/import'],
    ['/settings/orders/42', 'order 42 /settings/orders/42'],
    ['/settings/backup', 'backup /settings/backup'],
    ['/scan', 'scan /scan'],
    ['/', 'home /'],
    ['/cards', 'cards /cards'],
  ])('%s shows the right page', (path, text) => {
    at(path)
    expect(screen.getByText(text)).toBeTruthy()
  })

  it.each([
    ['/import', 'import /settings/import'],
    ['/orders', 'orders /settings/orders'],
    ['/orders/42', 'order 42 /settings/orders/42'],
    ['/card-data', 'card-data /settings/card-data'],
    ['/backup', 'backup /settings/backup'],
  ])('old address %s redirects under Settings', (path, text) => {
    at(path)
    expect(screen.getByText(text)).toBeTruthy()
  })
})

describe('old search address', () => {
  afterEach(cleanup)

  it('opens Cards with every card in scope, keeping the query and mapping the sort', () => {
    at('/search?q=bolt&sort=PRICE_DESC&all=1')
    expect(screen.getByText('cards /cards?q=bolt&sort=value&all=1&scope=all')).toBeTruthy()
  })
})
