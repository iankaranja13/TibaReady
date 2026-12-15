import { useMemo, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { ArrowDownUp, Download, FilterX, Search } from 'lucide-react'
import type { EmergencyCategory, Facility, ReferralStatus } from '@/api/types'
import { useAuth, useSession } from '@/app/auth'
import { useSnapshot } from '@/app/data'
import { useLookups } from '@/app/lookups'
import { ReferralStatusBadge } from '@/components/domain'
import { Button, Card, Empty, ErrorState, Loading, PageHeader, Select, Table } from '@/components/ui'
import { ACTIVE_STATUSES, CATEGORIES, CATEGORY_LABEL, REFERRAL_STATUS_LABEL } from '@/domain/labels'
import { api } from '@/api'
import { categoryOut } from '@/api/http/maps'
import { useToast } from '@/components/Toast'
import { downloadCsv, fmtAgo, fmtDateTime, fmtDuration } from '@/lib/format'

type SortKey = 'submitted' | 'updated' | 'status' | 'response'
const STATUS_ORDER = Object.keys(REFERRAL_STATUS_LABEL) as ReferralStatus[]

export function ReferralsPage() {
  const snap = useSnapshot()
  const L = useLookups(snap.data)
  const { can } = useAuth()
  const s = useSession()
  const nav = useNavigate()
  const toast = useToast()
  const [params, setParams] = useSearchParams()
  const get = (k: string) => params.get(k) ?? ''
  const set = (k: string, v: string) => { const p = new URLSearchParams(params); if (v) p.set(k, v); else p.delete(k); setParams(p, { replace: true }) }
  const [sort, setSort] = useState<{ key: SortKey; dir: 1 | -1 }>({ key: 'submitted', dir: -1 })

  const d = snap.data
  const rows = useMemo(() => {
    if (!d) return []
    const q = get('q').trim().toLowerCase()
    const openEsc = new Set(d.escalations.filter(e => !['resolved', 'closed'].includes(e.status)).map(e => e.referralId))
    const anyEsc = new Set(d.escalations.map(e => e.referralId))
    const from = get('from'), to = get('to')
    const list = d.referrals.filter(r => {
      if (q && !(r.reference.toLowerCase().includes(q) || r.patientRef.toLowerCase().includes(q) || L.facName(r.referringFacilityId).toLowerCase().includes(q) || L.facName(r.receivingFacilityId).toLowerCase().includes(q))) return false
      if (get('scope') === 'active' && !ACTIVE_STATUSES.includes(r.status)) return false
      if (get('scope') === 'transit' && !['transferred', 'in_transit'].includes(r.status)) return false
      if (get('status') && r.status !== get('status')) return false
      if (get('category') && r.category !== get('category')) return false
      if (get('referring') && r.referringFacilityId !== get('referring')) return false
      if (get('receiving') && r.receivingFacilityId !== get('receiving')) return false
      if (get('sub') && L.facilities.get(r.referringFacilityId)?.subCounty !== get('sub')) return false
      if (from && r.submittedAt < from) return false
      if (to && r.submittedAt > to + 'T23:59:59') return false
      if (get('esc') === 'open' && !openEsc.has(r.id)) return false
      if (get('esc') === 'any' && !anyEsc.has(r.id)) return false
      if (get('esc') === 'none' && anyEsc.has(r.id)) return false
      return true
    }).map(r => ({ r, response: r.firstResponseAt ? (new Date(r.firstResponseAt).getTime() - new Date(r.submittedAt).getTime()) / 60000 : null, esc: openEsc.has(r.id) }))
    const cmp = {
      submitted: (a: typeof list[0], b: typeof list[0]) => a.r.submittedAt.localeCompare(b.r.submittedAt),
      updated: (a: typeof list[0], b: typeof list[0]) => a.r.updatedAt.localeCompare(b.r.updatedAt),
      status: (a: typeof list[0], b: typeof list[0]) => STATUS_ORDER.indexOf(a.r.status) - STATUS_ORDER.indexOf(b.r.status),
      response: (a: typeof list[0], b: typeof list[0]) => (a.response ?? Infinity) - (b.response ?? Infinity),
    }[sort.key]
    return list.sort((a, b) => cmp(a, b) * sort.dir)
  }, [d, params, sort, L])

  if (snap.isLoading) return <Loading />
  if (snap.error || !d) return <ErrorState error={snap.error} retry={() => snap.refetch()} />

  const facilities = d.facilities
  const facOpts = (pred: (f: Facility) => boolean) => facilities.filter(pred).map(f => ({ value: f.id, label: f.name }))
  const filtered = [...params.keys()].some(k => k !== 'q') || !!get('q')
  const SortHead = ({ k, label }: { k: SortKey; label: string }) => (
    <th className="th"><button className="inline-flex items-center gap-1 uppercase hover:text-ink" onClick={() => setSort(x => ({ key: k, dir: x.key === k ? (x.dir === 1 ? -1 : 1) : -1 }))}>{label}<ArrowDownUp className={`size-3 ${sort.key === k ? 'text-primary' : ''}`} /></button></th>
  )
  // Live backend: use the server's audited export when every active filter has a server-side equivalent.
  const SERVER_FILTERS: Record<string, string> = { q: 'search', status: 'status', category: 'emergency_category', referring: 'referring_facility', receiving: 'receiving_facility' }
  const serverQuery = (): Record<string, string> | null => {
    const q: Record<string, string> = {}
    for (const [k, v] of params.entries()) {
      if (!v) continue
      if (!SERVER_FILTERS[k]) return null
      q[SERVER_FILTERS[k]] = k === 'category' ? categoryOut(v) : v
    }
    return q
  }
  const exportCsv = () => {
    const sq = api.exportReferralsCsv ? serverQuery() : null
    if (sq && api.exportReferralsCsv) { api.exportReferralsCsv(sq).catch((e: Error) => toast.error(e.message)); return }
    exportLocal()
  }
  const exportLocal = () => downloadCsv(`tibaready-referrals-${s.county.name}-${new Date().toISOString().slice(0, 10)}.csv`, [
    ['Referral ID', 'Patient reference', 'Emergency category', 'Referring facility', 'Receiving facility', 'Submitted', 'Response time (min)', 'Status', 'Assigned coordinator', 'Last updated'],
    ...rows.map(({ r, response }) => [r.reference, r.patientRef, CATEGORY_LABEL[r.category], L.facName(r.referringFacilityId), r.receivingFacilityId ? L.facName(r.receivingFacilityId) : '', r.submittedAt, response == null ? '' : Math.round(response), REFERRAL_STATUS_LABEL[r.status], r.assignedCoordinatorId ? L.userName(r.assignedCoordinatorId) : '', r.updatedAt]),
  ])

  return (
    <>
      <PageHeader title="Live Referrals" subtitle="County-wide view of maternal emergency referrals. Clinical decisions are made by facilities; the county monitors and coordinates."
        actions={can('reports:export') && <Button icon={Download} onClick={exportCsv} disabled={!rows.length}>Export CSV</Button>} />
      <Card bodyClass="p-0">
        <div className="flex flex-wrap items-center gap-2 border-b border-line p-3">
          <div className="relative w-64">
            <Search className="pointer-events-none absolute left-2.5 top-2 size-4 text-muted" />
            <input className="input py-1.5 pl-8" placeholder="Referral ID, patient ref or facility" value={get('q')} onChange={e => set('q', e.target.value)} aria-label="Search referrals" />
          </div>
          <Select value={get('status') as ReferralStatus} onChange={v => set('status', v)} placeholder="All statuses" options={STATUS_ORDER.map(v => ({ value: v, label: REFERRAL_STATUS_LABEL[v] }))} />
          <Select value={get('category') as EmergencyCategory} onChange={v => set('category', v)} placeholder="All categories" options={CATEGORIES.map(v => ({ value: v, label: CATEGORY_LABEL[v] }))} />
          <Select value={get('referring')} onChange={v => set('referring', v)} placeholder="Any referring facility" options={facOpts(f => f.participation.canInitiate)} />
          <Select value={get('receiving')} onChange={v => set('receiving', v)} placeholder="Any receiving facility" options={facOpts(f => f.participation.canReceive || d.referrals.some(r => r.receivingFacilityId === f.id))} />
          <Select value={get('sub')} onChange={v => set('sub', v)} placeholder="All sub-counties" options={s.county.subCounties.map(v => ({ value: v, label: v }))} />
          <Select<string> value={get('esc')} onChange={v => set('esc', v)} placeholder="Any escalation status" options={[{ value: 'open', label: 'Open escalation' }, { value: 'any', label: 'Ever escalated' }, { value: 'none', label: 'Never escalated' }]} />
          <input type="date" className="input w-auto py-1.5" value={get('from')} onChange={e => set('from', e.target.value)} aria-label="Submitted from" />
          <input type="date" className="input w-auto py-1.5" value={get('to')} onChange={e => set('to', e.target.value)} aria-label="Submitted to" />
          {filtered && <Button size="sm" variant="ghost" icon={FilterX} onClick={() => setParams({}, { replace: true })}>Clear filters</Button>}
          <span className="ml-auto text-xs text-muted">{rows.length} referral{rows.length === 1 ? '' : 's'}{get('scope') && ` · ${get('scope') === 'active' ? 'active only' : 'in transit'}`}</span>
        </div>
        {rows.length === 0 ? <Empty title="No referrals match these filters" /> : (
          <Table className="max-h-[calc(100vh-260px)]">
            <thead className="sticky top-0 bg-white shadow-[0_1px_0_var(--color-line)]">
              <tr>
                <th className="th">Referral ID</th><th className="th">Patient ref.</th><th className="th">Emergency category</th><th className="th">Referring facility</th><th className="th">Receiving facility</th>
                <SortHead k="submitted" label="Submitted" /><SortHead k="response" label="Response time" /><SortHead k="status" label="Status" /><th className="th">Coordinator</th><SortHead k="updated" label="Last updated" />
              </tr>
            </thead>
            <tbody className="divide-y divide-line">
              {rows.slice(0, 300).map(({ r, response, esc }) => (
                <tr key={r.id} className="cursor-pointer hover:bg-bg/60" onClick={() => nav(`/referrals/${r.id}`)}>
                  <td className="td font-medium text-primary">{r.reference}{esc && <span className="ml-1.5 rounded bg-critical-50 px-1 text-[10px] font-semibold text-critical">ESC</span>}</td>
                  <td className="td font-mono text-xs">{r.patientRef}</td>
                  <td className="td">{CATEGORY_LABEL[r.category]}</td>
                  <td className="td">{L.facName(r.referringFacilityId)}</td>
                  <td className="td">{r.receivingFacilityId ? L.facName(r.receivingFacilityId) : <span className="text-muted">—</span>}</td>
                  <td className="td whitespace-nowrap">{fmtDateTime(r.submittedAt)}</td>
                  <td className="td whitespace-nowrap tabular-nums">{response == null ? <span className="text-muted">{r.status === 'awaiting_response' ? `waiting ${fmtAgo(r.submittedAt).replace(' ago', '')}` : '—'}</span> : fmtDuration(response)}</td>
                  <td className="td"><ReferralStatusBadge status={r.status} /></td>
                  <td className="td text-xs">{r.assignedCoordinatorId ? L.userName(r.assignedCoordinatorId) : <span className="text-muted">—</span>}</td>
                  <td className="td whitespace-nowrap text-xs text-muted">{fmtAgo(r.updatedAt)}</td>
                </tr>
              ))}
            </tbody>
          </Table>
        )}
        {rows.length > 300 && <div className="border-t border-line p-2 text-center text-xs text-muted">Showing first 300 of {rows.length}. Narrow the filters or export CSV for the full list.</div>}
      </Card>
    </>
  )
}
