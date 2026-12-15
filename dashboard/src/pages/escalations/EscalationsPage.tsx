import { useMemo, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import type { EscalationStatus } from '@/api/types'
import { useSession } from '@/app/auth'
import { useSnapshot } from '@/app/data'
import { useLookups } from '@/app/lookups'
import { EscalationStatusBadge } from '@/components/domain'
import { Badge, Card, Empty, ErrorState, Loading, PageHeader, Table, Tabs } from '@/components/ui'
import { CATEGORY_LABEL, ESCALATION_REASON_LABEL, RESOLUTION_LABEL } from '@/domain/labels'
import { fmtAgo, fmtDateTime } from '@/lib/format'

type Tab = 'open' | 'mine' | 'resolved' | 'all'
const OPEN: EscalationStatus[] = ['open', 'assigned', 'in_progress']

export function EscalationsPage() {
  const snap = useSnapshot()
  const L = useLookups(snap.data)
  const s = useSession()
  const nav = useNavigate()
  const [tab, setTab] = useState<Tab>('open')
  const d = snap.data
  const rows = useMemo(() => (d?.escalations ?? []).filter(e =>
    tab === 'all' ? true : tab === 'open' ? OPEN.includes(e.status) : tab === 'mine' ? OPEN.includes(e.status) && e.assignedCoordinatorId === s.user.id : !OPEN.includes(e.status),
  ).sort((a, b) => OPEN.includes(a.status) ? a.createdAt.localeCompare(b.createdAt) : b.createdAt.localeCompare(a.createdAt)), [d, tab, s.user.id])

  if (snap.isLoading) return <Loading />
  if (snap.error || !d) return <ErrorState error={snap.error} retry={() => snap.refetch()} />
  const count = (t: Tab) => d.escalations.filter(e => t === 'open' ? OPEN.includes(e.status) : t === 'mine' ? OPEN.includes(e.status) && e.assignedCoordinatorId === s.user.id : t === 'resolved' ? !OPEN.includes(e.status) : true).length

  return (
    <>
      <PageHeader title="Escalation Management" subtitle="Referrals that cannot progress through the normal referral workflow and need county-level coordination. Opening an escalation never resolves it." />
      <Tabs value={tab} onChange={setTab} tabs={[{ value: 'open', label: 'Open queue', count: count('open') }, { value: 'mine', label: 'Assigned to me', count: count('mine') }, { value: 'resolved', label: 'Resolved / closed', count: count('resolved') }, { value: 'all', label: 'All' }]} />
      <Card bodyClass="p-0">
        {rows.length === 0 ? <Empty title={tab === 'open' ? 'No open escalations' : 'Nothing here'} /> : (
          <Table>
            <thead className="bg-bg/60"><tr>{['Escalation', 'Referral', 'Emergency category', 'Referring facility', 'Previously contacted', 'Reason', 'Escalated', 'Coordinator', 'Status'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
            <tbody className="divide-y divide-line">
              {rows.map(e => {
                const r = d.referrals.find(x => x.id === e.referralId)
                const contacted = [...new Set(d.decisions.filter(x => x.referralId === e.referralId).map(x => x.facilityId))]
                return (
                  <tr key={e.id} className="cursor-pointer hover:bg-bg/60" onClick={() => nav(`/escalations/${e.id}`)}>
                    <td className="td font-medium text-primary">{e.reference}{e.raisedBy === 'referring_facility' && <Badge tone="warning" className="ml-1.5">From facility</Badge>}</td>
                    <td className="td">{r?.reference}</td>
                    <td className="td">{r && CATEGORY_LABEL[r.category]}</td>
                    <td className="td">{L.facName(r?.referringFacilityId)}</td>
                    <td className="td text-xs">{contacted.length ? contacted.map(id => L.facName(id)).join(', ') : <span className="text-muted">None</span>}</td>
                    <td className="td text-xs">{ESCALATION_REASON_LABEL[e.reason]}</td>
                    <td className="td whitespace-nowrap text-xs">{OPEN.includes(e.status) ? fmtAgo(e.createdAt) : fmtDateTime(e.createdAt)}</td>
                    <td className="td text-xs">{e.assignedCoordinatorId ? L.userName(e.assignedCoordinatorId) : <Badge tone="critical">Unassigned</Badge>}</td>
                    <td className="td"><EscalationStatusBadge status={e.status} />{e.resolution && <div className="mt-0.5 text-[11px] text-muted">{RESOLUTION_LABEL[e.resolution]}</div>}</td>
                  </tr>
                )
              })}
            </tbody>
          </Table>
        )}
      </Card>
    </>
  )
}
