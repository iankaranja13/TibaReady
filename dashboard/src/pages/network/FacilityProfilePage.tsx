import { useState, type ReactNode } from 'react'
import { Link, useParams } from 'react-router-dom'
import { Ban, Info, Pencil, Plus, Power, RotateCcw, Trash2 } from 'lucide-react'
import { api } from '@/api'
import type { CapabilityKey, ContactRole, EmergencyCategory, Facility, FacilityAdminStatus, FacilityContact, VerificationStatus } from '@/api/types'
import { useAuth, useSession } from '@/app/auth'
import { qk, useAction, useFacilityDetail, useSnapshot } from '@/app/data'
import { useLookups } from '@/app/lookups'
import { AdminStatusBadge, ReadinessBadge, ReferralStatusBadge, VerificationBadge } from '@/components/domain'
import { Badge, Button, Card, DL, Empty, ErrorState, Field, Loading, Modal, Notice, Table, Tabs } from '@/components/ui'
import {
  ADMIN_STATUS_LABEL, CAPABILITY_LABEL, CATEGORIES, CATEGORY_LABEL, CATEGORY_PROTOCOL, CONTACT_ROLE_LABEL, DECLINE_REASON_LABEL,
  OWNERSHIP_LABEL, RESOURCES, RESOURCE_LABEL,
} from '@/domain/labels'
import { effectiveReadiness, mean } from '@/domain/rules'
import { fmtDate, fmtDateTime, fmtDuration } from '@/lib/format'

type Tab = 'overview' | 'capabilities' | 'readiness' | 'activity' | 'participation' | 'history'

