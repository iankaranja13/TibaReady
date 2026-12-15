import { useMemo } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { Building2, CheckCircle2, ClipboardCheck, FilePlus2, FileStack, PauseCircle, Search, Share2 } from 'lucide-react'
import type { FacilityAdminStatus } from '@/api/types'
import { useAuth } from '@/app/auth'
import { useApplications, useSnapshot } from '@/app/data'
import { AdminStatusBadge } from '@/components/domain'
import { Button, Card, Empty, ErrorState, Loading, Notice, PageHeader, Select, Stat, Table } from '@/components/ui'
import { ADMIN_STATUS_LABEL, OWNERSHIP_LABEL } from '@/domain/labels'
import { fmtDate } from '@/lib/format'

export function FacilitiesPage() {
  const snap = useSnapshot()
  const apps = useApplications()
  const { can } = useAuth()
  const nav = useNavigate()
  const [params, setParams] = useSearchParams()
  const status = (params.get('status') ?? '') as FacilityAdminStatus | ''
  const receiving = params.get('receiving') === '1'
  const q = params.get('q') ?? ''
  const set = (k: string, v: string) => { const p = new URLSearchParams(params); if (v) p.set(k, v); else p.delete(k); setParams(p, { replace: true }) }

  const d = snap.data
  const rows = useMemo(() => (d?.facilities ?? []).filter(f =>
    (!status || f.adminStatus === status) && (!receiving || (f.adminStatus === 'active' && f.participation.canReceive)) &&
    (!q || f.name.toLowerCase().includes(q.toLowerCase()) || f.registrationCode.toLowerCase().includes(q.toLowerCase())),
  ).sort((a, b) => a.name.localeCompare(b.name)), [d, status, receiving, q])

  if (snap.isLoading) return <Loading />
  if (snap.error || !d) return <ErrorState error={snap.error} retry={() => snap.refetch()} />
  const f = d.facilities
  const pendingApps = apps.data?.filter(a => ['submitted', 'under_review', 'info_required'].includes(a.status)).length

  return (
    <>
      <PageHeader title="Facility Management" subtitle="Register, verify and maintain facilities participating in the county referral network."
        actions={can('facilities:register') && <Button variant="primary" icon={FilePlus2} onClick={() => nav('/facilities/register')}>Register facility</Button>} />
      <div className="grid grid-cols-2 gap-3 md:grid-cols-3 2xl:grid-cols-6">
        <Stat label="Total registered" value={f.length} hint="All facility records" icon={Building2} to="/facilities" />
        <Stat label="Active" value={f.filter(x => x.adminStatus === 'active').length} hint="Approved participants" icon={CheckCircle2} tone="success" to="/facilities?status=active" />
        <Stat label="Pending applications" value={pendingApps ?? '…'} hint="Submitted, in review or awaiting info" icon={FileStack} tone="primary" to="/facilities/applications" />
        <Stat label="Awaiting verification" value={f.filter(x => x.adminStatus === 'pending_verification').length} hint="Not yet eligible for referrals" icon={ClipboardCheck} tone="warning" to={can('applications:review') ? '/facilities/pending' : '/facilities?status=pending_verification'} />
        <Stat label="Suspended" value={f.filter(x => x.adminStatus === 'suspended').length} hint="Excluded from recommendations" icon={PauseCircle} tone="critical" to="/facilities?status=suspended" />
        <Stat label="Enabled to receive" value={f.filter(x => x.adminStatus === 'active' && x.participation.canReceive).length} hint="Active and configured to receive" icon={Share2} tone="teal" to="/facilities?receiving=1" />
      </div>

      <Notice className="mt-4" tone="primary">
        <strong>Administrative status ≠ operational readiness.</strong> An <em>active</em> facility is an approved network participant, but may currently lack blood, theatre or beds; it will not be recommended for referrals needing a resource it cannot currently provide. <em>Suspended</em> or <em>inactive</em> facilities are excluded from all new recommendations; their historical referrals and audit records are preserved.
      </Notice>

      <Card className="mt-4" title="All facilities" bodyClass="p-0">
        <div className="flex flex-wrap items-center gap-2 border-b border-line p-3">
          <div className="relative w-64"><Search className="pointer-events-none absolute left-2.5 top-2 size-4 text-muted" /><input className="input py-1.5 pl-8" placeholder="Name or registration code" value={q} onChange={e => set('q', e.target.value)} aria-label="Search facilities" /></div>
          <Select value={status} onChange={v => set('status', v)} placeholder="All statuses" options={(Object.keys(ADMIN_STATUS_LABEL) as FacilityAdminStatus[]).map(v => ({ value: v, label: ADMIN_STATUS_LABEL[v] }))} />
          {receiving && <Button size="sm" variant="ghost" onClick={() => set('receiving', '')}>Showing: enabled to receive ×</Button>}
          <span className="ml-auto text-xs text-muted">{rows.length} facilities</span>
        </div>
        {rows.length === 0 ? <Empty title="No facilities match" /> : (
          <Table>
            <thead className="bg-bg/60"><tr>{['Facility', 'Registration code', 'Level', 'Type', 'Sub-county', 'Verified capabilities', 'Receives referrals', 'Administrative status', 'Last updated'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
            <tbody className="divide-y divide-line">
              {rows.map(x => (
                <tr key={x.id} className="cursor-pointer hover:bg-bg/60" onClick={() => nav(`/facilities/${x.id}`)}>
                  <td className="td font-medium text-primary">{x.name}</td>
                  <td className="td font-mono text-xs">{x.registrationCode}</td>
                  <td className="td">Level {x.level}</td>
                  <td className="td">{OWNERSHIP_LABEL[x.ownership]}</td>
                  <td className="td">{x.subCounty}</td>
                  <td className="td tabular-nums">{x.capabilities.filter(c => c.verification === 'verified').length} / {x.capabilities.filter(c => c.declared).length} declared</td>
                  <td className="td">{x.participation.canReceive ? `${x.participation.receivableCategories.length} categories` : <span className="text-muted">No</span>}</td>
                  <td className="td"><AdminStatusBadge status={x.adminStatus} /></td>
                  <td className="td text-xs text-muted">{fmtDate(x.updatedAt)}</td>
                </tr>
              ))}
            </tbody>
          </Table>
        )}
      </Card>
      {apps.data && pendingApps ? <p className="mt-3 text-xs text-muted">{pendingApps} application(s) in progress. <Link className="link" to="/facilities/applications">Review applications →</Link></p> : null}
    </>
  )
}
