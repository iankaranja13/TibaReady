import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { CheckCircle2, Lock, MessageSquarePlus, Phone, PlayCircle, UserCheck, Wrench } from 'lucide-react'
import { api } from '@/api'
import type { EscalationResolution, Facility } from '@/api/types'
import { useAuth, useSession } from '@/app/auth'
import { useAction, useReferral, useSnapshot } from '@/app/data'
import { useLookups } from '@/app/lookups'
import { EscalationStatusBadge, ReferralStatusBadge } from '@/components/domain'
import { Badge, Button, Card, DL, Empty, ErrorState, Field, Loading, Modal, Notice, Table } from '@/components/ui'
import { CATEGORY_LABEL, DECLINE_REASON_LABEL, ESCALATION_REASON_LABEL, EVENT_LABEL, READINESS_LABEL, RESOLUTION_LABEL, RESOURCE_LABEL } from '@/domain/labels'
import { fmtAgo, fmtDateTime } from '@/lib/format'
import { NoteModal } from '@/pages/referrals/ReferralDetailPage'

export function EscalationDetailPage() {
  const { id = '' } = useParams()
  const snap = useSnapshot()
  const esc = snap.data?.escalations.find(e => e.id === id)
  const ref = useReferral(esc?.referralId ?? '')
  const L = useLookups(snap.data)
  const s = useSession()
  const { can } = useAuth()
  const [modal, setModal] = useState<null | 'note' | 'contact' | 'action' | 'resolve' | 'close'>(null)
  const assign = useAction((uid: string) => api.assignEscalation(id, uid), { success: 'Escalation assigned' })
  const start = useAction(() => api.updateEscalation(id, { status: 'in_progress' }), { success: 'Escalation marked in progress' })

  if (snap.isLoading || (esc && ref.isLoading)) return <Loading />
  if (snap.error || !snap.data) return <ErrorState error={snap.error} retry={() => snap.refetch()} />
  if (!esc) return <div className="card"><Empty title="Escalation not found" /></div>
  if (ref.error || !ref.data) return <ErrorState error={ref.error} retry={() => ref.refetch()} />
  const { referral: r, events, decisions, notes } = ref.data
  const manage = can('escalations:manage')
  const open = !['resolved', 'closed'].includes(esc.status)
  const contacted = [...new Set(decisions.map(x => x.facilityId))]
  const facs = [r.referringFacilityId, ...contacted, ...snap.data.facilities.filter(f => f.adminStatus === 'active' && f.participation.canReceive).map(f => f.id)]
    .filter((v, i, a) => a.indexOf(v) === i).map(fid => L.facilities.get(fid)).filter((f): f is Facility => !!f)
  const escNotes = notes.filter(n => n.escalationId === esc.id || n.at >= esc.createdAt)

  return (
    <>
      <div className="mb-5 flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex items-center gap-3"><h1 className="text-xl font-semibold">{esc.reference}</h1><EscalationStatusBadge status={esc.status} /></div>
          <p className="mt-1 text-sm text-muted">{ESCALATION_REASON_LABEL[esc.reason]} · raised by {esc.raisedBy === 'referring_facility' ? `referring facility (${L.userName(esc.raisedByUserId)})` : esc.raisedBy === 'system' ? 'referral rules (automatic)' : L.userName(esc.raisedByUserId)} · {fmtAgo(esc.createdAt)}</p>
        </div>
        {manage && open && (
          <div className="flex flex-wrap gap-2">
            {esc.assignedCoordinatorId !== s.user.id && <Button icon={UserCheck} loading={assign.isPending} onClick={() => assign.mutate(s.user.id)}>Assign to me</Button>}
            {esc.status === 'assigned' && <Button icon={PlayCircle} loading={start.isPending} onClick={() => start.mutate(undefined)}>Start working</Button>}
            <Button variant="primary" icon={CheckCircle2} disabled={!esc.assignedCoordinatorId} onClick={() => setModal('resolve')}>Record resolution</Button>
          </div>
        )}
        {manage && esc.status === 'resolved' && <Button icon={Lock} onClick={() => setModal('close')}>Close escalation</Button>}
      </div>

      <div className="grid gap-5 xl:grid-cols-[1fr_380px]">
        <div className="space-y-5">
          <Card title="Referral" actions={<Link to={`/referrals/${r.id}`} className="link text-xs">Open referral →</Link>}>
            <DL cols={3} items={[
              ['Referral ID', r.reference], ['Emergency category', CATEGORY_LABEL[r.category]], ['Current status', <ReferralStatusBadge status={r.status} />],
              ['Referring facility', L.facName(r.referringFacilityId)], ['Receiving facility', r.receivingFacilityId ? L.facName(r.receivingFacilityId) : 'None'], ['Submitted', `${fmtDateTime(r.submittedAt)} (${fmtAgo(r.submittedAt)})`],
              ['Required resources', r.requiredResources.map(x => RESOURCE_LABEL[x]).join(', ')], ['Facilities contacted', contacted.length], ['Assigned coordinator', esc.assignedCoordinatorId ? L.userName(esc.assignedCoordinatorId) : 'Unassigned'],
            ]} />
            {esc.resolution && <Notice tone="success" className="mt-3"><strong>{RESOLUTION_LABEL[esc.resolution]}</strong>{esc.resolutionNote && `: ${esc.resolutionNote}`} {esc.resolvedAt && `(${fmtDateTime(esc.resolvedAt)})`}</Notice>}
          </Card>

          <Card title="Facilities contacted & decisions" subtitle="Includes each facility's readiness for required resources at the moment it decided" bodyClass="p-0">
            {decisions.length === 0 ? <Empty title="No facility decisions recorded" /> : (
              <Table>
                <thead className="bg-bg/60"><tr>{['Facility', 'Decision', 'Reason', 'Readiness at decision', 'Time'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
                <tbody className="divide-y divide-line">
                  {decisions.map(x => (
                    <tr key={x.id}>
                      <td className="td">{L.facName(x.facilityId)}</td>
                      <td className="td">{x.decision === 'accepted' ? <Badge tone="success">Accepted</Badge> : <Badge tone="critical">Declined</Badge>}</td>
                      <td className="td text-xs">{x.reason ? DECLINE_REASON_LABEL[x.reason] : '—'}{x.reasonNote && ` · ${x.reasonNote}`}</td>
                      <td className="td text-[11px]">{r.requiredResources.map(res => x.readinessSnapshot?.[res] ? `${RESOURCE_LABEL[res]}: ${READINESS_LABEL[x.readinessSnapshot[res]!]}` : null).filter(Boolean).join(' · ') || '—'}</td>
                      <td className="td whitespace-nowrap text-xs">{fmtDateTime(x.at)}</td>
                    </tr>
                  ))}
                </tbody>
              </Table>
            )}
          </Card>

          <Card title="Complete referral history">
            <ol className="space-y-2">
              {events.map(e => (
                <li key={e.id} className="grid grid-cols-[120px_1fr] gap-3 text-sm">
                  <span className="text-xs text-muted">{fmtDateTime(e.at)}</span>
                  <span><span className="font-medium">{EVENT_LABEL[e.type]}</span> <span className="text-xs text-muted">{[e.actorUserId && L.userName(e.actorUserId), e.actorFacilityId && L.facName(e.actorFacilityId)].filter(Boolean).join(' · ')}</span>{e.notes && <div className="text-xs">{e.notes}</div>}</span>
                </li>
              ))}
            </ol>
          </Card>
        </div>

        <div className="space-y-5">
          <Card title="Coordinator actions">
            {!manage ? <Notice tone="neutral" icon={Lock}>Read-only. Escalations are managed by county referral coordinators.</Notice> : (
              <div className="space-y-3">
                {open && (
                  <Field label="Assigned coordinator">
                    <select className="input" value={esc.assignedCoordinatorId ?? ''} disabled={assign.isPending} onChange={e => e.target.value && assign.mutate(e.target.value)}>
                      <option value="">Unassigned</option>
                      {L.coordinators.map(u => <option key={u.id} value={u.id}>{u.fullName}{u.id === s.user.id ? ' (me)' : ''}</option>)}
                    </select>
                  </Field>
                )}
                <div className="grid grid-cols-2 gap-2">
                  <Button size="sm" icon={MessageSquarePlus} onClick={() => setModal('note')}>Add note</Button>
                  <Button size="sm" icon={Phone} onClick={() => setModal('contact')}>Contact facility</Button>
                  <Button size="sm" icon={Wrench} className="col-span-2" onClick={() => setModal('action')}>Record action taken</Button>
                </div>
              </div>
            )}
            <div className="mt-4">
              <div className="mb-1.5 text-xs font-medium text-muted">Coordination notes & actions</div>
              {escNotes.length === 0 ? <p className="text-xs text-muted">None yet.</p> : (
                <ul className="max-h-96 space-y-2 overflow-auto">{[...escNotes].reverse().map(n => (
                  <li key={n.id} className="rounded-lg bg-bg px-3 py-2 text-xs">
                    <div className="flex justify-between text-muted"><span className="font-medium text-ink">{L.userName(n.authorId)}</span><span>{fmtDateTime(n.at)}</span></div>
                    {n.kind === 'contact' && <div className="text-teal">Contacted {L.facName(n.targetFacilityId)} via {n.channel}</div>}
                    {n.kind === 'action' && <div className="text-primary">Action</div>}
                    <div className="mt-0.5 whitespace-pre-wrap">{n.text}</div>
                  </li>))}</ul>
              )}
            </div>
          </Card>
        </div>
      </div>

      <NoteModal open={modal === 'note' || modal === 'contact' || modal === 'action'} kind={modal === 'contact' ? 'contact' : modal === 'action' ? 'action' : 'note'} referralId={r.id} escalationId={esc.id} facilities={facs} onClose={() => setModal(null)} />
      {(modal === 'resolve' || modal === 'close') && <ResolveModal escId={esc.id} close={modal === 'close'} current={esc.resolution} hasAcceptance={decisions.some(x => x.decision === 'accepted')} onClose={() => setModal(null)} />}
    </>
  )
}

function ResolveModal({ escId, close, current, hasAcceptance, onClose }: { escId: string; close: boolean; current?: EscalationResolution; hasAcceptance: boolean; onClose(): void }) {
  const [resolution, setResolution] = useState<EscalationResolution | ''>(current ?? '')
  const [note, setNote] = useState('')
  const act = useAction(() => api.updateEscalation(escId, { status: close ? 'closed' : 'resolved', resolution: resolution || undefined, note }), { success: close ? 'Escalation closed' : 'Resolution recorded' })
  return (
    <Modal open onClose={onClose} title={close ? 'Close escalation' : 'Record resolution'}
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" loading={act.isPending} disabled={!resolution || !note.trim()} onClick={() => act.mutateAsync(undefined).then(onClose)}>{close ? 'Close' : 'Save resolution'}</Button></>}>
      <Field label="Resolution category" required>
        <select className="input" value={resolution} onChange={e => setResolution(e.target.value as EscalationResolution)} disabled={close && !!current}>
          <option value="">Select…</option>
          {Object.entries(RESOLUTION_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
      </Field>
      {resolution === 'receiving_facility_confirmed' && !hasAcceptance && <Notice tone="warning">No facility has explicitly accepted this referral yet. This resolution can only be recorded after a facility accepts it through the normal TibaReady workflow. The server will reject it until then.</Notice>}
      <Field label={close ? 'Closing note' : 'Resolution note'} required><textarea className="input min-h-24" value={note} onChange={e => setNote(e.target.value)} /></Field>
    </Modal>
  )
}
