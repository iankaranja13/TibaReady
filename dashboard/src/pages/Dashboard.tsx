import { useMemo, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { Activity, AlertTriangle, Ambulance, Building2, CheckCircle2, Clock, Gauge, ShieldAlert, Table2 } from 'lucide-react'
import { useSession } from '@/app/auth'
import { useOverview, useSnapshot } from '@/app/data'
import { useLookups } from '@/app/lookups'
import { ReferralStatusBadge, SeverityBadge } from '@/components/domain'
import { Button, Card, Empty, ErrorState, Loading, PageHeader, Stat, Table } from '@/components/ui'
import { ACTIVE_STATUSES, CATEGORY_LABEL } from '@/domain/labels'
import { attentionItems, dailyActivity, effectiveReadiness, readinessSummary, type ReadinessSummary } from '@/domain/rules'
import { ChartTooltip, Legend, SERIES, axisProps, gridProps } from '@/lib/charts'
import { fmtAgo, fmtDate, fmtDateTime, fmtTime } from '@/lib/format'

export type RangeKey = '7' | '30' | '90' | 'custom'

export function useDateRange(initial: RangeKey = '30') {
  const [key, setKey] = useState<RangeKey>(initial)
  const today = new Date().toISOString().slice(0, 10)
  const [custom, setCustom] = useState({ from: new Date(Date.now() - 30 * 864e5).toISOString().slice(0, 10), to: today })
  const range = useMemo(() => {
    if (key === 'custom') return { from: new Date(custom.from + 'T00:00:00'), to: new Date(custom.to + 'T23:59:59') }
    const to = new Date()
    const from = new Date(); from.setDate(from.getDate() - Number(key) + 1); from.setHours(0, 0, 0, 0)
    return { from, to }
  }, [key, custom])
  return { key, setKey, custom, setCustom, ...range }
}

export function DateRangePicker({ r }: { r: ReturnType<typeof useDateRange> }) {
  return (
    <div className="flex flex-wrap items-center gap-2">
      <div className="inline-flex rounded-lg border border-line bg-white p-0.5" role="group" aria-label="Date range">
        {(['7', '30', '90', 'custom'] as RangeKey[]).map(k => (
          <button key={k} onClick={() => r.setKey(k)} className={`rounded-md px-2.5 py-1 text-xs font-medium ${r.key === k ? 'bg-primary text-white' : 'text-muted hover:text-ink'}`}>
            {k === 'custom' ? 'Custom' : `Last ${k} days`}
          </button>
        ))}
      </div>
      {r.key === 'custom' && (
        <>
          <input type="date" className="input w-auto py-1 text-xs" value={r.custom.from} max={r.custom.to} onChange={e => r.setCustom(c => ({ ...c, from: e.target.value }))} aria-label="From" />
          <span className="text-xs text-muted">to</span>
          <input type="date" className="input w-auto py-1 text-xs" value={r.custom.to} min={r.custom.from} onChange={e => r.setCustom(c => ({ ...c, to: e.target.value }))} aria-label="To" />
        </>
      )}
    </div>
  )
}

export function DashboardPage() {
  const s = useSession()
  const snap = useSnapshot()
  const L = useLookups(snap.data)
  const nav = useNavigate()
  const r = useDateRange('30')
  const [showTable, setShowTable] = useState(false)

  const overview = useOverview()
  const d = snap.data
  const now = d ? new Date(d.serverTime).getTime() : Date.now()
  const computed = useMemo(() => {
    if (!d) return null
    const refs = d.referrals
    const openEsc = new Set(d.escalations.filter(e => !['resolved', 'closed'].includes(e.status)).map(e => e.referralId))
    const kpi = {
      active: refs.filter(x => ACTIVE_STATUSES.includes(x.status)).length,
      awaiting: refs.filter(x => x.status === 'submitted' || x.status === 'awaiting_response').length,
      accepted: refs.filter(x => x.status === 'accepted').length,
      transit: refs.filter(x => x.status === 'transferred' || x.status === 'in_transit').length,
      escalated: openEsc.size,
      facilities: d.facilities.filter(f => f.adminStatus === 'active').length,
    }
    const attention = attentionItems(refs, d.decisions, d.escalations, d.facilities, d.readiness, d.settings, now)
    const receiving = d.facilities.filter(f => f.adminStatus === 'active' && f.participation.canReceive)
    const ready: Record<ReadinessSummary, number> = { available: 0, limited: 0, unavailable: 0, unknown: 0 }
    for (const f of receiving) ready[readinessSummary(effectiveReadiness(f.id, d.readiness, d.settings, now))]++
    const recent = [...refs].sort((a, b) => b.updatedAt.localeCompare(a.updatedAt)).slice(0, 10)
    return { kpi, attention, ready, receivingCount: receiving.length, recent }
  }, [d, now])

  const series = useMemo(() => {
    if (!d) return []
    // dailyActivity buckets by local day and ignores records outside [from, to].
    return dailyActivity(d.referrals, d.decisions, d.escalations, r.from, r.to)
  }, [d, r.from, r.to])

  if (snap.isLoading) return <Loading />
  if (snap.error || !d || !computed) return <ErrorState error={snap.error} retry={() => snap.refetch()} />
  const { attention, ready, recent } = computed
  // Live backend: KPIs are calculated server-side; otherwise (demo, or overview unavailable) from the snapshot.
  const kpi = overview.data?.kpi ?? computed.kpi

  return (
    <>
      <PageHeader
        title="County Referral Overview"
        subtitle="Monitor maternal emergency referrals, facility readiness and referral coordination across your county."
        actions={<div className="text-right text-xs text-muted"><div className="font-medium text-ink">{s.county.name} County · {fmtDate(new Date().toISOString())}</div><div>Data as of {fmtTime(d.serverTime)}</div></div>}
      />

      <div className="grid grid-cols-2 gap-3 md:grid-cols-3 2xl:grid-cols-6">
        <Stat label="Active referrals" value={kpi.active} hint="Referrals currently in progress" icon={Activity} to="/referrals?scope=active" />
        <Stat label="Awaiting acceptance" value={kpi.awaiting} hint="No explicit accept/decline yet" icon={Clock} tone="warning" to="/referrals?status=awaiting_response" />
        <Stat label="Accepted" value={kpi.accepted} hint="Accepted; transfer not yet recorded" icon={CheckCircle2} tone="teal" to="/referrals?status=accepted" />
        <Stat label="Patients in transit" value={kpi.transit} hint="Accepted, transfer recorded" icon={Ambulance} tone="primary" to="/referrals?scope=transit" />
        <Stat label="Escalated referrals" value={kpi.escalated} hint="Open county-level coordination" icon={ShieldAlert} tone="critical" to="/escalations" />
        <Stat label="Active registered facilities" value={kpi.facilities} hint="Authorised network participants" icon={Building2} tone="success" to="/network?status=active" />
      </div>
      <p className="mt-1.5 text-[11px] text-muted">Point-in-time counts. Trend comparisons are not shown because historical snapshots of these counts are not yet recorded.</p>

      <Card className="mt-5 border-critical/30" icon={AlertTriangle}
        title={<span className="flex items-center gap-2">Requires immediate attention {attention.length > 0 && <span className="rounded-full bg-critical px-2 text-xs text-white">{attention.length}</span>}</span>}
        subtitle={`Administrative coordination thresholds: response > ${d.settings.responseThresholdMinutes} min (high) / > ${d.settings.criticalResponseThresholdMinutes} min (critical), ≥ ${d.settings.multipleDeclineThreshold} declines, readiness older than ${d.settings.readinessFreshnessHours} h. These are coordination SLAs, not clinical triage rules.`}
        bodyClass="p-0">
        {attention.length === 0 ? <Empty icon={CheckCircle2} title="No referrals currently need county attention" /> : (
          <Table>
            <thead className="bg-bg/60"><tr>{['Severity', 'Referral', 'Emergency category', 'Referring facility', 'Receiving facility', 'Since submission', 'Status', 'Reason for attention', ''].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
            <tbody className="divide-y divide-line">
              {attention.slice(0, 12).map(a => (
                <tr key={a.key} className="hover:bg-bg/50">
                  <td className="td"><SeverityBadge severity={a.severity} /></td>
                  <td className="td font-medium"><Link className="link" to={`/referrals/${a.referral.id}`}>{a.referral.reference}</Link></td>
                  <td className="td">{CATEGORY_LABEL[a.referral.category]}</td>
                  <td className="td">{L.facName(a.referral.referringFacilityId)}</td>
                  <td className="td">{a.referral.receivingFacilityId ? L.facName(a.referral.receivingFacilityId) : <span className="text-muted">None</span>}</td>
                  <td className="td whitespace-nowrap tabular-nums">{fmtAgo(a.referral.submittedAt, now).replace(' ago', '')}</td>
                  <td className="td"><ReferralStatusBadge status={a.referral.status} /></td>
                  <td className="td max-w-xs text-xs">{a.reason}</td>
                  <td className="td">
                    <div className="flex justify-end gap-1">
                      <Button size="sm" onClick={() => nav(`/referrals/${a.referral.id}`)}>View referral</Button>
                      {a.escalation && <Button size="sm" variant="primary" onClick={() => nav(`/escalations/${a.escalation!.id}`)}>Open escalation</Button>}
                      {a.facilityId && <Button size="sm" variant="ghost" onClick={() => nav(`/network/${a.facilityId}`)}>View facility</Button>}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </Table>
        )}
      </Card>

      <div className="mt-5 grid gap-5 xl:grid-cols-3">
        <Card className="xl:col-span-2" title="Referral activity" subtitle="Daily counts from referral and decision records"
          actions={<><DateRangePicker r={r} /><Button size="sm" variant="ghost" icon={Table2} onClick={() => setShowTable(t => !t)}>{showTable ? 'Chart' : 'Table'}</Button></>}>
          <Legend items={[{ label: 'Submitted', color: SERIES.submitted }, { label: 'Declined decisions', color: SERIES.declined }, { label: 'Accepted decisions', color: SERIES.accepted }, { label: 'Completed', color: SERIES.completed }]} />
          {showTable ? (
            <div className="mt-3 max-h-72 overflow-auto">
              <Table><thead><tr>{['Date', 'Submitted', 'Declined', 'Accepted', 'Completed'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
                <tbody className="divide-y divide-line">{series.filter(p => p.submitted + p.accepted + p.declined + p.completed > 0).map(p => <tr key={p.date}><td className="td">{fmtDate(p.date + 'T12:00:00')}</td><td className="td tabular-nums">{p.submitted}</td><td className="td tabular-nums">{p.declined}</td><td className="td tabular-nums">{p.accepted}</td><td className="td tabular-nums">{p.completed}</td></tr>)}</tbody>
              </Table>
            </div>
          ) : (
            <div className="mt-3 h-64">
              <ResponsiveContainer>
                <LineChart data={series} margin={{ top: 6, right: 8, left: -18, bottom: 0 }}>
                  <CartesianGrid {...gridProps} />
                  <XAxis dataKey="date" {...axisProps} tickFormatter={v => new Date(v + 'T12:00:00').toLocaleDateString('en-KE', { day: 'numeric', month: 'short' })} minTickGap={24} />
                  <YAxis {...axisProps} allowDecimals={false} />
                  <Tooltip content={<ChartTooltip labelFormatter={l => fmtDate(l + 'T12:00:00')} />} />
                  <Line type="monotone" dataKey="submitted" name="Submitted" stroke={SERIES.submitted} strokeWidth={2} dot={false} activeDot={{ r: 4 }} />
                  <Line type="monotone" dataKey="declined" name="Declined" stroke={SERIES.declined} strokeWidth={2} dot={false} activeDot={{ r: 4 }} />
                  <Line type="monotone" dataKey="accepted" name="Accepted" stroke={SERIES.accepted} strokeWidth={2} dot={false} activeDot={{ r: 4 }} />
                  <Line type="monotone" dataKey="completed" name="Completed" stroke={SERIES.completed} strokeWidth={2} dot={false} activeDot={{ r: 4 }} />
                </LineChart>
              </ResponsiveContainer>
            </div>
          )}
        </Card>

        <Card title="Facility readiness overview" icon={Gauge} subtitle={`${computed.receivingCount} active receiving facilities · stale data counts as unknown`} actions={<Link to="/readiness" className="link text-xs">Facility Readiness →</Link>}>
          <div className="space-y-2.5">
            {([
              ['available', 'All resources available', 'bg-success'],
              ['limited', 'Some resources limited or unknown', 'bg-warning'],
              ['unavailable', 'At least one resource unavailable', 'bg-critical'],
              ['unknown', 'Unknown / stale readiness', 'bg-unknown'],
            ] as const).map(([k, label, color]) => (
              <Link key={k} to={`/readiness?summary=${k}`} className="flex items-center gap-3 rounded-lg border border-line px-3 py-2.5 hover:border-primary/40">
                <span className={`size-2.5 rounded-full ${color}`} />
                <span className="flex-1 text-sm">{label}</span>
                <span className="text-lg font-semibold tabular-nums">{ready[k]}</span>
              </Link>
            ))}
          </div>
          <p className="mt-3 text-[11px] leading-relaxed text-muted">Operational readiness is reported by receiving-facility staff on the Android app and is separate from registered capability and administrative status.</p>
        </Card>
      </div>

      <Card className="mt-5" title="Recent referral activity" actions={<Link to="/referrals" className="link text-xs">All referrals →</Link>} bodyClass="p-0">
        <Table>
          <thead className="bg-bg/60"><tr>{['Referral ID', 'Emergency category', 'Referring facility', 'Receiving facility', 'Status', 'Submitted', 'Last update'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
          <tbody className="divide-y divide-line">
            {recent.map(x => (
              <tr key={x.id} className="cursor-pointer hover:bg-bg/60" onClick={() => nav(`/referrals/${x.id}`)}>
                <td className="td font-medium text-primary">{x.reference}</td>
                <td className="td">{CATEGORY_LABEL[x.category]}</td>
                <td className="td">{L.facName(x.referringFacilityId)}</td>
                <td className="td">{x.receivingFacilityId ? L.facName(x.receivingFacilityId) : '—'}</td>
                <td className="td"><ReferralStatusBadge status={x.status} /></td>
                <td className="td whitespace-nowrap">{fmtDateTime(x.submittedAt)}</td>
                <td className="td whitespace-nowrap text-muted">{fmtAgo(x.updatedAt, now)}</td>
              </tr>
            ))}
          </tbody>
        </Table>
      </Card>
    </>
  )
}
