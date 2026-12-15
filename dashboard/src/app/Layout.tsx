import { Suspense, useMemo, useRef, useState, useEffect } from 'react'
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom'
import { Bell, ChevronDown, ChevronLeft, ChevronRight, LogOut, MapPin, Search, UserCog, Wifi, WifiOff, RefreshCw } from 'lucide-react'
import { api } from '@/api'
import { config } from '@/config'
import { ROLE_LABEL, CATEGORY_LABEL } from '@/domain/labels'
import { SyntheticBanner } from '@/components/domain'
import { ErrorBoundary } from '@/components/ErrorBoundary'
import { clsx, Loading } from '@/components/ui'
import { fmtTime } from '@/lib/format'
import { useAuth, useSession } from './auth'
import { useConnection } from './connection'
import { useNotifications, useSnapshot } from './data'
import { NAV, routeMeta, type NavItem } from './nav'

export function Layout() {
  const [collapsed, setCollapsed] = useState(() => localStorage.getItem('tibaready.sidebar') === 'collapsed')
  useEffect(() => { localStorage.setItem('tibaready.sidebar', collapsed ? 'collapsed' : 'open') }, [collapsed])
  useEffect(() => {
    const mq = window.matchMedia('(max-width: 1100px)')
    if (mq.matches) setCollapsed(true)
  }, [])
  return (
    <div className="flex h-full flex-col">
      {api.mode === 'demo' && <SyntheticBanner />}
      <div className="flex min-h-0 flex-1">
        <Sidebar collapsed={collapsed} onToggle={() => setCollapsed(c => !c)} />
        <div className="flex min-w-0 flex-1 flex-col">
          <TopBar />
          <main className="min-h-0 flex-1 overflow-y-auto">
            <div className="mx-auto max-w-[1680px] px-4 py-5 lg:px-6">
              <ErrorBoundary resetKey={useLocation().pathname}><Suspense fallback={<Loading label="Loading page…" />}><Outlet /></Suspense></ErrorBoundary>
            </div>
          </main>
        </div>
      </div>
    </div>
  )
}

function Sidebar({ collapsed, onToggle }: { collapsed: boolean; onToggle(): void }) {
  const s = useSession()
  const { can, logout } = useAuth()
  const loc = useLocation()
  const visible = (n: NavItem) => (!n.perm || can(n.perm)) && (!n.demoOnly || config.dataMode === 'demo')
  const [open, setOpen] = useState<Record<string, boolean>>({ '/facilities': true })

  return (
    <aside className={clsx('flex shrink-0 flex-col border-r border-line bg-white transition-[width] no-print', collapsed ? 'w-[68px]' : 'w-64')}>
      <div className="flex items-center gap-2.5 border-b border-line px-4 py-3.5">
        <img src="/tibaready-mark.svg" alt="TibaReady" className="size-8 shrink-0" />
        {!collapsed && (
          <div className="min-w-0">
            <div className="text-[15px] font-semibold leading-tight text-primary">TibaReady</div>
            <div className="truncate text-[11px] text-muted">County Administration · {s.county.name}</div>
          </div>
        )}
      </div>
      <nav className="flex-1 space-y-0.5 overflow-y-auto p-2" aria-label="Main">
        {NAV.filter(visible).map(item => {
          const kids = item.children?.filter(visible)
          if (kids?.length) {
            const active = loc.pathname.startsWith(item.to)
            const isOpen = open[item.to] ?? active
            if (collapsed) return kids.map(k => <Item key={k.to + k.label} item={k} collapsed />)
            return (
              <div key={item.to}>
                <button onClick={() => setOpen(o => ({ ...o, [item.to]: !isOpen }))} aria-expanded={isOpen}
                  className={clsx('flex w-full items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium', active ? 'text-primary' : 'text-ink/80 hover:bg-bg')}>
                  <item.icon className="size-[18px] shrink-0" />
                  <span className="flex-1 text-left">{item.label}</span>
                  <ChevronDown className={clsx('size-4 transition-transform', !isOpen && '-rotate-90')} />
                </button>
                {isOpen && <div className="ml-4 space-y-0.5 border-l border-line pl-2">{kids.map(k => <Item key={k.to + k.label} item={k} sub />)}</div>}
              </div>
            )
          }
          return <Item key={item.to} item={item} collapsed={collapsed} />
        })}
      </nav>
      <div className="border-t border-line p-2">
        {!collapsed && (
          <div className="px-2 py-2">
            <div className="truncate text-sm font-medium">{s.user.fullName}</div>
            <div className="truncate text-xs text-muted">{s.user.designation}</div>
            <div className="mt-1 truncate text-[11px] font-medium text-teal">{ROLE_LABEL[s.user.role]}</div>
          </div>
        )}
        <Link to="/settings#profile" title="Profile settings" className="flex items-center gap-3 rounded-lg px-3 py-2 text-sm text-ink/80 hover:bg-bg"><UserCog className="size-[18px]" />{!collapsed && 'Profile settings'}</Link>
        <button onClick={logout} title="Log out" className="flex w-full items-center gap-3 rounded-lg px-3 py-2 text-sm text-ink/80 hover:bg-critical-50 hover:text-critical"><LogOut className="size-[18px]" />{!collapsed && 'Log out'}</button>
        <button onClick={onToggle} className="mt-1 flex w-full items-center gap-3 rounded-lg px-3 py-2 text-xs text-muted hover:bg-bg" aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}>
          {collapsed ? <ChevronRight className="size-4" /> : <><ChevronLeft className="size-4" />Collapse</>}
        </button>
      </div>
    </aside>
  )
}

