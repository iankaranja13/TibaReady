import { useMemo, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { Clock, Info, Lightbulb } from 'lucide-react'
import type { ResourceKey } from '@/api/types'
import { useSnapshot, useReadinessHistory } from '@/app/data'
import { useLookups } from '@/app/lookups'
import { ReadinessBadge, ReadinessCell, ReferralStatusBadge, readinessTone } from '@/components/domain'
import { Badge, Card, Empty, ErrorState, Loading, Notice, PageHeader, Select, Table, Tabs } from '@/components/ui'
import { ACTIVE_STATUSES, CAPABILITY_LABEL, CATEGORIES, CATEGORY_LABEL, CATEGORY_PROTOCOL, DECLINE_REASON_LABEL, READINESS_LABEL, RESOURCES, RESOURCE_LABEL } from '@/domain/labels'
import { effectiveReadiness, median, readinessSummary, type ReadinessSummary } from '@/domain/rules'
import { fmtAgo, fmtDateTime } from '@/lib/format'

type Tab = 'matrix' | 'freshness' | 'history' | 'insights'
const DAY = 864e5

export function ReadinessPage() {
  const snap = useSnapshot()
  const L = useLookups(snap.data)
  const [params, setParams] = useSearchParams()
  const [tab, setTab] = useState<Tab>((params.get('tab') as Tab) || 'matrix')
  const summaryFilter = (params.get('summary') ?? '') as ReadinessSummary | ''
  const d = snap.data

  const rows = useMemo(() => {
    if (!d) return []
    return d.facilities.filter(f => f.adminStatus === 'active' && f.participation.canReceive)
      .map(f => { const eff = effectiveReadiness(f.id, d.readiness, d.settings); return { f, eff, summary: readinessSummary(eff) } })
      .sort((a, b) => a.f.name.localeCompare(b.f.name))
  }, [d])

  if (snap.isLoading) return <Loading />
  if (snap.error || !d) return <ErrorState error={snap.error} retry={() => snap.refetch()} />

  const stale = rows.flatMap(r => RESOURCES.filter(res => r.eff[res].stale).map(res => {
    const affected = d.referrals.filter(x => x.receivingFacilityId === r.f.id && ACTIVE_STATUSES.includes(x.status) && x.status !== 'declined' && x.requiredResources.includes(res))
    return { r, res, rec: r.eff[res].record, affected }
  })).sort((a, b) => b.affected.length - a.affected.length || (a.rec?.updatedAt ?? '').localeCompare(b.rec?.updatedAt ?? ''))

  return (
    <>
      <PageHeader title="Facility Readiness" subtitle="County-wide view of resources needed for maternal emergency referrals, as reported by receiving-facility staff on the Android app. Read-only: county administrators cannot overwrite readiness." />
      <Notice tone="primary" icon={Info} className="mb-4">
        Readiness older than <strong>{d.settings.readinessFreshnessHours} hours</strong> is shown as <strong>UNKNOWN</strong>, never as available; the last reported value appears only in the cell tooltip. The freshness period is configured in Settings.
      </Notice>
      <Tabs value={tab} onChange={t => { setTab(t); const p = new URLSearchParams(params); p.set('tab', t); setParams(p, { replace: true }) }} tabs={[
        { value: 'matrix', label: 'Readiness matrix', count: rows.length }, { value: 'freshness', label: 'Freshness', count: stale.length },
        { value: 'history', label: 'History' }, { value: 'insights', label: 'Operational insights' },
      ]} />

      {tab === 'matrix' && (
        <Card bodyClass="p-0">
          <div className="flex flex-wrap items-center gap-3 border-b border-line p-3">
            <Select value={summaryFilter} onChange={v => { const p = new URLSearchParams(params); if (v) p.set('summary', v); else p.delete('summary'); setParams(p, { replace: true }) }} placeholder="All facilities"
              options={[{ value: 'available', label: 'All resources available' }, { value: 'limited', label: 'Limited / partly unknown' }, { value: 'unavailable', label: 'Some unavailable' }, { value: 'unknown', label: 'Unknown / stale' }] as { value: ReadinessSummary; label: string }[]} />
            <div className="ml-auto flex flex-wrap gap-3 text-xs">{(['available', 'limited', 'unavailable', 'unknown'] as const).map(s => <ReadinessBadge key={s} status={s} />)}<span className="text-muted">Hover a cell for details</span></div>
          </div>
          {rows.length === 0 ? <Empty title="No active receiving facilities" /> : (
            <Table>
              <thead className="bg-bg/60"><tr><th className="th">Facility</th>{RESOURCES.map(r => <th key={r} className="th text-center">{RESOURCE_LABEL[r]}</th>)}</tr></thead>
              <tbody className="divide-y divide-line">
                {rows.filter(r => !summaryFilter || r.summary === summaryFilter).map(({ f, eff }) => (
                  <tr key={f.id}>
                    <td className="td min-w-52"><Link className="link font-medium" to={`/network/${f.id}`}>{f.name}</Link><div className="text-[11px] text-muted">Level {f.level} · {f.subCounty}</div></td>
                    {RESOURCES.map(res => <td key={res} className="px-1.5 py-2"><ReadinessCell eff={eff[res]} resourceLabel={RESOURCE_LABEL[res]} updatedByName={eff[res].record ? L.userName(eff[res].record!.updatedBy) : undefined} /></td>)}
                  </tr>
                ))}
              </tbody>
            </Table>
          )}
        </Card>
      )}

      {tab === 'freshness' && (
        <Card title="Outdated readiness information" subtitle="Resources not updated within the freshness period, with active referrals that depend on them" icon={Clock} bodyClass="p-0">
          {stale.length === 0 ? <Empty title="All readiness information is fresh" /> : (
            <Table>
              <thead className="bg-bg/60"><tr>{['Facility', 'Resource', 'Last update', 'Last reported', 'Freshness', 'Active referrals potentially affected'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
              <tbody className="divide-y divide-line">
                {stale.map(({ r, res, rec, affected }) => (
                  <tr key={r.f.id + res} className={affected.length ? 'bg-warning-50/40' : ''}>
                    <td className="td"><Link className="link" to={`/network/${r.f.id}`}>{r.f.name}</Link></td>
                    <td className="td">{RESOURCE_LABEL[res]}</td>
                    <td className="td whitespace-nowrap text-xs">{rec ? `${fmtDateTime(rec.updatedAt)} (${fmtAgo(rec.updatedAt)})` : 'Never reported'}</td>
                    <td className="td text-xs text-muted">{rec ? `${READINESS_LABEL[rec.status]} (not trusted)` : '—'}</td>
                    <td className="td"><Badge tone="unknown">Stale → Unknown</Badge></td>
                    <td className="td">{affected.length ? <div className="flex flex-wrap gap-1.5">{affected.map(x => <Link key={x.id} to={`/referrals/${x.id}`} className="inline-flex items-center gap-1 text-xs"><span className="link">{x.reference}</span><ReferralStatusBadge status={x.status} /></Link>)}</div> : <span className="text-xs text-muted">None</span>}</td>
                  </tr>
                ))}
              </tbody>
            </Table>
          )}
        </Card>
      )}

      {tab === 'history' && <HistoryTab facilities={rows.map(r => r.f)} userName={L.userName} />}
      {tab === 'insights' && <InsightsTab />}
    </>
  )
}

function HistoryTab({ facilities, userName }: { facilities: { id: string; name: string }[]; userName(id?: string): string }) {
  const [facilityId, setFacilityId] = useState(facilities[0]?.id ?? '')
  const [resource, setResource] = useState<ResourceKey | ''>('blood')
  const q = useReadinessHistory({ facilityId: facilityId || undefined, resource: resource || undefined, from: new Date(Date.now() - 30 * DAY).toISOString() })
  const recs = q.data ?? []
  // Timeline strip: each record holds until the next. Periods before the first record are blank.
  const strip = useMemo(() => {
    if (!resource || !facilityId) return []
    const asc = [...recs].reverse()
    const start = Date.now() - 30 * DAY
    return asc.map((r, i) => {
      const a = Math.max(start, +new Date(r.updatedAt)); const b = i + 1 < asc.length ? +new Date(asc[i + 1].updatedAt) : Date.now()
      return { r, left: ((a - start) / (30 * DAY)) * 100, width: Math.max(0.3, ((b - a) / (30 * DAY)) * 100) }
    })
  }, [recs, resource, facilityId])
  return (
    <Card title="Readiness history (last 30 days)" subtitle="Recorded changes only. Periods with no record are left blank; nothing is inferred." bodyClass="p-0">
      <div className="flex flex-wrap gap-2 border-b border-line p-3">
        <Select value={facilityId} onChange={setFacilityId} placeholder="All facilities" options={facilities.map(f => ({ value: f.id, label: f.name }))} />
        <Select value={resource} onChange={setResource} placeholder="All resources" options={RESOURCES.map(r => ({ value: r, label: RESOURCE_LABEL[r] }))} />
      </div>
      {q.isLoading ? <Loading /> : q.error ? <ErrorState error={q.error} /> : (
        <>
          {strip.length > 0 && (
            <div className="border-b border-line p-4">
              <div className="relative h-6 rounded bg-bg" role="img" aria-label="Status timeline">
                {strip.map(s => <div key={s.r.id} title={`${READINESS_LABEL[s.r.status]} from ${fmtDateTime(s.r.updatedAt)}`} className="absolute top-0 h-6 border-r-2 border-white" style={{ left: `${s.left}%`, width: `${s.width}%`, background: { success: '#16845B', warning: '#D99A24', critical: '#D64545', unknown: '#8A96A3' }[readinessTone[s.r.status] as 'success'] ?? '#8A96A3' }} />)}
              </div>
              <div className="mt-1 flex justify-between text-[10px] text-muted"><span>30 days ago</span><span>Now</span></div>
              <p className="mt-1 text-[11px] text-muted">Each segment shows the status as last reported, until the next report. Freshness rules still apply to the current value.</p>
            </div>
          )}
          {recs.length === 0 ? <Empty title="No readiness records in this period" /> : (
            <Table className="max-h-96">
              <thead className="sticky top-0 bg-white"><tr>{['Time', 'Facility', 'Resource', 'Reported status', 'Updated by'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
              <tbody className="divide-y divide-line">{recs.slice(0, 300).map(r => <tr key={r.id}><td className="td whitespace-nowrap text-xs">{fmtDateTime(r.updatedAt)}</td><td className="td text-xs">{facilities.find(f => f.id === r.facilityId)?.name}</td><td className="td">{RESOURCE_LABEL[r.resource]}</td><td className="td"><ReadinessBadge status={r.status} /></td><td className="td text-xs">{userName(r.updatedBy)}</td></tr>)}</tbody>
            </Table>
          )}
        </>
      )}
    </Card>
  )
}

function InsightsTab() {
  const snap = useSnapshot()
  const hist = useReadinessHistory({ from: new Date(Date.now() - 30 * DAY).toISOString() })
  const d = snap.data!
  const receivers = d.facilities.filter(f => f.adminStatus === 'active' && f.participation.canReceive)
  if (hist.isLoading) return <Loading />
  const recs = hist.data ?? []

  const unavailByRes = RESOURCES.map(res => { const rs = recs.filter(r => r.resource === res); return { res, n: rs.filter(r => r.status === 'unavailable').length, total: rs.length } }).filter(x => x.total).sort((a, b) => b.n / b.total - a.n / a.total)
  const gaps = receivers.map(f => {
    const ts = [...new Set(recs.filter(r => r.facilityId === f.id).map(r => r.updatedAt.slice(0, 13)))].sort().map(t => +new Date(t + ':00:00Z'))
    const g = ts.slice(1).map((t, i) => (t - ts[i]) / 36e5)
    return { f, updates: ts.length, medianGapH: median(g) }
  }).filter(x => x.updates === 0 || (x.medianGapH ?? 0) > d.settings.readinessFreshnessHours).sort((a, b) => a.updates - b.updates)
  const coverage = CATEGORIES.map(cat => ({ cat, n: receivers.filter(f => f.participation.receivableCategories.includes(cat) && CATEGORY_PROTOCOL[cat].capabilities.every(k => f.capabilities.find(c => c.key === k)?.verification === 'verified')).length }))
  const since = new Date(Date.now() - 30 * DAY).toISOString()
  const declines = d.decisions.filter(x => x.decision === 'declined' && x.at >= since)
  const reasons = Object.entries(declines.reduce<Record<string, number>>((m, x) => { if (x.reason) m[x.reason] = (m[x.reason] ?? 0) + 1; return m }, {})).sort((a, b) => b[1] - a[1])
  const unverifiedDeclared = d.facilities.filter(f => f.adminStatus === 'active').flatMap(f => f.capabilities.filter(c => c.declared && c.verification !== 'verified').map(c => ({ f, c })))

  return (
    <div className="space-y-4">
      <Notice tone="neutral" icon={Lightbulb}>Operational insights calculated from recorded data (last 30 days). They support county planning and are not clinical recommendations.</Notice>
      <div className="grid gap-4 xl:grid-cols-2">
        <Card title="Frequently unavailable resources" subtitle="Share of readiness reports marked unavailable">
          {unavailByRes.length === 0 ? <Empty title="No readiness reports" /> : <ul className="space-y-2">{unavailByRes.map(x => (
            <li key={x.res} className="text-sm"><div className="flex justify-between"><span>{RESOURCE_LABEL[x.res]}</span><span className="tabular-nums text-muted">{x.n} / {x.total} reports</span></div>
              <div className="mt-1 h-1.5 rounded-full bg-bg"><div className="h-1.5 rounded-full bg-critical" style={{ width: `${(100 * x.n) / x.total}%` }} /></div></li>))}</ul>}
        </Card>
        <Card title="Inconsistent readiness updates" subtitle={`Facilities whose typical gap between updates exceeds ${d.settings.readinessFreshnessHours} h`}>
          {gaps.length === 0 ? <p className="text-sm text-muted">All receiving facilities update within the freshness period.</p> : <ul className="space-y-1.5">{gaps.map(g => <li key={g.f.id} className="flex justify-between text-sm"><Link className="link" to={`/network/${g.f.id}`}>{g.f.name}</Link><span className="text-xs text-muted">{g.updates === 0 ? 'No updates in 30 days' : `${g.updates} update sessions · median gap ${Math.round(g.medianGapH!)} h`}</span></li>)}</ul>}
        </Card>
        <Card title="Verified capability coverage" subtitle="Active facilities able to receive each category with all required capabilities verified">
          <ul className="space-y-1.5">{coverage.map(c => <li key={c.cat} className="flex items-center justify-between text-sm"><span>{CATEGORY_LABEL[c.cat]}</span>{c.n <= 1 ? <Badge tone={c.n === 0 ? 'critical' : 'warning'}>{c.n} facilit{c.n === 1 ? 'y' : 'ies'}: potential bottleneck</Badge> : <span className="tabular-nums text-muted">{c.n} facilities</span>}</li>)}</ul>
          {unverifiedDeclared.length > 0 && <p className="mt-3 text-xs text-muted">Declared but unverified at active facilities: {unverifiedDeclared.map(x => `${CAPABILITY_LABEL[x.c.key]} (${x.f.name})`).join('; ')}.</p>}
        </Card>
        <Card title="Decline reasons (last 30 days)" subtitle={`${declines.length} decline decisions`}>
          {reasons.length === 0 ? <p className="text-sm text-muted">No declines recorded.</p> : <ul className="space-y-1.5">{reasons.map(([k, n]) => <li key={k} className="flex justify-between text-sm"><span>{DECLINE_REASON_LABEL[k as keyof typeof DECLINE_REASON_LABEL]}</span><span className="tabular-nums">{n}</span></li>)}</ul>}
        </Card>
      </div>
    </div>
  )
}
