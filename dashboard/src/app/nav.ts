import {
  Activity, AlertOctagon, BarChart3, Bell, Building2, ClipboardCheck, FilePlus2, FileStack, Gauge,
  LayoutDashboard, Network, Settings, Smartphone, Users, type LucideIcon,
} from 'lucide-react'
import type { Permission } from '@/api/types'

export interface NavItem {
  to: string
  label: string
  icon: LucideIcon
  perm?: Permission
  children?: NavItem[]
  demoOnly?: boolean
  end?: boolean
}

export const NAV: NavItem[] = [
  { to: '/', label: 'Dashboard', icon: LayoutDashboard, perm: 'referrals:read', end: true },
  { to: '/referrals', label: 'Live Referrals', icon: Activity, perm: 'referrals:read' },
  {
    to: '/facilities', label: 'Facility Management', icon: Building2, perm: 'facilities:read',
    children: [
      { to: '/facilities', label: 'All Facilities', icon: Building2, perm: 'facilities:read', end: true },
      { to: '/facilities/register', label: 'Register Facility', icon: FilePlus2, perm: 'facilities:register' },
      { to: '/facilities/applications', label: 'Facility Applications', icon: FileStack, perm: 'facilities:read' },
      { to: '/facilities/pending', label: 'Pending Verification', icon: ClipboardCheck, perm: 'applications:review' },
    ],
  },
  { to: '/network', label: 'Facility Network', icon: Network, perm: 'facilities:read' },
  { to: '/readiness', label: 'Facility Readiness', icon: Gauge, perm: 'readiness:read' },
  { to: '/escalations', label: 'Escalations', icon: AlertOctagon, perm: 'referrals:read' },
  { to: '/analytics', label: 'Analytics & Reports', icon: BarChart3, perm: 'analytics:read' },
  { to: '/notifications', label: 'Notifications', icon: Bell },
  { to: '/users', label: 'User Management', icon: Users, perm: 'users:read' },
  { to: '/settings', label: 'Settings', icon: Settings },
  { to: '/simulator', label: 'Android Simulator', icon: Smartphone, demoOnly: true },
]

/** Title + breadcrumb for the top bar. */
export function routeMeta(path: string): { title: string; crumbs: { label: string; to?: string }[] } {
  const seg = path.split('/').filter(Boolean)
  const map: Record<string, string> = {
    referrals: 'Live Referrals', facilities: 'Facility Management', network: 'Facility Network', readiness: 'Facility Readiness',
    escalations: 'Escalations', analytics: 'Analytics & Reports', notifications: 'Notifications', users: 'User Management',
    settings: 'Settings', simulator: 'Android Simulator',
  }
  const sub: Record<string, string> = { register: 'Register Facility', applications: 'Facility Applications', pending: 'Pending Verification' }
  if (!seg.length) return { title: 'County Referral Overview', crumbs: [{ label: 'Dashboard' }] }
  const root = map[seg[0]] ?? 'TibaReady'
  const crumbs: { label: string; to?: string }[] = [{ label: 'Dashboard', to: '/' }, { label: root, to: `/${seg[0]}` }]
  let title = root
  if (seg[1]) {
    const label = sub[seg[1]] ?? (seg[0] === 'referrals' ? 'Referral detail' : seg[0] === 'escalations' ? 'Escalation detail' : 'Facility profile')
    crumbs.push({ label, to: sub[seg[1]] ? `/${seg[0]}/${seg[1]}` : undefined })
    title = label
    if (seg[2]) { const l = seg[1] === 'applications' ? 'Application review' : 'Edit draft'; crumbs.push({ label: l }); title = l }
  }
  crumbs[crumbs.length - 1].to = undefined
  return { title, crumbs }
}
