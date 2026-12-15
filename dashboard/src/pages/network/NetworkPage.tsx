import { useMemo } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { Building2, CheckCircle2, CircleHelp, FilterX, Gauge, Search, Share2, TriangleAlert, XCircle } from 'lucide-react'
import type { CapabilityKey, FacilityAdminStatus, FacilityOwnership } from '@/api/types'
import { useSession } from '@/app/auth'
import { useSnapshot } from '@/app/data'
import { AdminStatusBadge, ReadinessBadge } from '@/components/domain'
import { Button, Card, Empty, ErrorState, Loading, PageHeader, Select, Stat, Table } from '@/components/ui'
import { ACTIVE_STATUSES, ADMIN_STATUS_LABEL, CAPABILITIES, CAPABILITY_LABEL, OWNERSHIP_LABEL } from '@/domain/labels'
import { effectiveReadiness, lastReadinessUpdate, readinessSummary, type ReadinessSummary } from '@/domain/rules'
import { fmtAgo } from '@/lib/format'

const SUMMARY_LABEL: Record<ReadinessSummary, string> = { available: 'All available', limited: 'Limited', unavailable: 'Some unavailable', unknown: 'Unknown / stale' }

export function NetworkPage() {
  const snap = useSnapshot()
  const s = useSession()
  const nav = useNavigate()
  const [params, setParams] = useSearchParams()
  const get = (k: string) => params.get(k) ?? ''
  const set = (k: string, v: string) => { const p = new URLSearchParams(params); if (v) p.set(k, v); else p.delete(k); setParams(p, { replace: true }) }
  const d = snap.data

  const all = useMemo(() => (d?.facilities ?? []).map(f => {
    const eff = effectiveReadiness(f.id, d!.readiness, d!.settings)
    const hasReadiness = d!.readiness.some(r => r.facilityId === f.id)
    return {
      f, eff, hasReadiness,
      summary: hasReadiness ? readinessSummary(eff) : null,
      last: lastReadinessUpdate(f.id, d!.readiness),
      incoming: d!.referrals.filter(r => r.receivingFacilityId === f.id && ACTIVE_STATUSES.includes(r.status) && r.status !== 'declined').length,
      verified: f.capabilities.filter(c => c.verification === 'verified'),
    }
  }), [d])

  const rows = all.filter(x => {
    const t = get('q').toLowerCase()
    if (t && !(x.f.name.toLowerCase().includes(t) || x.f.registrationCode.toLowerCase().includes(t))) return false
    if (get('sub') && x.f.subCounty !== get('sub')) return false
    if (get('level') && String(x.f.level) !== get('level')) return false
    if (get('type') && x.f.ownership !== get('type')) return false
    if (get('status') && x.f.adminStatus !== get('status')) return false
    if (get('readiness') && x.summary !== get('readiness')) return false
    if (get('cap') && !x.verified.some(c => c.key === get('cap'))) return false
    if (get('part') === 'receive' && !x.f.participation.canReceive) return false
    if (get('part') === 'initiate_only' && (x.f.participation.canReceive || !x.f.participation.canInitiate)) return false
    return true
  }).sort((a, b) => a.f.name.localeCompare(b.f.name))

  if (snap.isLoading) return <Loading />
  if (snap.error || !d) return <ErrorState error={snap.error} retry={() => snap.refetch()} />
  const active = all.filter(x => x.f.adminStatus === 'active')
  const recv = active.filter(x => x.f.participation.canReceive)

  return (
    <>
      <PageHeader title="Facility Network" subtitle="Directory of facilities in the county referral network, with verified capabilities and current readiness kept separate." />
      <div className="grid grid-cols-2 gap-3 md:grid-cols-4 2xl:grid-cols-7">
        <Stat label="Total registered" value={all.length} icon={Building2} />
        <Stat label="Active" value={active.length} icon={CheckCircle2} tone="success" to="/network?status=active" />
        <Stat label="Approved to receive" value={recv.length} icon={Share2} tone="teal" to="/network?status=active&part=receive" />
        <Stat label="Readiness up to date" value={recv.filter(x => x.hasReadiness && !Object.values(x.eff).some(e => e.stale)).length} hint={`Within ${d.settings.readinessFreshnessHours} h`} icon={Gauge} tone="primary" />
        <Stat label="Limited readiness" value={recv.filter(x => x.summary === 'limited').length} icon={TriangleAlert} tone="warning" to="/network?readiness=limited" />
        <Stat label="Unavailable resources" value={recv.filter(x => x.summary === 'unavailable').length} icon={XCircle} tone="critical" to="/network?readiness=unavailable" />
        <Stat label="Stale / unknown" value={recv.filter(x => !x.hasReadiness || Object.values(x.eff).some(e => e.stale)).length} icon={CircleHelp} tone="unknown" to="/readiness" />
      </div>

      <Card className="mt-5" bodyClass="p-0">
        <div className="flex flex-wrap items-center gap-2 border-b border-line p-3">
          <div className="relative w-60"><Search className="pointer-events-none absolute left-2.5 top-2 size-4 text-muted" /><input className="input py-1.5 pl-8" placeholder="Facility or registration ID" value={get('q')} onChange={e => set('q', e.target.value)} aria-label="Search" /></div>
          <Select value={get('sub')} onChange={v => set('sub', v)} placeholder="All sub-counties" options={s.county.subCounties.map(x => ({ value: x, label: x }))} />
          <Select value={get('level')} onChange={v => set('level', v)} placeholder="All levels" options={['2', '3', '4', '5', '6'].map(x => ({ value: x, label: `Level ${x}` }))} />
          <Select value={get('type') as FacilityOwnership} onChange={v => set('type', v)} placeholder="All types" options={(Object.keys(OWNERSHIP_LABEL) as FacilityOwnership[]).map(x => ({ value: x, label: OWNERSHIP_LABEL[x] }))} />
          <Select value={get('status') as FacilityAdminStatus} onChange={v => set('status', v)} placeholder="Any admin status" options={(Object.keys(ADMIN_STATUS_LABEL) as FacilityAdminStatus[]).map(x => ({ value: x, label: ADMIN_STATUS_LABEL[x] }))} />
          <Select value={get('readiness') as ReadinessSummary} onChange={v => set('readiness', v)} placeholder="Any readiness" options={(Object.keys(SUMMARY_LABEL) as ReadinessSummary[]).map(x => ({ value: x, label: SUMMARY_LABEL[x] }))} />
          <Select value={get('cap') as CapabilityKey} onChange={v => set('cap', v)} placeholder="Any verified capability" options={CAPABILITIES.map(x => ({ value: x, label: CAPABILITY_LABEL[x] }))} />
          <Select<string> value={get('part')} onChange={v => set('part', v)} placeholder="Any participation" options={[{ value: 'receive', label: 'Receives referrals' }, { value: 'initiate_only', label: 'Initiates only' }]} />
          {[...params.keys()].length > 0 && <Button size="sm" variant="ghost" icon={FilterX} onClick={() => setParams({}, { replace: true })}>Clear</Button>}
          <span className="ml-auto text-xs text-muted">{rows.length} facilities</span>
        </div>
        {rows.length === 0 ? <Empty title="No facilities match these filters" /> : (
          <Table>
            <thead className="bg-bg/60"><tr>{['Facility', 'Registration ID', 'Level', 'Type', 'Sub-county', 'Location', 'Verified capabilities', 'Admin status', 'Current readiness', 'Last readiness update', 'Active incoming'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
            <tbody className="divide-y divide-line">
              {rows.map(x => (
                <tr key={x.f.id} className="cursor-pointer hover:bg-bg/60" onClick={() => nav(`/network/${x.f.id}`)}>
                  <td className="td font-medium text-primary">{x.f.name}</td>
                  <td className="td font-mono text-xs">{x.f.registrationCode}</td>
                  <td className="td">{x.f.level}</td>
                  <td className="td text-xs">{OWNERSHIP_LABEL[x.f.ownership]}</td>
                  <td className="td">{x.f.subCounty}</td>
                  <td className="td text-xs">{x.f.ward}{x.f.gps ? <span className="ml-1 text-muted" title={`${x.f.gps.lat}, ${x.f.gps.lng}`}>· GPS</span> : null}</td>
                  <td className="td text-xs" title={x.verified.map(c => CAPABILITY_LABEL[c.key]).join(', ')}>{x.verified.length ? `${x.verified.length} verified` : <span className="text-muted">None</span>}</td>
                  <td className="td"><AdminStatusBadge status={x.f.adminStatus} /></td>
                  <td className="td">{x.summary ? <ReadinessBadge status={x.summary} /> : <span className="text-xs text-muted">Not reported</span>}</td>
                  <td className="td whitespace-nowrap text-xs text-muted">{x.last ? fmtAgo(x.last) : '—'}</td>
                  <td className="td text-center tabular-nums">{x.incoming || <span className="text-muted">0</span>}</td>
                </tr>
              ))}
            </tbody>
          </Table>
        )}
      </Card>
    </>
  )
}