function Item({ item, collapsed, sub }: { item: NavItem; collapsed?: boolean; sub?: boolean }) {
  return (
    <NavLink to={item.to} end={item.end} title={collapsed ? item.label : undefined}
      className={({ isActive }) => clsx('flex items-center gap-3 rounded-lg px-3 text-sm font-medium transition-colors',
        sub ? 'py-1.5' : 'py-2', collapsed && 'justify-center px-0',
        isActive ? 'bg-primary text-white' : 'text-ink/80 hover:bg-bg', item.demoOnly && !collapsed && 'mt-3 border border-dashed border-warning/50')}>
      <item.icon className={clsx('shrink-0', sub ? 'size-4' : 'size-[18px]')} />
      {!collapsed && <span className="truncate">{item.label}</span>}
    </NavLink>
  )
}

function TopBar() {
  const s = useSession()
  const { logout } = useAuth()
  const loc = useLocation()
  const meta = routeMeta(loc.pathname)
  const conn = useConnection()
  const notes = useNotifications()
  const unread = notes.data?.filter(n => !n.readBy.includes(s.user.id)).length ?? 0
  const [menu, setMenu] = useState(false)

  return (
    <header className="flex shrink-0 items-center gap-4 border-b border-line bg-white px-4 py-2.5 lg:px-6 no-print">
      <div className="min-w-0 flex-1">
        <nav aria-label="Breadcrumb" className="flex items-center gap-1 text-[11px] text-muted">
          {meta.crumbs.map((c, i) => (
            <span key={i} className="flex items-center gap-1">
              {i > 0 && <ChevronRight className="size-3" />}
              {c.to ? <Link to={c.to} className="hover:text-primary">{c.label}</Link> : <span>{c.label}</span>}
            </span>
          ))}
        </nav>
        <div className="flex items-center gap-2">
          <h1 className="truncate text-base font-semibold">{meta.title}</h1>
          <span className="hidden items-center gap-1 rounded-full bg-bg px-2 py-0.5 text-[11px] text-muted md:flex"><MapPin className="size-3" />{s.county.name} County</span>
        </div>
      </div>
      <GlobalSearch />
      <ConnectionPill state={conn.state} lastSync={conn.lastSync} />
      <Link to="/notifications" className="relative rounded-lg p-2 text-ink/70 hover:bg-bg" aria-label={`Notifications, ${unread} unread`}>
        <Bell className="size-5" />
        {unread > 0 && <span className="absolute right-0.5 top-0.5 grid min-w-4 place-items-center rounded-full bg-critical px-1 text-[10px] font-semibold text-white">{unread > 99 ? '99+' : unread}</span>}
      </Link>
      <div className="relative">
        <button onClick={() => setMenu(m => !m)} className="flex items-center gap-2 rounded-lg px-2 py-1 hover:bg-bg" aria-haspopup="menu" aria-expanded={menu}>
          <span className="grid size-8 place-items-center rounded-full bg-primary-50 text-xs font-semibold text-primary">{s.user.fullName.split(' ').filter(w => !w.endsWith('.')).map(w => w[0]).slice(0, 2).join('')}</span>
          <ChevronDown className="size-4 text-muted" />
        </button>
        {menu && (
          <div className="card absolute right-0 top-11 z-40 w-64 p-1" role="menu" onMouseLeave={() => setMenu(false)}>
            <div className="border-b border-line px-3 py-2">
              <div className="text-sm font-medium">{s.user.fullName}</div>
              <div className="text-xs text-muted">{ROLE_LABEL[s.user.role]}</div>
              <div className="text-xs text-muted">{s.user.email}</div>
            </div>
            <Link to="/settings#profile" onClick={() => setMenu(false)} className="block rounded px-3 py-2 text-sm hover:bg-bg" role="menuitem">Profile settings</Link>
            <button onClick={logout} className="block w-full rounded px-3 py-2 text-left text-sm text-critical hover:bg-critical-50" role="menuitem">Log out</button>
          </div>
        )}
      </div>
    </header>
  )
}

