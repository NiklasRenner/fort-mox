import { Navigate, Route, Routes, useLocation, useParams } from 'react-router'
import Layout from './components/Layout'
import SettingsLayout from './components/SettingsLayout'
import BackupPage from './pages/BackupPage'
import CardDataPage from './pages/CardDataPage'
import CardPage from './pages/CardPage'
import CardsPage from './pages/CardsPage'
import DeckImportPage from './pages/DeckImportPage'
import DeckPage from './pages/DeckPage'
import DecksPage from './pages/DecksPage'
import HomePage from './pages/HomePage'
import ImportPage from './pages/ImportPage'
import MarketPage from './pages/MarketPage'
import OrderPage from './pages/OrderPage'
import OrdersPage from './pages/OrdersPage'
import LiveScanPage from './pages/LiveScanPage'
import ScanAddPage from './pages/ScanAddPage'
import ScanPage from './pages/ScanPage'
import ScannerSettingsPage from './pages/ScannerSettingsPage'
import { searchToCards } from './lib/cardsView'
import { useScrollPlace } from './lib/useScrollPlace'

export default function App() {
  useScrollPlace()
  return (
    <Routes>
      {/* full screen, without the top menu: the camera gets the whole phone */}
      <Route path="scan/live" element={<LiveScanPage />} />
      <Route element={<Layout />}>
        <Route index element={<HomePage />} />
        <Route path="cards" element={<CardsPage />} />
        <Route path="decks" element={<DecksPage />} />
        <Route path="decks/import" element={<DeckImportPage />} />
        <Route path="decks/:id" element={<DeckPage />} />
        <Route path="market" element={<MarketPage />} />
        <Route path="scan" element={<ScanPage />} />
        <Route path="scan/add" element={<ScanAddPage />} />
        <Route path="card/:id" element={<CardPage />} />
        <Route path="settings" element={<SettingsLayout />}>
          <Route index element={<Navigate to="import" replace />} />
          <Route path="import" element={<ImportPage />} />
          <Route path="orders" element={<OrdersPage />} />
          <Route path="orders/:id" element={<OrderPage />} />
          <Route path="card-data" element={<CardDataPage />} />
          <Route path="backup" element={<BackupPage />} />
          <Route path="scanner" element={<ScannerSettingsPage />} />
        </Route>
        {/* Old addresses, from before these pages moved under Settings */}
        <Route path="import" element={<Navigate to="/settings/import" replace />} />
        <Route path="orders" element={<Navigate to="/settings/orders" replace />} />
        <Route path="orders/:id" element={<OldOrder />} />
        <Route path="card-data" element={<Navigate to="/settings/card-data" replace />} />
        <Route path="backup" element={<Navigate to="/settings/backup" replace />} />
        {/* Search became the Cards page with "All cards" */}
        <Route path="search" element={<OldSearch />} />
        <Route path="*" element={<p className="empty">Nothing here.</p>} />
      </Route>
    </Routes>
  )
}

function OldOrder() {
  return <Navigate to={`/settings/orders/${useParams().id}`} replace />
}

function OldSearch() {
  return <Navigate to={`/cards?${searchToCards(new URLSearchParams(useLocation().search))}`} replace />
}
