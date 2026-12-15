import { useMemo, useState, type ReactNode } from 'react'
import { Bar, BarChart, CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { Download, Info, Printer, Table2 } from 'lucide-react'
import { useAuth, useSession } from '@/app/auth'
import { useSnapshot } from '@/app/data'
import { Badge, Button, Card, ErrorState, Loading, Notice, PageHeader, Select, Table } from '@/components/ui'
import { CAPABILITIES, CAPABILITY_LABEL, CATEGORIES, CATEGORY_LABEL, DECLINE_REASON_LABEL } from '@/domain/labels'
import type { DeclineReason } from '@/api/types'
import { dailyActivity, effectiveReadiness, localDay, median, performanceMetrics } from '@/domain/rules'
import { ChartTooltip, Legend, SERIES, SINGLE, axisProps, gridProps } from '@/lib/charts'
import { api } from '@/api'
import { useToast } from '@/components/Toast'
import { downloadCsv, fmtDate, fmtDuration, fmtPct } from '@/lib/format'
import { DateRangePicker, useDateRange } from './Dashboard'

const DECLINE_REASONS = Object.keys(DECLINE_REASON_LABEL) as DeclineReason[]

export function AnalyticsPage() {
  const snap = useSnapshot()
  const s = useSession()
  const { can } = useAuth()
  const r = useDateRange('90')
  const [sub, setSub] = useState('')
  const [fac, setFac] = useState('')
  const [tables, setTables] = useState(false)
  const toast = useToast()
  const d = snap.data

  const a = useMemo(() => {
    if (!d) return null
    const from = r.from.toISOString(), to = r.to.toISOString()
    const facSub = (id?: string) => d.facilities.find(f => f.id === id)?.subCounty
    const refs = d.referrals.filter(x => x.submittedAt >= from && x.submittedAt <= to && (!sub || facSub(x.referringFacilityId) === sub) && (!fac || x.referringFacilityId === fac || x.receivingFacilityId === fac || d.decisions.some(dd => dd.referralId === x.id && dd.facilityId === fac)))
    const ids = new Set(refs.map(x => x.id))
    const decisions = d.decisions.filter(x => ids.has(x.referralId) && (!fac || x.facilityId === fac || refs.find(rr => rr.id === x.referralId)?.referringFacilityId === fac))
    const escalations = d.escalations.filter(x => ids.has(x.referralId))
    const perf = performanceMetrics(refs, decisions, escalations)
    const daily = dailyActivity(refs, decisions, escalations, r.from, r.to)
    // weekly buckets for readability over long ranges
    const weeks: { week: string; submitted: number; accepted: number; declined: number; escalated: number }[] = []
    daily.forEach((p, i) => { if (i % 7 === 0) weeks.push({ week: p.date, submitted: 0, accepted: 0, declined: 0, escalated: 0 }); const w = weeks.at(-1)!; w.submitted += p.submitted; w.accepted += p.accepted; w.declined += p.declined; w.escalated += p.escalated })
    const categories = CATEGORIES.map(c => ({ name: CATEGORY_LABEL[c], value: refs.filter(x => x.category === c).length })).sort((x, y) => y.value - x.value)
    const respMins = refs.filter(x => x.firstResponseAt).map(x => (+new Date(x.firstResponseAt!) - +new Date(x.submittedAt)) / 60000).filter(m => m >= 0)
    const bins = [[0, 5], [5, 10], [10, 15], [15, 30], [30, 60], [60, Infinity]].map(([lo, hi]) => ({ name: hi === Infinity ? `${lo}+ min` : `${lo}–${hi} min`, value: respMins.filter(m => m >= lo && m < hi).length }))
    const declines = DECLINE_REASONS.map(k => ({ name: DECLINE_REASON_LABEL[k], value: decisions.filter(x => x.decision === 'declined' && x.reason === k).length })).sort((x, y) => y.value - x.value)
    const receivers = d.facilities.filter(f => d.decisions.some(x => x.facilityId === f.id) || f.participation.canReceive)
    const facPerf = receivers.map(f => {
      const ds = decisions.filter(x => x.facilityId === f.id)
      const acc = ds.filter(x => x.decision === 'accepted')
      const times = ds.map(x => { const rr = refs.find(q => q.id === x.referralId); return rr ? (+new Date(x.at) - +new Date(rr.submittedAt)) / 60000 : NaN }).filter(m => m >= 0)
      const accRefs = refs.filter(x => x.receivingFacilityId === f.id && x.acceptedAt)
      const topDecline = Object.entries(ds.filter(x => x.decision === 'declined').reduce<Record<string, number>>((m, x) => { if (x.reason) m[x.reason] = (m[x.reason] ?? 0) + 1; return m }, {})).sort((p, q) => q[1] - p[1])[0]
      const updates = d.readiness.filter(x => x.facilityId === f.id)
      const eff = effectiveReadiness(f.id, d.readiness, d.settings)
      return { f, received: ds.length, acceptance: ds.length ? acc.length / ds.length : null, topDecline: topDecline ? `${DECLINE_REASON_LABEL[topDecline[0] as DeclineReason]} (${topDecline[1]})` : '—', medianResp: times.length >= 5 ? median(times) : null, n: times.length, completion: accRefs.length ? accRefs.filter(x => x.status === 'completed').length / accRefs.length : null, staleCount: Object.values(eff).filter(e => e.stale).length, hasReadiness: updates.length > 0 }
    }).sort((x, y) => y.received - x.received)
    const active = d.facilities.filter(f => f.adminStatus === 'active')
    const byLevel = [2, 3, 4, 5, 6].map(l => ({ name: `Level ${l}`, value: active.filter(f => f.level === l).length }))
    const bySub = s.county.subCounties.map(sc => ({ name: sc, total: d.facilities.filter(f => f.subCounty === sc).length, active: active.filter(f => f.subCounty === sc).length, receiving: active.filter(f => f.subCounty === sc && f.participation.canReceive).length })).filter(x => x.total)
    const caps = CAPABILITIES.map(k => ({ name: CAPABILITY_LABEL[k], value: active.filter(f => f.capabilities.find(c => c.key === k)?.verification === 'verified').length }))
    return { refs, decisions, perf, daily, weeks, categories, bins, respN: respMins.length, declines, facPerf, byLevel, bySub, caps }
  }, [d, r.from, r.to, sub, fac, s.county.subCounties])

  if (snap.isLoading) return <Loading />
  if (snap.error || !d || !a) return <ErrorState error={snap.error} retry={() => snap.refetch()} />
  const p = a.perf
  const scope = `${s.county.name} County · ${fmtDate(r.from.toISOString())} – ${fmtDate(r.to.toISOString())}${sub ? ` · ${sub}` : ''}${fac ? ` · ${d.facilities.find(f => f.id === fac)?.name}` : ''}`

  const exportCsv = () => {
    if (api.exportAnalyticsCsv) {
      // Live backend: server-generated, audited export for the same range and filters.
      api.exportAnalyticsCsv({ from: localDay(r.from.toISOString()), to: localDay(r.to.toISOString()), sub_county: sub || undefined, facility: fac || undefined })
        .catch((e: Error) => toast.error(e.message))
      return
    }
    const rows: (string | number | null)[][] = [['TibaReady county referral report'], ['Scope', scope], ['Generated', new Date().toISOString()], [],
      ['Metric', 'Value', 'Definition'],
      ['Total referrals', p.total, 'Referrals submitted in range'],
      ['Acceptance rate', fmtPct(p.acceptanceRate), `${p.acceptedCount} accepted / ${p.decided} referrals with ≥1 decision`],
      ['Decline rate', fmtPct(p.declineRate), `${p.declineDecisions} declines / ${p.totalDecisions} decisions`],
      ['Average time to first response (min)', p.avgFirstResponseMin?.toFixed(1) ?? '', 'Referrals with a recorded response'],
      ['Median time to first response (min)', p.medianFirstResponseMin?.toFixed(1) ?? '', ''],
      ['Average time to acceptance (min)', p.avgTimeToAcceptMin?.toFixed(1) ?? '', ''],
      ['Completion rate', fmtPct(p.completionRate), `${p.completedCount} completed / ${p.acceptedCount} accepted`],
      ['Escalation rate', fmtPct(p.escalationRate), `${p.escalatedCount} escalated / ${p.total} referrals`], [],
      ['Facility', 'Decisions', 'Acceptance rate', 'Median response (min)', 'Completion rate', 'Top decline reason'],
      ...a.facPerf.map(x => [x.f.name, x.received, fmtPct(x.acceptance), x.medianResp?.toFixed(1) ?? 'insufficient data', fmtPct(x.completion), x.topDecline]), [],
      ['Decline reason', 'Count'], ...a.declines.map(x => [x.name, x.value]), [],
      ['Emergency category', 'Referrals'], ...a.categories.map(x => [x.name, x.value]), [],
      ['Week starting', 'Submitted', 'Accepted', 'Declined', 'Escalated'], ...a.weeks.map(w => [w.week, w.submitted, w.accepted, w.declined, w.escalated]),
    ]
    downloadCsv(`tibaready-report-${s.county.name}-${localDay(new Date().toISOString())}.csv`, rows)
  }

  return (
    <>
      <PageHeader title="Analytics & Reports" subtitle="Referral performance, resource gaps and network bottlenecks, calculated deterministically from recorded referral, decision and readiness data."
        actions={<>
          <Button icon={Table2} variant="ghost" onClick={() => setTables(t => !t)}>{tables ? 'Show charts' : 'Show tables'}</Button>
          {can('reports:export') && <Button icon={Download} onClick={exportCsv}>Export CSV</Button>}
          {can('reports:export') && <Button icon={Printer} variant="primary" onClick={() => window.print()}>Print summary</Button>}
        </>} />
      <div className="mb-4 flex flex-wrap items-center gap-2 no-print">
        <DateRangePicker r={r} />
        <Select value={sub} onChange={setSub} placeholder="All sub-counties" options={s.county.subCounties.map(x => ({ value: x, label: x }))} />
        <Select value={fac} onChange={setFac} placeholder="All facilities" options={d.facilities.map(f => ({ value: f.id, label: f.name }))} />
      </div>
      <div className="mb-4 hidden print:block"><h2 className="text-lg font-semibold">TibaReady county referral report</h2><p className="text-sm">{scope} · generated {new Date().toLocaleString()}</p></div>

      <Card title="Referral performance" subtitle={scope}>
        <div className="grid grid-cols-2 gap-4 md:grid-cols-4">
          <Metric label="Total referrals" value={p.total} def="Submitted in range" />
          <Metric label="Acceptance rate (per referral)" value={fmtPct(p.acceptanceRate)} def={`${p.acceptedCount} referrals eventually accepted / ${p.decided} with ≥1 decision`} />
          <Metric label="Decline rate (per decision)" value={fmtPct(p.declineRate)} def={`${p.declineDecisions} declines / ${p.totalDecisions} decisions`} />
          <Metric label="Escalation rate" value={fmtPct(p.escalationRate)} def={`${p.escalatedCount} / ${p.total} referrals`} />
          <Metric label="Avg. time to first response" value={fmtDuration(p.avgFirstResponseMin)} def="Referrals with a recorded response" />
          <Metric label="Median time to first response" value={fmtDuration(p.medianFirstResponseMin)} def="Less affected by outliers" />
          <Metric label="Avg. time to acceptance" value={fmtDuration(p.avgTimeToAcceptMin)} def="Submission → explicit acceptance" />
          <Metric label="Completion rate" value={fmtPct(p.completionRate)} def={`${p.completedCount} completed / ${p.acceptedCount} accepted (accepted ≠ completed)`} />
        </div>
      </Card>

      <div className="mt-5 grid gap-5 xl:grid-cols-2">
        <Card title="Referrals over time" subtitle="Weekly totals; the most recent week may be partial">
          <Legend items={[{ label: 'Submitted', color: SERIES.submitted }, { label: 'Declined', color: SERIES.declined }, { label: 'Accepted', color: SERIES.accepted }]} />
          {tables ? <SimpleTable head={['Week starting', 'Submitted', 'Declined', 'Accepted']} rows={a.weeks.map(w => [fmtDate(w.week + 'T12:00:00'), w.submitted, w.declined, w.accepted])} /> : (
            <div className="mt-2 h-60"><ResponsiveContainer><LineChart data={a.weeks} margin={{ top: 6, right: 8, left: -18, bottom: 0 }}>
              <CartesianGrid {...gridProps} /><XAxis dataKey="week" {...axisProps} tickFormatter={v => new Date(v + 'T12:00:00').toLocaleDateString('en-KE', { day: 'numeric', month: 'short' })} /><YAxis {...axisProps} allowDecimals={false} />
              <Tooltip content={<ChartTooltip labelFormatter={l => `Week of ${fmtDate(l + 'T12:00:00')}`} />} />
              <Line dataKey="submitted" name="Submitted" stroke={SERIES.submitted} strokeWidth={2} dot={{ r: 2 }} />
              <Line dataKey="declined" name="Declined" stroke={SERIES.declined} strokeWidth={2} dot={{ r: 2 }} />
              <Line dataKey="accepted" name="Accepted" stroke={SERIES.accepted} strokeWidth={2} dot={{ r: 2 }} />
            </LineChart></ResponsiveContainer></div>
          )}
        </Card>
        <BarCard title="Emergency categories" subtitle="Referrals by category" data={a.categories} tables={tables} horizontal />
        <BarCard title="Response-time distribution" subtitle={`Time from submission to first facility decision · n = ${a.respN}`} data={a.bins} tables={tables} />
        <Card title="Escalation trend" subtitle="Escalations created per week">
          {tables ? <SimpleTable head={['Week starting', 'Escalations']} rows={a.weeks.map(w => [fmtDate(w.week + 'T12:00:00'), w.escalated])} /> : (
            <div className="h-60"><ResponsiveContainer><LineChart data={a.weeks} margin={{ top: 6, right: 8, left: -18, bottom: 0 }}>
              <CartesianGrid {...gridProps} /><XAxis dataKey="week" {...axisProps} tickFormatter={v => new Date(v + 'T12:00:00').toLocaleDateString('en-KE', { day: 'numeric', month: 'short' })} /><YAxis {...axisProps} allowDecimals={false} />
              <Tooltip content={<ChartTooltip labelFormatter={l => `Week of ${fmtDate(l + 'T12:00:00')}`} />} />
              <Line dataKey="escalated" name="Escalations" stroke={SINGLE} strokeWidth={2} dot={{ r: 2 }} />
            </LineChart></ResponsiveContainer></div>
          )}
        </Card>
      </div>

      <div className="mt-5 grid gap-5 xl:grid-cols-[1fr_1.4fr]">
        <BarCard title="Decline analysis" subtitle="Reasons given in decline decisions; recurring reasons indicate resource gaps" data={a.declines} tables={tables} horizontal />
        <Card title="Facility performance" subtitle="Operational indicators only, not measures of clinical quality. Median response shown when n ≥ 5." bodyClass="p-0">
          <Table className="max-h-96">
            <thead className="sticky top-0 bg-white"><tr>{['Facility', 'Decisions', 'Acceptance', 'Median response', 'Completion', 'Top decline reason', 'Readiness'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
            <tbody className="divide-y divide-line">
              {a.facPerf.map(x => (
                <tr key={x.f.id}>
                  <td className="td text-xs font-medium">{x.f.name}</td>
                  <td className="td tabular-nums">{x.received}</td>
                  <td className="td tabular-nums">{fmtPct(x.acceptance)}</td>
                  <td className="td tabular-nums text-xs">{x.medianResp != null ? fmtDuration(x.medianResp) : <span className="text-muted">n = {x.n}</span>}</td>
                  <td className="td tabular-nums">{fmtPct(x.completion)}</td>
                  <td className="td text-xs">{x.topDecline}</td>
                  <td className="td">{!x.hasReadiness ? <span className="text-xs text-muted">—</span> : x.staleCount ? <Badge tone="unknown">{x.staleCount} stale</Badge> : <Badge tone="success">Fresh</Badge>}</td>
                </tr>
              ))}
            </tbody>
          </Table>
        </Card>
      </div>

      <div className="mt-5 grid gap-5 xl:grid-cols-3">
        <BarCard title="Active facilities by level" data={a.byLevel} tables={tables} />
        <BarCard title="Verified capabilities" subtitle="Active facilities with each capability verified" data={a.caps} tables={tables} horizontal />
        <Card title="Facilities by sub-county" bodyClass="p-0">
          <SimpleTable head={['Sub-county', 'Registered', 'Active', 'Receiving']} rows={a.bySub.map(x => [x.name, x.total, x.active, x.receiving])} />
        </Card>
      </div>
      <Notice tone="neutral" icon={Info} className="mt-5">All figures are computed from database records with the stated denominators. Referrals without a recorded response are excluded from response-time figures. No values are estimated or AI-generated.</Notice>
    </>
  )
}

const Metric = ({ label, value, def }: { label: string; value: ReactNode; def: string }) => (
  <div><div className="text-xs text-muted">{label}</div><div className="mt-0.5 text-2xl font-semibold tabular-nums">{value}</div><div className="text-[11px] text-muted">{def}</div></div>
)

function SimpleTable({ head, rows }: { head: string[]; rows: (string | number)[][] }) {
  return <Table className="max-h-72"><thead className="sticky top-0 bg-white"><tr>{head.map(h => <th key={h} className="th">{h}</th>)}</tr></thead><tbody className="divide-y divide-line">{rows.map((r, i) => <tr key={i}>{r.map((c, j) => <td key={j} className="td tabular-nums">{c}</td>)}</tr>)}</tbody></Table>
}

function BarCard({ title, subtitle, data, tables, horizontal }: { title: string; subtitle?: string; data: { name: string; value: number }[]; tables: boolean; horizontal?: boolean }) {
  return (
    <Card title={title} subtitle={subtitle}>
      {tables ? <SimpleTable head={['', 'Count']} rows={data.map(x => [x.name, x.value])} /> : (
        <div style={{ height: horizontal ? Math.max(180, data.length * 34) : 240 }}>
          <ResponsiveContainer>
            {horizontal ? (
              <BarChart data={data} layout="vertical" margin={{ top: 0, right: 24, left: 8, bottom: 0 }}>
                <CartesianGrid {...gridProps} vertical horizontal={false} /><XAxis type="number" {...axisProps} allowDecimals={false} /><YAxis type="category" dataKey="name" {...axisProps} width={170} />
                <Tooltip cursor={{ fill: '#F5F7FA' }} content={<ChartTooltip />} />
                <Bar dataKey="value" name="Count" fill={SINGLE} radius={[0, 4, 4, 0]} barSize={16} label={{ position: 'right', fill: '#172B3A', fontSize: 11 }} />
              </BarChart>
            ) : (
              <BarChart data={data} margin={{ top: 16, right: 8, left: -18, bottom: 0 }}>
                <CartesianGrid {...gridProps} /><XAxis dataKey="name" {...axisProps} interval={0} /><YAxis {...axisProps} allowDecimals={false} />
                <Tooltip cursor={{ fill: '#F5F7FA' }} content={<ChartTooltip />} />
                <Bar dataKey="value" name="Count" fill={SINGLE} radius={[4, 4, 0, 0]} barSize={28} label={{ position: 'top', fill: '#172B3A', fontSize: 11 }} />
              </BarChart>
            )}
          </ResponsiveContainer>
        </div>
      )}
    </Card>
  )
}

