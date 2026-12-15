import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import {
  Bot, CheckCircle2, ClipboardList, Lock, MessageSquarePlus, Phone, ShieldAlert, Stethoscope, UserPlus, XCircle,
} from 'lucide-react'
import { api } from '@/api'
import type { CoordinationNote, EscalationReason, Facility, ReferralDetail } from '@/api/types'
import { useAuth, useSession } from '@/app/auth'
import { useAction, useReferral, useSnapshot } from '@/app/data'
import { useLookups } from '@/app/lookups'
import { AiLabel, EscalationStatusBadge, ReadinessBadge, ReferralStatusBadge } from '@/components/domain'
import { Badge, Button, Card, DL, Empty, ErrorState, Field, Loading, Modal, Notice, Table } from '@/components/ui'
import {
  CATEGORY_LABEL, COORDINATION_LABEL, DECLINE_REASON_LABEL, ESCALATION_REASON_LABEL, EVENT_LABEL, READINESS_LABEL,
  RESOURCE_LABEL,
} from '@/domain/labels'
import { checkEligibility, effectiveReadiness } from '@/domain/rules'
import { fmtAgo, fmtDateTime, fmtDuration } from '@/lib/format'

export function ReferralDetailPage() {
  const { id = '' } = useParams()
  const q = useReferral(id)
  const snap = useSnapshot()
  const L = useLookups(snap.data)
  const { can } = useAuth()
  if (q.isLoading || snap.isLoading) return <Loading />
  if (q.error || !q.data || !snap.data) return <ErrorState error={q.error ?? snap.error} retry={() => q.refetch()} />
  const { referral: r, decisions, escalations } = q.data
  const d = snap.data
  const receiving = r.receivingFacilityId ? L.facilities.get(r.receivingFacilityId) : undefined
  const eff = receiving ? effectiveReadiness(receiving.id, d.readiness, d.settings) : undefined
  const openEsc = escalations.find(e => !['resolved', 'closed'].includes(e.status))

  return (
    <>
      <div className="mb-5 flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex items-center gap-3">
            <h1 className="text-xl font-semibold">{r.reference}</h1>
            <ReferralStatusBadge status={r.status} />
            {openEsc && <Link to={`/escalations/${openEsc.id}`}><Badge tone="critical">Open escalation {openEsc.reference}</Badge></Link>}
          </div>
          <p className="mt-1 text-sm text-muted">{CATEGORY_LABEL[r.category]} · Patient ref. <span className="font-mono">{r.patientRef}</span> · submitted {fmtAgo(r.submittedAt)}</p>
        </div>
      </div>

      <div className="grid gap-5 xl:grid-cols-[1fr_380px]">
        <div className="space-y-5">
          <Card title="Referral overview">
            <DL cols={3} items={[
              ['Referral ID', r.reference], ['Patient reference', <span className="font-mono">{r.patientRef}</span>], ['Emergency category', CATEGORY_LABEL[r.category]],
              ['Referring facility', <Link className="link" to={`/network/${r.referringFacilityId}`}>{L.facName(r.referringFacilityId)}</Link>],
              ['Receiving facility', receiving ? <Link className="link" to={`/network/${receiving.id}`}>{receiving.name}</Link> : 'Not yet assigned'],
              ['Current status', <ReferralStatusBadge status={r.status} />],
              ['Submitted', fmtDateTime(r.submittedAt)], ['Time since submission', fmtAgo(r.submittedAt).replace(' ago', '')],
              ['First response', r.firstResponseAt ? `${fmtDuration((+new Date(r.firstResponseAt) - +new Date(r.submittedAt)) / 60000)} after submission` : 'No response yet'],
              ['Assigned coordinator', r.assignedCoordinatorId ? L.userName(r.assignedCoordinatorId) : 'Unassigned'],
              ['Coordination', COORDINATION_LABEL[r.coordinationStatus]],
              ['Required resources', <div className="flex flex-wrap gap-1">{r.requiredResources.map(x => <Badge key={x}>{RESOURCE_LABEL[x]}</Badge>)}</div>],
            ]} />
          </Card>

          <ClinicalCard detail={q.data} />

          <Card title="Facility decisions" subtitle="Explicit accept/decline decisions recorded by receiving facilities. The county cannot override these." bodyClass="p-0">
            {decisions.length === 0 ? <Empty title="No decisions recorded yet" /> : (
              <Table>
                <thead className="bg-bg/60"><tr>{['Facility', 'Decision', 'Reason', 'Decided by', 'Time', 'Readiness at decision'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
                <tbody className="divide-y divide-line">
                  {decisions.map(x => (
                    <tr key={x.id}>
                      <td className="td">{L.facName(x.facilityId)}</td>
                      <td className="td">{x.decision === 'accepted' ? <Badge tone="success">Accepted</Badge> : <Badge tone="critical">Declined</Badge>}</td>
                      <td className="td text-xs">{x.reason ? DECLINE_REASON_LABEL[x.reason] : '—'}{x.reasonNote && <div className="text-muted">{x.reasonNote}</div>}</td>
                      <td className="td text-xs">{L.userName(x.decidedBy)}</td>
                      <td className="td whitespace-nowrap text-xs">{fmtDateTime(x.at)}</td>
                      <td className="td"><div className="flex flex-wrap gap-1">{r.requiredResources.map(res => x.readinessSnapshot?.[res] && <span key={res} className="text-[11px] text-muted">{RESOURCE_LABEL[res]}: <b className="font-medium text-ink">{READINESS_LABEL[x.readinessSnapshot[res]!]}</b></span>)}</div></td>
                    </tr>
                  ))}
                </tbody>
              </Table>
            )}
          </Card>

          <Card title="Referral timeline" icon={ClipboardList}>
            <Timeline detail={q.data} facName={L.facName} userName={L.userName} />
          </Card>
        </div>

        <div className="space-y-5">
          <CoordinationPanel detail={q.data} canCoordinate={can('referrals:coordinate')} canEscalate={can('escalations:manage')} />

          {receiving && eff && (
            <Card title="Receiving facility readiness" subtitle="Current, as reported by facility staff. Stale = unknown.">
              <div className="space-y-1.5">
                {r.requiredResources.map(res => (
                  <div key={res} className="flex items-center justify-between text-sm">
                    <span>{RESOURCE_LABEL[res]}</span>
                    <span className="flex items-center gap-2"><span className="text-[11px] text-muted">{eff[res].record ? fmtAgo(eff[res].record!.updatedAt) : 'never'}</span><ReadinessBadge status={eff[res].status} stale={eff[res].stale && !!eff[res].record} /></span>
                  </div>
                ))}
              </div>
              <p className="mt-3 text-[11px] text-muted">An accepted referral does not guarantee conditions remain unchanged until arrival.</p>
            </Card>
          )}

          {escalations.length > 0 && (
            <Card title="Escalations" bodyClass="divide-y divide-line">
              {escalations.map(e => (
                <Link key={e.id} to={`/escalations/${e.id}`} className="flex items-center justify-between px-4 py-2.5 hover:bg-bg/60">
                  <div><div className="text-sm font-medium">{e.reference}</div><div className="text-xs text-muted">{ESCALATION_REASON_LABEL[e.reason]}</div></div>
                  <EscalationStatusBadge status={e.status} />
                </Link>
              ))}
            </Card>
          )}

          {['submitted', 'declined', 'escalated'].includes(r.status) && <EligibleFacilities category={r.category} exclude={[r.referringFacilityId, ...decisions.map(x => x.facilityId)]} facilities={d.facilities} />}
        </div>
      </div>
    </>
  )
}

function ClinicalCard({ detail }: { detail: ReferralDetail }) {
  const c = detail.referral.clinical
  if (!c) return (
    <Card title="Clinical referral summary" icon={Stethoscope}>
      <Notice tone="neutral" icon={Lock}>Clinical information is restricted. Your role can view referral status and coordination data, but not patient-level clinical details.</Notice>
    </Card>
  )
  return (
    <Card title="Clinical referral summary" icon={Stethoscope} subtitle="Read-only. Entered by the referring clinician on the Android app. Access to this record is audited.">
      <div className="grid gap-5 lg:grid-cols-2">
        <div className="space-y-4">
          <DL cols={1} items={[['Presenting complaint', c.presentingComplaint], ['Relevant history', c.relevantHistory]]} />
          <div>
            <div className="text-xs text-muted">Recorded observations</div>
            <ul className="mt-1 space-y-0.5 text-sm">{c.observations.map(o => <li key={o.label}><span className="text-muted">{o.label}:</span> {o.value} <span className="text-[11px] text-muted">({fmtDateTime(o.recordedAt)})</span></li>)}</ul>
          </div>
          <div>
            <div className="text-xs text-muted">Interventions documented</div>
            <ul className="mt-1 list-inside list-disc text-sm">{c.interventions.map(i => <li key={i}>{i}</li>)}</ul>
          </div>
        </div>
        <div className="space-y-3">
          {c.aiStructuredNotes && (
            <div className="rounded-lg border border-teal/30 bg-teal-50/50 p-3">
              <div className="mb-1.5 flex flex-wrap items-center gap-2"><Bot className="size-4 text-teal" /><span className="text-xs font-semibold">AI-structured notes</span><AiLabel />
                {c.aiStructuredNotes.confirmedByClinician ? <Badge tone="success">Clinician-confirmed</Badge> : <Badge tone="warning">Not confirmed by clinician</Badge>}</div>
              <pre className="whitespace-pre-wrap font-sans text-xs leading-relaxed">{c.aiStructuredNotes.text}</pre>
              <div className="mt-1.5 text-[10px] text-muted">Generated {fmtDateTime(c.aiStructuredNotes.generatedAt)}. AI structuring only; not a diagnosis or treatment recommendation.</div>
            </div>
          )}
          <div className="rounded-lg border border-line p-3">
            <div className="mb-1 text-xs font-semibold">Original clinical notes <span className="font-normal text-muted">(as written by clinician)</span></div>
            <p className="text-xs leading-relaxed">{c.originalNotes}</p>
          </div>
        </div>
      </div>
    </Card>
  )
}

function Timeline({ detail, facName, userName }: { detail: ReferralDetail; facName(id?: string): string; userName(id?: string): string }) {
  const tone = (t: string) => ['declined', 'escalated'].includes(t) ? 'bg-critical' : ['accepted', 'arrived', 'completed', 'escalation_resolved'].includes(t) ? 'bg-success' : ['coordinator_assigned', 'coordination_started', 'coordination_closed', 'facility_contacted', 'note_added'].includes(t) ? 'bg-teal' : 'bg-primary'
  return (
    <ol className="relative ml-2 border-l border-line">
      {detail.events.map(e => (
        <li key={e.id} className="mb-4 ml-5 last:mb-0">
          <span className={`absolute -left-[5px] mt-1.5 size-2.5 rounded-full ring-4 ring-white ${tone(e.type)}`} />
          <div className="flex flex-wrap items-baseline gap-x-3">
            <span className="text-sm font-medium">{EVENT_LABEL[e.type]}</span>
            <span className="text-xs text-muted">{fmtDateTime(e.at)}</span>
          </div>
          <div className="text-xs text-muted">
            {[e.actorUserId && userName(e.actorUserId), e.actorFacilityId && facName(e.actorFacilityId)].filter(Boolean).join(' · ') || 'System'}
          </div>
          {e.notes && <div className="mt-0.5 text-xs">{e.notes}</div>}
        </li>
      ))}
    </ol>
  )
}

function CoordinationPanel({ detail, canCoordinate, canEscalate }: { detail: ReferralDetail; canCoordinate: boolean; canEscalate: boolean }) {
  const r = detail.referral
  const s = useSession()
  const snap = useSnapshot()
  const L = useLookups(snap.data)
  const [modal, setModal] = useState<null | 'note' | 'contact' | 'escalate' | 'close'>(null)
  const assign = useAction((uid: string) => api.assignReferralCoordinator(r.id, uid), { success: 'Coordinator assigned' })
  const status = useAction((x: { status: 'under_coordination' | 'closed'; note?: string }) => api.setCoordinationStatus(r.id, x.status, x.note), { success: 'Coordination status updated' })
  const done = ['completed'].includes(r.status)

  if (!canCoordinate && !canEscalate) return (
    <Card title="Coordination"><Notice tone="neutral" icon={Lock}>Your role has read-only access to referrals. Coordination actions are available to county referral coordinators.</Notice>
      <NotesList notes={detail.notes} userName={L.userName} facName={L.facName} /></Card>
  )
  return (
    <Card title="Coordination" subtitle="County coordination actions. These never change clinical decisions, arrival or completion records.">
      <div className="space-y-3">
        {canCoordinate && (
          <Field label="Assigned coordinator">
            <select className="input" value={r.assignedCoordinatorId ?? ''} disabled={assign.isPending || done} onChange={e => e.target.value && assign.mutate(e.target.value)}>
              <option value="">Unassigned</option>
              {L.coordinators.map(u => <option key={u.id} value={u.id}>{u.fullName}{u.id === s.user.id ? ' (me)' : ''}</option>)}
            </select>
          </Field>
        )}
        <div className="grid grid-cols-2 gap-2">
          {canCoordinate && <Button size="sm" icon={MessageSquarePlus} onClick={() => setModal('note')}>Add note</Button>}
          {canCoordinate && <Button size="sm" icon={Phone} onClick={() => setModal('contact')}>Contact facility</Button>}
          {canCoordinate && r.coordinationStatus !== 'under_coordination' && <Button size="sm" icon={UserPlus} loading={status.isPending} disabled={done} onClick={() => status.mutate({ status: 'under_coordination' })}>Mark under coordination</Button>}
          {canCoordinate && r.coordinationStatus === 'under_coordination' && <Button size="sm" icon={CheckCircle2} onClick={() => setModal('close')}>Close coordination</Button>}
          {canEscalate && <Button size="sm" variant="danger" icon={ShieldAlert} disabled={done || r.status === 'arrived' || detail.escalations.some(e => !['resolved', 'closed'].includes(e.status))} onClick={() => setModal('escalate')}>Escalate</Button>}
        </div>
        <NotesList notes={detail.notes} userName={L.userName} facName={L.facName} />
      </div>
      <NoteModal open={modal === 'note' || modal === 'contact'} kind={modal === 'contact' ? 'contact' : 'note'} referralId={r.id} onClose={() => setModal(null)}
        facilities={[r.referringFacilityId, ...new Set(detail.decisions.map(x => x.facilityId)), r.receivingFacilityId].filter(Boolean).map(id => L.facilities.get(id!)).filter((f, i, a): f is Facility => !!f && a.indexOf(f) === i)} />
      <EscalateModal open={modal === 'escalate'} referralId={r.id} onClose={() => setModal(null)} />
      <CloseCoordModal open={modal === 'close'} onClose={() => setModal(null)} onConfirm={note => status.mutateAsync({ status: 'closed', note }).then(() => setModal(null))} />
    </Card>
  )
}

function NotesList({ notes, userName, facName }: { notes: CoordinationNote[]; userName(id?: string): string; facName(id?: string): string }) {
  if (!notes.length) return <p className="text-xs text-muted">No internal coordination notes yet.</p>
  return (
    <div>
      <div className="mb-1.5 text-xs font-medium text-muted">Internal coordination notes</div>
      <ul className="max-h-72 space-y-2 overflow-auto">
        {[...notes].reverse().map(n => (
          <li key={n.id} className="rounded-lg bg-bg px-3 py-2 text-xs">
            <div className="flex justify-between gap-2 text-muted"><span className="font-medium text-ink">{userName(n.authorId)}</span><span>{fmtDateTime(n.at)}</span></div>
            {n.kind === 'contact' && <div className="text-teal">Contacted {facName(n.targetFacilityId)} via {n.channel}</div>}
            {n.kind === 'action' && <div className="text-primary">Action recorded</div>}
            <div className="mt-0.5 whitespace-pre-wrap">{n.text}</div>
          </li>
        ))}
      </ul>
    </div>
  )
}

export function NoteModal({ open, onClose, referralId, escalationId, kind, facilities }: { open: boolean; onClose(): void; referralId: string; escalationId?: string; kind: 'note' | 'contact' | 'action'; facilities: Facility[] }) {
  const [text, setText] = useState('')
  const [channel, setChannel] = useState<'phone' | 'sms' | 'in_app'>('phone')
  const [fid, setFid] = useState('')
  const add = useAction(() => api.addCoordinationNote(referralId, { kind, text, escalationId, ...(kind === 'contact' ? { channel, targetFacilityId: fid } : {}) }), { success: kind === 'contact' ? 'Contact recorded' : kind === 'action' ? 'Action recorded' : 'Note added' })
  const target = facilities.find(f => f.id === fid)
  const title = kind === 'contact' ? 'Contact a facility' : kind === 'action' ? 'Record action taken' : 'Add internal coordination note'
  return (
    <Modal open={open} onClose={onClose} title={title}
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" loading={add.isPending} disabled={!text.trim() || (kind === 'contact' && !fid)} onClick={() => add.mutateAsync(undefined).then(() => { setText(''); onClose() })}>Save</Button></>}>
      {kind === 'contact' && (
        <>
          <Field label="Facility" required>
            <select className="input" value={fid} onChange={e => setFid(e.target.value)}>
              <option value="">Select facility…</option>
              {facilities.map(f => <option key={f.id} value={f.id}>{f.name}</option>)}
            </select>
          </Field>
          {target && (
            <div className="rounded-lg border border-line p-2 text-xs">
              <div className="mb-1 font-medium">Designated contacts (approved channels)</div>
              {target.contacts.map(c => <div key={c.id} className="flex justify-between"><span>{c.name}</span><a className="link" href={`tel:${c.phone.replace(/\s/g, '')}`}>{c.phone}</a></div>)}
              <div className="flex justify-between"><span>Facility line</span><a className="link" href={`tel:${target.phone.replace(/\s/g, '')}`}>{target.phone}</a></div>
            </div>
          )}
          <Field label="Channel">
            <select className="input" value={channel} onChange={e => setChannel(e.target.value as typeof channel)}>
              <option value="phone">Phone call</option><option value="sms">SMS</option><option value="in_app">TibaReady in-app message</option>
            </select>
          </Field>
        </>
      )}
      <Field label={kind === 'contact' ? 'Outcome of contact' : kind === 'action' ? 'Action taken' : 'Note'} required hint="Internal note. Do not record patient names or identifying details.">
        <textarea className="input min-h-24" value={text} onChange={e => setText(e.target.value)} />
      </Field>
    </Modal>
  )
}

function EscalateModal({ open, onClose, referralId }: { open: boolean; onClose(): void; referralId: string }) {
  const [reason, setReason] = useState<EscalationReason>('multiple_declines')
  const [note, setNote] = useState('')
  const esc = useAction(() => api.escalateReferral(referralId, reason, note), { success: e => `Escalation ${e.reference} created` })
  return (
    <Modal open={open} onClose={onClose} title="Escalate to county coordination"
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="danger" icon={ShieldAlert} loading={esc.isPending} disabled={!note.trim()} onClick={() => esc.mutateAsync(undefined).then(onClose)}>Escalate</Button></>}>
      <Field label="Escalation reason">
        <select className="input" value={reason} onChange={e => setReason(e.target.value as EscalationReason)}>
          {Object.entries(ESCALATION_REASON_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
      </Field>
      <Field label="Note" required><textarea className="input min-h-20" value={note} onChange={e => setNote(e.target.value)} /></Field>
    </Modal>
  )
}

function CloseCoordModal({ open, onClose, onConfirm }: { open: boolean; onClose(): void; onConfirm(note: string): Promise<unknown> }) {
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState(false)
  return (
    <Modal open={open} onClose={onClose} title="Close coordination case"
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" loading={busy} disabled={!note.trim()} onClick={() => { setBusy(true); onConfirm(note).finally(() => setBusy(false)) }}>Close case</Button></>}>
      <p className="text-sm text-muted">Closing the coordination case does not change the referral's clinical status.</p>
      <Field label="Closing note" required><textarea className="input min-h-20" value={note} onChange={e => setNote(e.target.value)} /></Field>
    </Modal>
  )
}

function EligibleFacilities({ category, exclude, facilities }: { category: ReferralDetail['referral']['category']; exclude: string[]; facilities: Facility[] }) {
  const snap = useSnapshot()
  if (!snap.data) return null
  const res = facilities.filter(f => !exclude.includes(f.id) && f.participation.canReceive).map(f => checkEligibility(f, category, snap.data!.readiness, snap.data!.settings))
    .sort((a, b) => Number(b.eligible) - Number(a.eligible))
  return (
    <Card title="Matching engine view" subtitle="Deterministic eligibility of facilities not yet contacted. For coordination reference only. Routing is done by the referring facility.">
      {res.length === 0 ? <p className="text-xs text-muted">No other receiving facilities in the network.</p> : (
        <ul className="space-y-2">
          {res.map(e => (
            <li key={e.facility.id} className="rounded-lg border border-line p-2.5">
              <div className="flex items-center justify-between gap-2">
                <Link to={`/network/${e.facility.id}`} className="link text-sm font-medium">{e.facility.name}</Link>
                {e.eligible ? <Badge tone="success">Eligible</Badge> : <Badge tone="neutral">Not eligible</Badge>}
              </div>
              {!e.eligible && <ul className="mt-1 space-y-0.5">{e.checks.filter(c => !c.ok).map(c => <li key={c.label} className="flex items-center gap-1 text-[11px] text-muted"><XCircle className="size-3 text-critical" />{c.label}{c.detail && `: ${c.detail.replace(/_/g, ' ')}`}</li>)}</ul>}
            </li>
          ))}
        </ul>
      )}
    </Card>
  )
}