function ConnectionPill({ state, lastSync }: { state: 'connected' | 'synchronising' | 'offline'; lastSync: Date | null }) {
  const demo = api.mode === 'demo'
  const cfg = {
    connected: { icon: Wifi, cls: 'text-success bg-success-50 border-success/20', label: demo ? 'Connected (demo store)' : 'Connected' },
    synchronising: { icon: RefreshCw, cls: 'text-primary bg-primary-50 border-primary-100', label: 'Synchronising' },
    offline: { icon: WifiOff, cls: 'text-critical bg-critical-50 border-critical/20', label: 'Offline' },
  }[state]
  return (
    <div className={clsx('hidden items-center gap-2 rounded-lg border px-2.5 py-1 text-xs lg:flex', cfg.cls)} role="status" title={demo ? 'Demo mode: data comes from the in-browser synthetic store, not a live TibaReady server.' : undefined}>
      <cfg.icon className={clsx('size-3.5', state === 'synchronising' && 'animate-spin')} />
      <div className="leading-tight">
        <div className="font-medium">{cfg.label}</div>
        <div className="text-[10px] opacity-80">Last sync {lastSync ? fmtTime(lastSync.toISOString()) : '—'}</div>
      </div>
    </div>
  )
}

function GlobalSearch() {
  const [q, setQ] = useState('')
  const [open, setOpen] = useState(false)
  const nav = useNavigate()
  const snap = useSnapshot()
  const ref = useRef<HTMLDivElement>(null)
  const results = useMemo(() => {
    const t = q.trim().toLowerCase()
    if (t.length < 2 || !snap.data) return []
    const fname = (id?: string) => snap.data.facilities.find(f => f.id === id)?.name ?? ''
    const refs = snap.data.referrals.filter(r => r.reference.toLowerCase().includes(t) || r.patientRef.toLowerCase().includes(t)).slice(0, 5)
      .map(r => ({ to: `/referrals/${r.id}`, label: r.reference, sub: `${CATEGORY_LABEL[r.category]} · ${fname(r.referringFacilityId)}` }))
    const facs = snap.data.facilities.filter(f => f.name.toLowerCase().includes(t) || f.registrationCode.toLowerCase().includes(t)).slice(0, 5)
      .map(f => ({ to: `/network/${f.id}`, label: f.name, sub: `${f.registrationCode} · ${f.subCounty}` }))
    const escs = snap.data.escalations.filter(e => e.reference.toLowerCase().includes(t)).slice(0, 3)
      .map(e => ({ to: `/escalations/${e.id}`, label: e.reference, sub: 'Escalation' }))
    return [...refs, ...facs, ...escs]
  }, [q, snap.data])
  useEffect(() => {
    const h = (e: MouseEvent) => { if (!ref.current?.contains(e.target as Node)) setOpen(false) }
    document.addEventListener('mousedown', h)
    return () => document.removeEventListener('mousedown', h)
  }, [])
  return (
    <div ref={ref} className="relative hidden w-72 md:block">
      <Search className="pointer-events-none absolute left-2.5 top-2.5 size-4 text-muted" />
      <input value={q} onChange={e => { setQ(e.target.value); setOpen(true) }} onFocus={() => setOpen(true)}
        onKeyDown={e => { if (e.key === 'Enter' && results[0]) { nav(results[0].to); setOpen(false); setQ('') } }}
        className="input pl-8" placeholder="Search referral, patient ref, facility…" aria-label="Search" />
      {open && q.trim().length >= 2 && (
        <div className="card absolute left-0 right-0 top-11 z-40 max-h-80 overflow-auto p-1">
          {results.length === 0 ? <div className="px-3 py-2 text-xs text-muted">No matches</div> : results.map(r => (
            <button key={r.to} onClick={() => { nav(r.to); setOpen(false); setQ('') }} className="block w-full rounded px-3 py-2 text-left hover:bg-bg">
              <div className="text-sm font-medium">{r.label}</div>
              <div className="text-xs text-muted">{r.sub}</div>
            </button>
          ))}
        </div>
      )}
    </div>
  )
}