export function FacilityProfilePage() {
  const { id = '' } = useParams()
  const q = useFacilityDetail(id)
  const snap = useSnapshot()
  const L = useLookups(snap.data)
  const { can } = useAuth()
  const session = useSession()
  const [tab, setTab] = useState<Tab>('overview')
  const [modal, setModal] = useState<null | 'edit' | FacilityAdminStatus>(null)

  if (q.isLoading || snap.isLoading) return <Loading />
  if (q.error || !q.data || !snap.data) return <ErrorState error={q.error ?? snap.error} retry={() => q.refetch()} />
  const { facility: f, readinessHistory, audit, application } = q.data
  const d = snap.data
  const eff = effectiveReadiness(f.id, d.readiness, d.settings)
  const hasReadiness = d.readiness.some(r => r.facilityId === f.id)
  const decisions = d.decisions.filter(x => x.facilityId === f.id)
  const responseMins = decisions.map(x => { const r = d.referrals.find(rr => rr.id === x.referralId); return r ? (+new Date(x.at) - +new Date(r.submittedAt)) / 60000 : null }).filter((x): x is number => x != null && x >= 0)
  const canStatus = can('facilities:status')
  const verified = f.capabilities.filter(c => c.verification === 'verified')
  const declaredOnly = f.capabilities.filter(c => c.declared && c.verification !== 'verified')

  return (
    <>
      <div className="mb-5 flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex items-center gap-3"><h1 className="text-xl font-semibold">{f.name}</h1><AdminStatusBadge status={f.adminStatus} /></div>
          <p className="mt-1 text-sm text-muted"><span className="font-mono">{f.registrationCode}</span> · Level {f.level} · {OWNERSHIP_LABEL[f.ownership]} · {f.ward}, {f.subCounty}</p>
        </div>
        <div className="flex flex-wrap gap-2">
          {can('facilities:edit') && !['rejected'].includes(f.adminStatus) && <Button icon={Pencil} onClick={() => setModal('edit')}>Edit details & contacts</Button>}
          {canStatus && f.adminStatus === 'active' && <Button variant="danger" icon={Ban} onClick={() => setModal('suspended')}>Suspend</Button>}
          {canStatus && ['active', 'suspended'].includes(f.adminStatus) && <Button variant="danger" icon={Power} onClick={() => setModal('inactive')}>Deactivate</Button>}
          {canStatus && ['suspended', 'inactive'].includes(f.adminStatus) && <Button variant="primary" icon={RotateCcw} onClick={() => setModal('active')}>Reactivate</Button>}
          {f.adminStatus === 'pending_verification' && application && <Link to={`/facilities/applications/${application.id}`}><Button variant="primary">Open application {application.reference}</Button></Link>}
        </div>
      </div>

      {f.adminStatus !== 'active' && (
        <Notice tone={f.adminStatus === 'pending_verification' ? 'warning' : 'critical'} className="mb-4">
          {f.adminStatus === 'pending_verification' ? 'This facility is awaiting verification and is not eligible to receive referrals.' : `This facility is ${ADMIN_STATUS_LABEL[f.adminStatus].toLowerCase()} and is excluded from all new receiving-facility recommendations. Historical referrals, verification and audit records are preserved.`}
        </Notice>
      )}

      {/* The three distinct concepts, side by side */}
      <div className="mb-5 grid gap-3 lg:grid-cols-3">
        <ConceptCard n="1" title="Registered capabilities" hint="Declared by the facility at registration">
          <div className="flex flex-wrap gap-1">{f.capabilities.filter(c => c.declared).map(c => <Badge key={c.key}>{CAPABILITY_LABEL[c.key]}</Badge>)}</div>
        </ConceptCard>
        <ConceptCard n="2" title="Verified capabilities" hint="Confirmed by the county; the only capabilities used for matching">
          {verified.length ? <div className="flex flex-wrap gap-1">{verified.map(c => <Badge key={c.key} tone="success">{CAPABILITY_LABEL[c.key]}</Badge>)}</div> : <span className="text-xs text-muted">None verified</span>}
          {declaredOnly.length > 0 && <div className="mt-2 text-[11px] text-warning-700">{declaredOnly.length} declared but not verified</div>}
        </ConceptCard>
        <ConceptCard n="3" title="Current operational readiness" hint={`Reported by facility staff · stale after ${d.settings.readinessFreshnessHours} h`}>
          {hasReadiness ? <div className="grid gap-y-1">{RESOURCES.map(r => <div key={r} className="flex items-center justify-between gap-2 text-xs"><span className="text-muted">{RESOURCE_LABEL[r]}</span><ReadinessBadge status={eff[r].status} /></div>)}</div> : <span className="text-xs text-muted">No readiness reported (not a receiving facility or never updated)</span>}
        </ConceptCard>
      </div>

      <Tabs value={tab} onChange={setTab} tabs={[
        { value: 'overview', label: 'Details & contacts' }, { value: 'capabilities', label: 'Capability verification' }, { value: 'readiness', label: 'Readiness history', count: readinessHistory.length },
        { value: 'activity', label: 'Referral activity', count: decisions.length }, { value: 'participation', label: 'Referral participation' }, { value: 'history', label: 'Registration & audit history' },
      ]} />

      {tab === 'overview' && (
        <div className="grid gap-5 xl:grid-cols-2">
          <Card title="Facility details">
            <DL items={[
              ['Facility name', f.name], ['Registration code', <span className="font-mono">{f.registrationCode}</span>], ['Facility level', `Level ${f.level}`], ['Facility type', OWNERSHIP_LABEL[f.ownership]],
              ['County', session.county.name], ['Sub-county', f.subCounty], ['Ward', f.ward], ['Physical location', f.address],
              ['GPS coordinates', f.gps ? `${f.gps.lat}, ${f.gps.lng}` : 'Not recorded'], ['Telephone', f.phone], ['Email', f.email], ['Registered', fmtDate(f.createdAt)],
            ]} />
          </Card>
          <Card title="Designated facility contacts" bodyClass="p-0">
            <Table><thead className="bg-bg/60"><tr>{['Role', 'Name', 'Phone', 'Email'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
              <tbody className="divide-y divide-line">{f.contacts.map(c => <tr key={c.id}><td className="td text-xs">{CONTACT_ROLE_LABEL[c.role]}</td><td className="td">{c.name}</td><td className="td"><a className="link" href={`tel:${c.phone.replace(/\s/g, '')}`}>{c.phone}</a></td><td className="td text-xs">{c.email ?? '—'}</td></tr>)}</tbody>
            </Table>
          </Card>
        </div>
      )}

      {tab === 'capabilities' && <CapabilitiesTab f={f} canEdit={can('facilities:edit') && f.adminStatus !== 'rejected'} userName={L.userName} />}

      {tab === 'readiness' && (
        <Card title="Readiness update history" subtitle="Every readiness change recorded by facility personnel. County administrators cannot edit readiness." bodyClass="p-0">
          {readinessHistory.length === 0 ? <Empty title="No readiness records" /> : (
            <Table className="max-h-[480px]">
              <thead className="sticky top-0 bg-white"><tr>{['Time', 'Resource', 'Reported status', 'Updated by'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
              <tbody className="divide-y divide-line">{readinessHistory.slice(0, 200).map(r => <tr key={r.id}><td className="td whitespace-nowrap text-xs">{fmtDateTime(r.updatedAt)}</td><td className="td">{RESOURCE_LABEL[r.resource]}</td><td className="td"><ReadinessBadge status={r.status} /></td><td className="td text-xs">{L.userName(r.updatedBy)}</td></tr>)}</tbody>
            </Table>
          )}
        </Card>
      )}

      {tab === 'activity' && (
        <div className="space-y-5">
          <div className="grid gap-3 sm:grid-cols-4">
            <MiniStat label="Referrals sent from facility" value={d.referrals.filter(r => r.referringFacilityId === f.id).length} />
            <MiniStat label="Decisions as receiving facility" value={decisions.length} />
            <MiniStat label="Acceptance rate" value={decisions.length ? `${Math.round(100 * decisions.filter(x => x.decision === 'accepted').length / decisions.length)}%` : '—'} sub={`${decisions.filter(x => x.decision === 'accepted').length} accepted / ${decisions.length} decisions`} />
            <MiniStat label="Average time to decision" value={responseMins.length >= 5 ? fmtDuration(mean(responseMins)) : '—'} sub={responseMins.length >= 5 ? `n = ${responseMins.length}` : 'Insufficient data (fewer than 5 decisions)'} />
          </div>
          <Card title="Acceptance & decline history" bodyClass="p-0">
            {decisions.length === 0 ? <Empty title="No decisions recorded" /> : (
              <Table className="max-h-[480px]">
                <thead className="sticky top-0 bg-white"><tr>{['Referral', 'Status now', 'Decision', 'Reason', 'Time'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
                <tbody className="divide-y divide-line">
                  {[...decisions].sort((a, b) => b.at.localeCompare(a.at)).slice(0, 200).map(x => {
                    const r = d.referrals.find(rr => rr.id === x.referralId)
                    return <tr key={x.id}><td className="td"><Link className="link" to={`/referrals/${x.referralId}`}>{r?.reference}</Link></td><td className="td">{r && <ReferralStatusBadge status={r.status} />}</td><td className="td">{x.decision === 'accepted' ? <Badge tone="success">Accepted</Badge> : <Badge tone="critical">Declined</Badge>}</td><td className="td text-xs">{x.reason ? DECLINE_REASON_LABEL[x.reason] : '—'}</td><td className="td text-xs">{fmtDateTime(x.at)}</td></tr>
                  })}
                </tbody>
              </Table>
            )}
          </Card>
        </div>
      )}

      {tab === 'participation' && <ParticipationTab f={f} canEdit={can('facilities:edit') && f.adminStatus !== 'rejected'} />}

      {tab === 'history' && (
        <div className="grid gap-5 xl:grid-cols-2">
          <Card title="Registration history">
            {application ? (
              <ol className="space-y-2.5">
                {[...application.history].reverse().map(h => <li key={h.id} className="text-xs"><div className="flex justify-between"><span className="font-medium capitalize">{h.action.replace(/_/g, ' ')}</span><span className="text-muted">{fmtDateTime(h.at)}</span></div><div className="text-muted">{L.userName(h.by)}</div>{h.reason && <div>{h.reason}</div>}</li>)}
                <li><Link to={`/facilities/applications/${application.id}`} className="link text-xs">Open application {application.reference} →</Link></li>
              </ol>
            ) : <Empty title="No application on record" />}
          </Card>
          <Card title="Administrative audit trail" subtitle="Changes to profile, capabilities, participation and status">
            {audit.length === 0 ? <p className="text-xs text-muted">No administrative changes recorded since registration{!can('audit:read') && !can('facilities:edit') ? ', or your role cannot view the audit trail' : ''}.</p> : (
              <ol className="space-y-2.5">{audit.map(a => <li key={a.id} className="text-xs"><div className="flex justify-between"><span className="font-medium">{a.action.replace(/_/g, ' ')}</span><span className="text-muted">{fmtDateTime(a.at)}</span></div><div className="text-muted">{L.userName(a.userId)}</div>{a.reason && <div>{a.reason}</div>}{typeof a.previousValue === 'string' && <div className="text-muted">{String(a.previousValue)} → {String(a.newValue)}</div>}</li>)}</ol>
            )}
          </Card>
        </div>
      )}

      {modal === 'edit' && <EditFacilityModal f={f} onClose={() => setModal(null)} />}
      {modal && modal !== 'edit' && <StatusModal f={f} status={modal} onClose={() => setModal(null)} />}
    </>
  )
}

function ConceptCard({ n, title, hint, children }: { n: string; title: string; hint: string; children: ReactNode }) {
  return (
    <div className="card p-4">
      <div className="mb-2 flex items-center gap-2"><span className="grid size-5 place-items-center rounded-full bg-primary-50 text-[11px] font-semibold text-primary">{n}</span><span className="text-sm font-semibold">{title}</span></div>
      <div className="mb-2 text-[11px] text-muted">{hint}</div>
      {children}
    </div>
  )
}
const MiniStat = ({ label, value, sub }: { label: string; value: ReactNode; sub?: string }) => (
  <div className="card p-3"><div className="text-xs text-muted">{label}</div><div className="mt-0.5 text-xl font-semibold tabular-nums">{value}</div>{sub && <div className="text-[11px] text-muted">{sub}</div>}</div>
)

function CapabilitiesTab({ f, canEdit, userName }: { f: Facility; canEdit: boolean; userName(id?: string): string }) {
  const [edit, setEdit] = useState<null | { key: CapabilityKey; mode: 'verified' | 'not_confirmed' | 'reverification_requested' | 'declare' | 'undeclare' }>(null)
  const [notes, setNotes] = useState('')
  const act = useAction(() => api.reviewFacilityCapability(f.id, edit!.key, edit!.mode === 'declare' || edit!.mode === 'undeclare' ? 'unverified' : edit!.mode as VerificationStatus, notes || undefined, edit!.mode === 'declare' ? true : edit!.mode === 'undeclare' ? false : undefined),
    { success: 'Capability record updated', invalidate: [qk.facility(f.id), qk.snapshot] })
  const label = { verified: 'Confirm verification', not_confirmed: 'Mark not confirmed', reverification_requested: 'Request re-verification', declare: 'Record newly declared capability', undeclare: 'Remove declared capability' }
  return (
    <Card title="Registered & verified capabilities" subtitle="Changes are audited. A capability stops counting for matching as soon as it is no longer verified." bodyClass="p-0">
      <Notice tone="primary" icon={Info} className="m-3">Capability verification is separate from readiness: a verified blood transfusion service may still have no blood available today. That is reported by facility staff as readiness and never overwritten here.</Notice>
      <Table>
        <thead className="bg-bg/60"><tr>{['Capability', 'Declared', 'Verification', 'Verified by / date', 'Notes', ''].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
        <tbody className="divide-y divide-line">
          {f.capabilities.map(c => (
            <tr key={c.key} className={c.declared ? '' : 'text-muted'}>
              <td className="td">{CAPABILITY_LABEL[c.key]}</td>
              <td className="td">{c.declared ? 'Yes' : 'No'}</td>
              <td className="td">{c.declared ? <VerificationBadge status={c.verification} /> : '—'}</td>
              <td className="td text-xs">{c.verifiedBy ? `${userName(c.verifiedBy)} · ${fmtDate(c.verifiedAt)}` : '—'}</td>
              <td className="td max-w-64 text-xs">{c.notes ?? '—'}</td>
              <td className="td">
                {canEdit && (
                  <select className="input w-auto py-1 text-xs" value="" onChange={e => { setNotes(''); setEdit({ key: c.key, mode: e.target.value as never }) }} aria-label={`Actions for ${CAPABILITY_LABEL[c.key]}`}>
                    <option value="">Actions…</option>
                    {c.declared ? <>
                      {c.verification !== 'verified' && <option value="verified">Confirm verification</option>}
                      {c.verification === 'verified' && <option value="reverification_requested">Request re-verification</option>}
                      <option value="not_confirmed">Mark not confirmed</option>
                      <option value="undeclare">Remove declaration</option>
                    </> : <option value="declare">Record newly declared</option>}
                  </select>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </Table>
      <Modal open={!!edit} onClose={() => setEdit(null)} title={edit ? `${label[edit.mode]}: ${CAPABILITY_LABEL[edit.key]}` : ''}
        footer={<><Button onClick={() => setEdit(null)}>Cancel</Button><Button variant="primary" loading={act.isPending} disabled={!notes.trim()} onClick={() => act.mutateAsync(undefined).then(() => setEdit(null))}>Save</Button></>}>
        {edit?.mode === 'declare' && <p className="text-sm text-muted">The capability will be recorded as declared but <strong>unverified</strong>. It will not be used for matching until verified.</p>}
        {edit?.mode === 'reverification_requested' && <p className="text-sm text-muted">The capability will stop counting for matching until it is verified again. Receiving categories that depend on it will be disabled.</p>}
        <Field label="Notes / evidence" required><textarea className="input min-h-20" value={notes} onChange={e => setNotes(e.target.value)} /></Field>
      </Modal>
    </Card>
  )
}

function ParticipationTab({ f, canEdit }: { f: Facility; canEdit: boolean }) {
  const [p, setP] = useState(f.participation)
  const [reason, setReason] = useState('')
  const save = useAction(() => api.updateFacility(f.id, { participation: p }, reason || undefined), { success: 'Participation settings updated', invalidate: [qk.facility(f.id), qk.snapshot] })
  const verified = new Set(f.capabilities.filter(c => c.verification === 'verified').map(c => c.key))
  const dirty = JSON.stringify(p) !== JSON.stringify(f.participation)
  const toggle = (cat: EmergencyCategory) => setP(x => ({ ...x, receivableCategories: x.receivableCategories.includes(cat) ? x.receivableCategories.filter(c => c !== cat) : [...x.receivableCategories, cat] }))
  return (
    <Card title="Referral participation settings" subtitle="Receiving categories are only available where every required capability is verified.">
      <div className="space-y-2">
        {([['canInitiate', 'Can initiate referrals'], ['canReceive', 'Can receive referrals'], ['canReceiveMaternal', 'Can receive maternal emergency referrals']] as const).map(([k, l]) => (
          <label key={k} className="flex items-center gap-2.5 text-sm"><input type="checkbox" className="size-4 accent-primary" disabled={!canEdit || (k === 'canReceiveMaternal' && !p.canReceive)} checked={p[k]} onChange={e => setP(x => ({ ...x, [k]: e.target.checked }))} />{l}</label>
        ))}
      </div>
      <div className="mt-4 grid gap-2 md:grid-cols-2">
        {CATEGORIES.map(cat => {
          const missing = CATEGORY_PROTOCOL[cat].capabilities.filter(k => !verified.has(k))
          return (
            <label key={cat} className={`flex items-start gap-2.5 rounded-lg border border-line p-2.5 text-sm ${missing.length ? 'bg-bg/50 text-muted' : ''}`}>
              <input type="checkbox" className="mt-0.5 size-4 accent-primary" disabled={!canEdit || !p.canReceive || !p.canReceiveMaternal || (!!missing.length && !p.receivableCategories.includes(cat))} checked={p.receivableCategories.includes(cat)} onChange={() => toggle(cat)} />
              <span>{CATEGORY_LABEL[cat]}{missing.length > 0 && <span className="block text-[11px]">Unverified: {missing.map(k => CAPABILITY_LABEL[k]).join(', ')}</span>}</span>
            </label>
          )
        })}
      </div>
      {canEdit && dirty && (
        <div className="mt-4 flex items-end gap-2">
          <div className="flex-1"><Field label="Reason for change"><input className="input" value={reason} onChange={e => setReason(e.target.value)} /></Field></div>
          <Button onClick={() => setP(f.participation)}>Reset</Button>
          <Button variant="primary" loading={save.isPending} onClick={() => save.mutate(undefined)}>Save settings</Button>
        </div>
      )}
    </Card>
  )
}

function StatusModal({ f, status, onClose }: { f: Facility; status: FacilityAdminStatus; onClose(): void }) {
  const [reason, setReason] = useState('')
  const act = useAction(() => api.setFacilityStatus(f.id, status, reason), { success: `Facility status changed to ${ADMIN_STATUS_LABEL[status]}`, invalidate: [qk.facility(f.id), qk.snapshot, qk.notifications] })
  const verb = status === 'active' ? 'Reactivate' : status === 'suspended' ? 'Suspend' : 'Deactivate'
  return (
    <Modal open onClose={onClose} title={`${verb} ${f.name}`}
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant={status === 'active' ? 'primary' : 'danger'} loading={act.isPending} disabled={reason.trim().length < 10} onClick={() => act.mutateAsync(undefined).then(onClose)}>{verb}</Button></>}>
      <p className="text-sm text-muted">{status === 'active' ? 'The facility will again be eligible for recommendations, subject to verified capabilities and current readiness.' : 'The facility will be excluded from new receiving-facility recommendations immediately. Referrals already in progress, historical referrals, verification and audit records are preserved.'}</p>
      <Field label="Reason" required hint="At least 10 characters. Recorded in the audit trail."><textarea className="input min-h-20" value={reason} onChange={e => setReason(e.target.value)} /></Field>
    </Modal>
  )
}

function EditFacilityModal({ f, onClose }: { f: Facility; onClose(): void }) {
  const s = useSession()
  const [b, setB] = useState({ name: f.name, phone: f.phone, email: f.email, address: f.address, ward: f.ward, subCounty: f.subCounty })
  const [contacts, setContacts] = useState<FacilityContact[]>(f.contacts)
  const [reason, setReason] = useState('')
  const act = useAction(() => api.updateFacility(f.id, { basics: b, contacts }, reason || undefined), { success: 'Facility details updated', invalidate: [qk.facility(f.id), qk.snapshot] })
  const valid = b.name.trim().length >= 3 && /^(\+254|0)[\d\s]{9,13}$/.test(b.phone) && /\S+@\S+\.\S+/.test(b.email) && contacts.length > 0 && contacts.every(c => c.name.trim() && /^(\+254|0)[\d\s]{9,13}$/.test(c.phone))
  return (
    <Modal open onClose={onClose} title="Edit administrative details" wide
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" loading={act.isPending} disabled={!valid} onClick={() => act.mutateAsync(undefined).then(onClose)}>Save changes</Button></>}>
      <p className="text-xs text-muted">Administrative details only. Capabilities are changed through verification, and readiness is reported by facility staff.</p>
      <div className="grid gap-3 sm:grid-cols-2">
        <Field label="Facility name" required><input className="input" value={b.name} onChange={e => setB({ ...b, name: e.target.value })} /></Field>
        <Field label="Sub-county"><select className="input" value={b.subCounty} onChange={e => setB({ ...b, subCounty: e.target.value })}>{s.county.subCounties.map(x => <option key={x}>{x}</option>)}</select></Field>
        <Field label="Ward"><input className="input" value={b.ward} onChange={e => setB({ ...b, ward: e.target.value })} /></Field>
        <Field label="Physical address"><input className="input" value={b.address} onChange={e => setB({ ...b, address: e.target.value })} /></Field>
        <Field label="Telephone" required><input className="input" value={b.phone} onChange={e => setB({ ...b, phone: e.target.value })} /></Field>
        <Field label="Email" required><input className="input" value={b.email} onChange={e => setB({ ...b, email: e.target.value })} /></Field>
      </div>
      <div>
        <div className="mb-1 flex items-center justify-between"><span className="label">Designated contacts</span><Button size="sm" icon={Plus} onClick={() => setContacts([...contacts, { id: `c_${Date.now()}`, role: 'other', name: '', phone: '' }])}>Add</Button></div>
        <div className="space-y-2">
          {contacts.map((c, i) => (
            <div key={c.id} className="grid grid-cols-[150px_1fr_1fr_auto] gap-2">
              <select className="input py-1.5 text-xs" value={c.role} onChange={e => setContacts(contacts.map((x, j) => j === i ? { ...x, role: e.target.value as ContactRole } : x))}>{Object.entries(CONTACT_ROLE_LABEL).map(([k, l]) => <option key={k} value={k}>{l}</option>)}</select>
              <input className="input py-1.5" placeholder="Name" value={c.name} onChange={e => setContacts(contacts.map((x, j) => j === i ? { ...x, name: e.target.value } : x))} />
              <input className="input py-1.5" placeholder="Phone" value={c.phone} onChange={e => setContacts(contacts.map((x, j) => j === i ? { ...x, phone: e.target.value } : x))} />
              <button className="rounded p-1.5 text-muted hover:text-critical disabled:opacity-30" disabled={contacts.length <= 1} onClick={() => setContacts(contacts.filter((_, j) => j !== i))} aria-label="Remove"><Trash2 className="size-4" /></button>
            </div>
          ))}
        </div>
      </div>
      <Field label="Reason for change"><input className="input" value={reason} onChange={e => setReason(e.target.value)} /></Field>
    </Modal>
  )
}

