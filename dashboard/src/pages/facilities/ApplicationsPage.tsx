import { useMemo, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { FilePlus2, Search } from 'lucide-react'
import type { ApplicationStatus } from '@/api/types'
import { useAuth } from '@/app/auth'
import { useApplications } from '@/app/data'
import { ApplicationStatusBadge } from '@/components/domain'
import { Badge, Button, Card, Empty, ErrorState, Loading, PageHeader, Select, Table, Tabs } from '@/components/ui'
import { APPLICATION_STATUS_LABEL, CATEGORY_LABEL, OWNERSHIP_LABEL } from '@/domain/labels'
import { fmtDate } from '@/lib/format'

const PENDING: ApplicationStatus[] = ['submitted', 'under_review', 'info_required']

export function ApplicationsPage({ pendingOnly }: { pendingOnly?: boolean }) {
  const q = useApplications()
  const { can } = useAuth()
  const nav = useNavigate()
  const [search, setSearch] = useState('')
  const [status, setStatus] = useState<ApplicationStatus | ''>('')
  const [tab, setTab] = useState<'queue' | 'info'>('queue')

  const rows = useMemo(() => (q.data ?? []).filter(a => {
    if (pendingOnly) { if (tab === 'queue' ? !['submitted', 'under_review'].includes(a.status) : a.status !== 'info_required') return false }
    else if (status && a.status !== status) return false
    const t = search.toLowerCase()
    return !t || a.reference.toLowerCase().includes(t) || a.payload.basics.name.toLowerCase().includes(t) || a.payload.basics.subCounty.toLowerCase().includes(t)
  }), [q.data, status, search, pendingOnly, tab])

  if (q.isLoading) return <Loading />
  if (q.error || !q.data) return <ErrorState error={q.error} retry={() => q.refetch()} />

  return (
    <>
      <PageHeader title={pendingOnly ? 'Pending Verification' : 'Facility Applications'}
        subtitle={pendingOnly ? 'Applications waiting for county review. Verify each declared capability through the county process before approving.' : 'Applications to join the TibaReady referral network, from county registration and the facility onboarding process.'}
        actions={can('facilities:register') && <Button variant="primary" icon={FilePlus2} onClick={() => nav('/facilities/register')}>Register facility</Button>} />
      {pendingOnly && <Tabs value={tab} onChange={setTab} tabs={[
        { value: 'queue', label: 'Awaiting review', count: q.data.filter(a => ['submitted', 'under_review'].includes(a.status)).length },
        { value: 'info', label: 'Waiting on facility (info requested)', count: q.data.filter(a => a.status === 'info_required').length },
      ]} />}
      <Card bodyClass="p-0">
        <div className="flex flex-wrap items-center gap-2 border-b border-line p-3">
          <div className="relative w-72"><Search className="pointer-events-none absolute left-2.5 top-2 size-4 text-muted" /><input className="input py-1.5 pl-8" placeholder="Reference, facility or sub-county" value={search} onChange={e => setSearch(e.target.value)} aria-label="Search applications" /></div>
          {!pendingOnly && <Select value={status} onChange={setStatus} placeholder="All statuses" options={(Object.keys(APPLICATION_STATUS_LABEL) as ApplicationStatus[]).map(v => ({ value: v, label: APPLICATION_STATUS_LABEL[v] }))} />}
          <span className="ml-auto text-xs text-muted">{rows.length} applications</span>
        </div>
        {rows.length === 0 ? <Empty title={pendingOnly ? 'Nothing waiting for verification' : 'No applications match'} /> : (
          <Table>
            <thead className="bg-bg/60"><tr>{['Reference', 'Facility', 'Level', 'Type', 'Sub-county', 'Application date', 'Requested referral services', 'Source', 'Status', ''].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
            <tbody className="divide-y divide-line">
              {rows.map(a => {
                const p = a.payload
                const services = [p.participation.canInitiate && 'Initiate', p.participation.canReceive && `Receive (${p.participation.receivableCategories.length})`].filter(Boolean).join(' · ')
                return (
                  <tr key={a.id} className="hover:bg-bg/60">
                    <td className="td font-mono text-xs">{a.reference}</td>
                    <td className="td font-medium">{p.basics.name}</td>
                    <td className="td">Level {p.basics.level}</td>
                    <td className="td">{OWNERSHIP_LABEL[p.basics.ownership]}</td>
                    <td className="td">{p.basics.subCounty}</td>
                    <td className="td whitespace-nowrap">{fmtDate(a.submittedAt ?? a.createdAt)}</td>
                    <td className="td text-xs" title={p.participation.receivableCategories.map(c => CATEGORY_LABEL[c]).join(', ')}>{services || '—'}</td>
                    <td className="td"><Badge>{a.source === 'facility_onboarding' ? 'Facility onboarding' : 'County registration'}</Badge></td>
                    <td className="td"><ApplicationStatusBadge status={a.status} /></td>
                    <td className="td text-right">
                      {a.status === 'draft' && can('facilities:register')
                        ? <Button size="sm" onClick={() => nav(`/facilities/register/${a.id}`)}>Continue draft</Button>
                        : <Button size="sm" variant={PENDING.includes(a.status) && can('applications:review') ? 'primary' : 'secondary'} onClick={() => nav(`/facilities/applications/${a.id}`)}>{PENDING.includes(a.status) && can('applications:review') ? 'Review' : 'View'}</Button>}
                    </td>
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
