import { Navigate, Route, Routes, useParams } from 'react-router'
import Layout from './components/Layout'
import SettingsLayout from './components/SettingsLayout'
import BackupPage from './pages/BackupPage'
import CardDataPage from './pages/CardDataPage'
import CardPage from './pages/CardPage'
import CollectionPage from './pages/CollectionPage'
import ImportPage from './pages/ImportPage'
import MarketPage from './pages/MarketPage'
import OrderPage from './pages/OrderPage'
import OrdersPage from './pages/OrdersPage'
import LiveScanPage from './pages/LiveScanPage'
import ScanPage from './pages/ScanPage'
import SearchPage from './pages/SearchPage'

export default function App() {
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route index element={<CollectionPage />} />
        <Route path="search" element={<SearchPage />} />
        <Route path="market" element={<MarketPage />} />
        <Route path="scan" element={<ScanPage />} />
        <Route path="scan/live" element={<LiveScanPage />} />
        <Route path="card/:id" element={<CardPage />} />
        <Route path="settings" element={<SettingsLayout />}>
          <Route index element={<Navigate to="import" replace />} />
          <Route path="import" element={<ImportPage />} />
          <Route path="orders" element={<OrdersPage />} />
          <Route path="orders/:id" element={<OrderPage />} />
          <Route path="card-data" element={<CardDataPage />} />
          <Route path="backup" element={<BackupPage />} />
        </Route>
        {/* Old addresses, from before these pages moved under Settings */}
        <Route path="import" element={<Navigate to="/settings/import" replace />} />
        <Route path="orders" element={<Navigate to="/settings/orders" replace />} />
        <Route path="orders/:id" element={<OldOrder />} />
        <Route path="card-data" element={<Navigate to="/settings/card-data" replace />} />
        <Route path="backup" element={<Navigate to="/settings/backup" replace />} />
        <Route path="*" element={<p className="empty">Nothing here.</p>} />
      </Route>
    </Routes>
  )
}

function OldOrder() {
  return <Navigate to={`/settings/orders/${useParams().id}`} replace />
}
