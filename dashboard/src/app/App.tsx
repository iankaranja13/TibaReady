import { lazy, type ReactNode } from 'react'
import { Navigate, Route, Routes } from 'react-router-dom'
import { ShieldOff } from 'lucide-react'
import type { Permission } from '@/api/types'
import { config } from '@/config'
import { Empty, Loading } from '@/components/ui'
import { useAuth } from './auth'
import { Layout } from './Layout'
import { LoginPage } from '@/pages/Login'
const DashboardPage = lazy(() => import('@/pages/Dashboard').then(m => ({ default: m.DashboardPage })))
const ReferralsPage = lazy(() => import('@/pages/referrals/ReferralsPage').then(m => ({ default: m.ReferralsPage })))
const ReferralDetailPage = lazy(() => import('@/pages/referrals/ReferralDetailPage').then(m => ({ default: m.ReferralDetailPage })))
const FacilitiesPage = lazy(() => import('@/pages/facilities/FacilitiesPage').then(m => ({ default: m.FacilitiesPage })))
const RegisterFacilityPage = lazy(() => import('@/pages/facilities/RegisterFacilityPage').then(m => ({ default: m.RegisterFacilityPage })))
const ApplicationsPage = lazy(() => import('@/pages/facilities/ApplicationsPage').then(m => ({ default: m.ApplicationsPage })))
const ApplicationReviewPage = lazy(() => import('@/pages/facilities/ApplicationReviewPage').then(m => ({ default: m.ApplicationReviewPage })))
const NetworkPage = lazy(() => import('@/pages/network/NetworkPage').then(m => ({ default: m.NetworkPage })))
const FacilityProfilePage = lazy(() => import('@/pages/network/FacilityProfilePage').then(m => ({ default: m.FacilityProfilePage })))
const ReadinessPage = lazy(() => import('@/pages/ReadinessPage').then(m => ({ default: m.ReadinessPage })))
const EscalationsPage = lazy(() => import('@/pages/escalations/EscalationsPage').then(m => ({ default: m.EscalationsPage })))
const EscalationDetailPage = lazy(() => import('@/pages/escalations/EscalationDetailPage').then(m => ({ default: m.EscalationDetailPage })))
const AnalyticsPage = lazy(() => import('@/pages/AnalyticsPage').then(m => ({ default: m.AnalyticsPage })))
const NotificationsPage = lazy(() => import('@/pages/NotificationsPage').then(m => ({ default: m.NotificationsPage })))
const UsersPage = lazy(() => import('@/pages/UsersPage').then(m => ({ default: m.UsersPage })))
const SettingsPage = lazy(() => import('@/pages/SettingsPage').then(m => ({ default: m.SettingsPage })))
const SimulatorPage = lazy(() => import('@/pages/SimulatorPage').then(m => ({ default: m.SimulatorPage })))

/** UX-only gate. Real authorisation is enforced by the backend on every request. */
function Gate({ perm, children }: { perm?: Permission; children: ReactNode }) {
  const { can } = useAuth()
  if (perm && !can(perm)) return <div className="card"><Empty icon={ShieldOff} title="You do not have access to this page">Your role does not include this permission. Contact your system administrator if you need access.</Empty></div>
  return <>{children}</>
}

function Home() {
  const { can } = useAuth()
  return can('referrals:read') ? <DashboardPage /> : <Navigate to="/facilities" replace />
}

export function App() {
  const { session, loading } = useAuth()
  if (loading) return <Loading label="Checking session…" />
  if (!session) return <Routes><Route path="*" element={<LoginPage />} /></Routes>
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route index element={<Home />} />
        <Route path="referrals" element={<Gate perm="referrals:read"><ReferralsPage /></Gate>} />
        <Route path="referrals/:id" element={<Gate perm="referrals:read"><ReferralDetailPage /></Gate>} />
        <Route path="facilities" element={<Gate perm="facilities:read"><FacilitiesPage /></Gate>} />
        <Route path="facilities/register" element={<Gate perm="facilities:register"><RegisterFacilityPage /></Gate>} />
        <Route path="facilities/register/:appId" element={<Gate perm="facilities:register"><RegisterFacilityPage /></Gate>} />
        <Route path="facilities/applications" element={<Gate perm="facilities:read"><ApplicationsPage /></Gate>} />
        <Route path="facilities/applications/:id" element={<Gate perm="facilities:read"><ApplicationReviewPage /></Gate>} />
        <Route path="facilities/pending" element={<Gate perm="applications:review"><ApplicationsPage pendingOnly /></Gate>} />
        <Route path="facilities/:id" element={<Gate perm="facilities:read"><FacilityProfilePage /></Gate>} />
        <Route path="network" element={<Gate perm="facilities:read"><NetworkPage /></Gate>} />
        <Route path="network/:id" element={<Gate perm="facilities:read"><FacilityProfilePage /></Gate>} />
        <Route path="readiness" element={<Gate perm="readiness:read"><ReadinessPage /></Gate>} />
        <Route path="escalations" element={<Gate perm="referrals:read"><EscalationsPage /></Gate>} />
        <Route path="escalations/:id" element={<Gate perm="referrals:read"><EscalationDetailPage /></Gate>} />
        <Route path="analytics" element={<Gate perm="analytics:read"><AnalyticsPage /></Gate>} />
        <Route path="notifications" element={<NotificationsPage />} />
        <Route path="users" element={<Gate perm="users:read"><UsersPage /></Gate>} />
        <Route path="settings" element={<SettingsPage />} />
        {config.dataMode === 'demo' && <Route path="simulator" element={<SimulatorPage />} />}
        <Route path="*" element={<div className="card"><Empty title="Page not found" /></div>} />
      </Route>
    </Routes>
  )
}
