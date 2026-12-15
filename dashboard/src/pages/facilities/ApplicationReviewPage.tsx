import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { CheckCircle2, ClipboardCheck, FileQuestion, History, Pencil, Save, XCircle } from 'lucide-react'
import { api, type ApplicationAction } from '@/api'
import type { CapabilityKey, FacilityApplication, VerificationStatus } from '@/api/types'
import { useAuth } from '@/app/auth'
import { useAction, useApplication, useSnapshot, qk } from '@/app/data'
import { useLookups } from '@/app/lookups'
import { ApplicationStatusBadge, VerificationBadge } from '@/components/domain'
import { Badge, Button, Card, DL, ErrorState, Field, Loading, Modal, Notice, Table } from '@/components/ui'
import { APPLICATION_STATUS_LABEL, CAPABILITY_LABEL, CATEGORY_LABEL, CATEGORY_PROTOCOL, CONTACT_ROLE_LABEL, OWNERSHIP_LABEL } from '@/domain/labels'
import { fmtDateTime } from '@/lib/format'

export function ApplicationReviewPage() {
  const { id = '' } = useParams()
  const q = useApplication(id)
  const snap = useSnapshot()
  const L = useLookups(snap.data)
  const { can } = useAuth()
  const nav = useNavigate()
  const [modal, setModal] = useState<null | 'approve' | 'reject' | 'request_info'>(null)
  const [notes, setNotes] = useState<string | null>(null)
  const invalidate = [qk.application(id), qk.applications, qk.snapshot, qk.notifications]
  const review = useAction((x: { action: ApplicationAction; reason?: string }) => api.reviewApplication(id, x.action, x.reason), {
    success: a => `Application ${a.reference}: ${APPLICATION_STATUS_LABEL[a.status]}`, invalidate,
  })

  if (q.isLoading) return <Loading />
  if (q.error || !q.data) return <ErrorState error={q.error} retry={() => q.refetch()} />
  const a = q.data
  const p = a.payload
  const reviewer = can('applications:review')
  const open = ['submitted', 'under_review'].includes(a.status)
  const declared = p.capabilities.filter(c => c.declared)
  const verifiedCount = declared.filter(c => c.verification === 'verified').length
  const pendingCaps = declared.filter(c => c.verification === 'unverified' || c.verification === 'reverification_requested').length
  const willDrop = p.participation.receivableCategories.filter(cat => CATEGORY_PROTOCOL[cat].capabilities.some(k => p.capabilities.find(c => c.key === k)?.verification !== 'verified'))

  return (
    <>
      <div className="mb-5 flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex items-center gap-3"><h1 className="text-xl font-semibold">{p.basics.name}</h1><ApplicationStatusBadge status={a.status} /></div>
          <p className="mt-1 text-sm text-muted">{a.reference} · {a.source === 'facility_onboarding' ? 'Facility onboarding application' : 'County registration'} · submitted {fmtDateTime(a.submittedAt)} by {L.userName(a.submittedBy)}</p>
          {a.facilityId && a.status === 'approved' && <Link className="link mt-1 inline-block text-sm" to={`/facilities/${a.facilityId}`}>Open facility profile →</Link>}
        </div>
        {reviewer && (
          <div className="flex flex-wrap gap-2">
            {a.status === 'submitted' && <Button icon={ClipboardCheck} loading={review.isPending} onClick={() => review.mutate({ action: 'start_review' })}>Start review</Button>}
            {a.status === 'info_required' && can('facilities:register') && a.source === 'county_registration' && <Button icon={Pencil} onClick={() => nav(`/facilities/register/${a.id}`)}>Update & resubmit</Button>}
            {open && <Button icon={FileQuestion} onClick={() => setModal('request_info')}>Request information</Button>}
            {(open || a.status === 'info_required') && <Button variant="danger" icon={XCircle} onClick={() => setModal('reject')}>Reject</Button>}
            {open && <Button variant="primary" icon={CheckCircle2} onClick={() => setModal('approve')}>Approve</Button>}
          </div>
        )}
      </div>

      {open && reviewer && (
        <Notice tone={pendingCaps ? 'warning' : 'success'} className="mb-5">
          {verifiedCount} of {declared.length} declared capabilities verified{pendingCaps ? `, ${pendingCaps} still awaiting verification` : ''}. A capability is only used for referral matching once verified here. Selecting it in the application is not enough.
        </Notice>
      )}

      <div className="grid gap-5 xl:grid-cols-[1fr_400px]">
        <div className="space-y-5">
          <Card title="Facility information">
            <DL cols={3} items={[
              ['Official name', p.basics.name], ['Registration code', <span className="font-mono">{p.basics.registrationCode}</span>], ['Level', `Level ${p.basics.level}`],
              ['Type', OWNERSHIP_LABEL[p.basics.ownership]], ['Sub-county / ward', `${p.basics.subCounty} / ${p.basics.ward}`], ['Physical address', p.basics.address],
              ['GPS', p.basics.gps ? `${p.basics.gps.lat}, ${p.basics.gps.lng}` : 'Not provided'], ['Telephone', p.basics.phone], ['Email', p.basics.email],
            ]} />
          </Card>
          <Card title="Facility contacts" bodyClass="p-0">
            <Table><thead className="bg-bg/60"><tr>{['Role', 'Name', 'Phone', 'Email'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
              <tbody className="divide-y divide-line">{p.contacts.map(c => <tr key={c.id}><td className="td text-xs">{CONTACT_ROLE_LABEL[c.role]}</td><td className="td">{c.name}</td><td className="td">{c.phone}</td><td className="td">{c.email ?? '—'}</td></tr>)}</tbody>
            </Table>
          </Card>
          <Card title="Declared clinical capabilities" subtitle="Verify each capability through the county verification process (site visit, licence check, assessment report)." bodyClass="p-0">
            <Table>
              <thead className="bg-bg/60"><tr>{['Capability', 'Declared', 'Verification', 'Verified by / date', 'Notes', ''].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
              <tbody className="divide-y divide-line">
                {p.capabilities.map(c => (
                  <tr key={c.key} className={c.declared ? '' : 'text-muted'}>
                    <td className="td">{CAPABILITY_LABEL[c.key]}</td>
                    <td className="td">{c.declared ? 'Yes' : 'No'}</td>
                    <td className="td">{c.declared ? <VerificationBadge status={c.verification} /> : '—'}</td>
                    <td className="td text-xs">{c.verifiedBy ? `${L.userName(c.verifiedBy)} · ${fmtDateTime(c.verifiedAt)}` : '—'}</td>
                    <td className="td max-w-56 text-xs">{c.notes ?? '—'}</td>
                    <td className="td text-right">{c.declared && open && reviewer && <VerifyCapability app={a} capKey={c.key} current={c.verification} />}</td>
                  </tr>
                ))}
              </tbody>
            </Table>
          </Card>
          <Card title="Requested referral participation">
            <DL cols={3} items={[
              ['Initiate referrals', p.participation.canInitiate ? 'Yes' : 'No'], ['Receive referrals', p.participation.canReceive ? 'Yes' : 'No'], ['Receive maternal emergencies', p.participation.canReceiveMaternal ? 'Yes' : 'No'],
            ]} />
            {p.participation.canReceive && (
              <div className="mt-3 flex flex-wrap gap-1.5">
                {p.participation.receivableCategories.map(c => <Badge key={c} tone={willDrop.includes(c) && open ? 'warning' : 'teal'} title={willDrop.includes(c) ? 'Required capability not yet verified' : undefined}>{CATEGORY_LABEL[c]}{willDrop.includes(c) && open ? ' · needs verification' : ''}</Badge>)}
              </div>
            )}
          </Card>
          {p.supportingInfo && <Card title="Submitted supporting information"><p className="text-sm">{p.supportingInfo}</p></Card>}
        </div>

        <div className="space-y-5">
          {reviewer && (
            <Card title="Review notes" icon={Save}>
              <textarea className="input min-h-24" placeholder="Internal review notes" value={notes ?? a.reviewNotes ?? ''} onChange={e => setNotes(e.target.value)} />
              <Button size="sm" className="mt-2" loading={review.isPending && review.variables?.action === 'note'} disabled={!notes?.trim()} onClick={() => review.mutateAsync({ action: 'note', reason: notes! }).then(() => setNotes(null))}>Save review notes</Button>
            </Card>
          )}
          <Card title="Application history" icon={History}>
            <ol className="space-y-3">
              {[...a.history].reverse().map(h => (
                <li key={h.id} className="text-xs">
                  <div className="flex justify-between gap-2"><span className="font-medium capitalize text-ink">{h.action.replace(/_/g, ' ')}</span><span className="text-muted">{fmtDateTime(h.at)}</span></div>
                  <div className="text-muted">{L.userName(h.by)}{h.previousStatus && h.newStatus && ` · ${APPLICATION_STATUS_LABEL[h.previousStatus]} → ${APPLICATION_STATUS_LABEL[h.newStatus]}`}</div>
                  {h.reason && <div className="mt-0.5">{h.reason}</div>}
                </li>
              ))}
            </ol>
          </Card>
        </div>
      </div>

      <DecisionModal open={modal !== null} action={modal} app={a} willDrop={willDrop.map(c => CATEGORY_LABEL[c])} pendingCaps={pendingCaps} onClose={() => setModal(null)}
        onConfirm={reason => review.mutateAsync({ action: modal!, reason: reason || undefined }).then(() => setModal(null))} />
    </>
  )
}

function VerifyCapability({ app, capKey, current }: { app: FacilityApplication; capKey: CapabilityKey; current: VerificationStatus }) {
  const [open, setOpen] = useState(false)
  const [outcome, setOutcome] = useState<VerificationStatus>('verified')
  const [notes, setNotes] = useState('')
  const act = useAction(() => api.verifyApplicationCapability(app.id, capKey, outcome, notes || undefined), { success: 'Capability verification recorded', invalidate: [qk.application(app.id), qk.applications, qk.snapshot] })
  return (
    <>
      <Button size="sm" variant={current === 'verified' ? 'ghost' : 'secondary'} onClick={() => setOpen(true)}>{current === 'verified' ? 'Change' : 'Verify'}</Button>
      <Modal open={open} onClose={() => setOpen(false)} title={`Verify: ${CAPABILITY_LABEL[capKey]}`}
        footer={<><Button onClick={() => setOpen(false)}>Cancel</Button><Button variant="primary" loading={act.isPending} disabled={outcome !== 'verified' && !notes.trim()} onClick={() => act.mutateAsync(undefined).then(() => setOpen(false))}>Record outcome</Button></>}>
        <p className="text-sm text-muted">Record the outcome of the county verification process for this capability. Your name and the time are recorded in the audit trail.</p>
        <Field label="Outcome">
          <select className="input" value={outcome} onChange={e => setOutcome(e.target.value as VerificationStatus)}>
            <option value="verified">Verified: capability confirmed</option>
            <option value="not_confirmed">Not confirmed: could not be verified</option>
          </select>
        </Field>
        <Field label="Verification notes" required={outcome !== 'verified'} hint="e.g. evidence reviewed, site visit date"><textarea className="input min-h-20" value={notes} onChange={e => setNotes(e.target.value)} /></Field>
      </Modal>
    </>
  )
}

function DecisionModal({ open, action, app, willDrop, pendingCaps, onClose, onConfirm }: { open: boolean; action: null | 'approve' | 'reject' | 'request_info'; app: FacilityApplication; willDrop: string[]; pendingCaps: number; onClose(): void; onConfirm(reason: string): Promise<unknown> }) {
  const [reason, setReason] = useState('')
  const [busy, setBusy] = useState(false)
  if (!action) return null
  const needs = action !== 'approve'
  const title = { approve: 'Approve facility', reject: 'Reject application', request_info: 'Request additional information' }[action]
  return (
    <Modal open={open} onClose={onClose} title={title}
      footer={<><Button onClick={onClose}>Cancel</Button>
        <Button variant={action === 'reject' ? 'danger' : 'primary'} loading={busy} disabled={needs && reason.trim().length < 10}
          onClick={() => { setBusy(true); onConfirm(reason).catch(() => {}).finally(() => setBusy(false)) }}>{title}</Button></>}>
      {action === 'approve' && (
        <div className="space-y-2 text-sm">
          <p><strong>{app.payload.basics.name}</strong> will become an <strong>active</strong> network participant. Authorised personnel can then be assigned to it.</p>
          {pendingCaps > 0 && <Notice tone="warning">{pendingCaps} declared capabilities are not verified. They will remain unverified and will not be used for referral matching.</Notice>}
          {willDrop.length > 0 && <Notice tone="warning">Receiving will be limited to verified capabilities. These categories will be removed: {willDrop.join(', ')}.</Notice>}
          <p className="text-xs text-muted">Approval does not mean the facility is currently ready for every referral. Readiness is reported separately by its staff.</p>
        </div>
      )}
      {action === 'reject' && <p className="text-sm text-muted">The facility record will be marked rejected and excluded from the network. The application and audit history are preserved.</p>}
      {action === 'request_info' && <p className="text-sm text-muted">The application will move to "Additional Information Required" until the facility responds.</p>}
      <Field label={action === 'approve' ? 'Approval note (optional)' : 'Reason'} required={needs} hint={needs ? 'At least 10 characters. Recorded with your name and time.' : undefined}>
        <textarea className="input min-h-24" value={reason} onChange={e => setReason(e.target.value)} />
      </Field>
    </Modal>
  )
}
