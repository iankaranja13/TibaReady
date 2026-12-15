/**
 * DEMO ONLY: plays the role of the TibaReady Android app (referring & receiving facility
 * staff) so the county workflows can be demonstrated without devices. It calls the demo
 * backend's facility-side operations, which enforce the same rules (eligibility, decline
 * reasons, status order) a real backend must. It is not available when VITE_DATA_MODE=http.
 */
import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { RotateCcw, Smartphone, WifiOff } from 'lucide-react'
import { api, simulator } from '@/api'
import type { DeclineReason, EmergencyCategory, EscalationReason, ReadinessStatus, ResourceKey } from '@/api/types'
import { simulatorView } from '@/api/demo/demoApi'
import { useQueryClient } from '@tanstack/react-query'
import { ReferralStatusBadge } from '@/components/domain'
import { useToast } from '@/components/Toast'
import { Badge, Button, Card, Field, Notice, PageHeader, Table } from '@/components/ui'
import { CAPABILITIES, CAPABILITY_LABEL, CATEGORIES, CATEGORY_LABEL, DECLINE_REASON_LABEL, ESCALATION_REASON_LABEL, READINESS_LABEL, RESOURCES, RESOURCE_LABEL } from '@/domain/labels'
import { checkEligibility } from '@/domain/rules'
import { fmtAgo } from '@/lib/format'

export function SimulatorPage() {
  const [view, setView] = useState(simulatorView)
  const [busy, setBusy] = useState(false)
  const toast = useToast()
  const qc = useQueryClient()
  useEffect(() => api.subscribe(() => setView(simulatorView())), [])
  if (!simulator) return null
  const sim = simulator
  const run = async (label: string, fn: () => Promise<unknown>) => {
    setBusy(true)
    try { await fn(); toast.success(label); setView(simulatorView()); qc.invalidateQueries() } catch (e) { toast.error((e as Error).message) } finally { setBusy(false) }
  }
  const county = 'county_nakuru'
  const facs = view.facilities.filter(f => f.countyId === county)
  const settings = view.settings.find(s => s.countyId === county)!
  const name = (id?: string) => facs.find(f => f.id === id)?.name ?? '—'
  const live = view.referrals.filter(r => facs.some(f => f.id === r.referringFacilityId) && !['completed'].includes(r.status)).sort((a, b) => b.updatedAt.localeCompare(a.updatedAt)).slice(0, 12)

  return (
    <>
      <PageHeader title="Android App Simulator (demo only)" subtitle="Stands in for referring and receiving facility staff using the TibaReady Android app. Use a second browser tab to watch the county dashboard update in real time." />
      <Notice tone="warning" icon={Smartphone} className="mb-5">
        Actions here are performed <strong>as facility personnel</strong> through facility-side operations, not by the county administrator. The same rules apply as in production: only eligible facilities can be sent a referral, declines need a reason, and progress must follow the status order. In a live deployment this page is removed and these events come from the Android app.
      </Notice>

      <div className="grid gap-5 xl:grid-cols-2">
        <CreateReferral facs={facs.filter(f => f.adminStatus === 'active' && f.participation.canInitiate && !f.participation.canReceive)} busy={busy}
          onCreate={(fid, cat, text) => run('Referral created and submitted (as referring nurse)', () => sim.createReferral({ referringFacilityId: fid, category: cat, presentingComplaint: text }))} />
        <ReadinessUpdate facs={facs.filter(f => f.adminStatus === 'active' && f.participation.canReceive)} readiness={view.readiness} busy={busy}
          onUpdate={(fid, res, st) => run(`Readiness updated (as ${name(fid)} staff)`, () => sim.updateReadiness(fid, res, st))} />
      </div>

      <Card className="mt-5" title="Referrals in progress" subtitle="Act as the referring or receiving facility" bodyClass="p-0">
        <Table>
          <thead className="bg-bg/60"><tr>{['Referral', 'Category', 'Referring', 'Receiving', 'Status', 'Facility actions'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
          <tbody className="divide-y divide-line">
            {live.map(r => {
              const contacted = new Set(view.decisions.filter(d => d.referralId === r.id).map(d => d.facilityId))
              const eligible = facs.filter(f => f.id !== r.referringFacilityId && !contacted.has(f.id) && checkEligibility(f, r.category, view.readiness, settings).eligible)
              const hasOpenEsc = view.escalations.some(e => e.referralId === r.id && !['resolved', 'closed'].includes(e.status))
              return (
                <tr key={r.id}>
                  <td className="td"><Link className="link font-medium" to={`/referrals/${r.id}`}>{r.reference}</Link><div className="text-[11px] text-muted">{fmtAgo(r.updatedAt)}</div></td>
                  <td className="td text-xs">{CATEGORY_LABEL[r.category]}</td>
                  <td className="td text-xs">{name(r.referringFacilityId)}</td>
                  <td className="td text-xs">{name(r.receivingFacilityId)}</td>
                  <td className="td"><ReferralStatusBadge status={r.status} /></td>
                  <td className="td">
                    <div className="flex flex-wrap items-center gap-1.5">
                      {['submitted', 'declined', 'escalated'].includes(r.status) && (eligible.length
                        ? <select className="input w-auto py-1 text-xs" value="" disabled={busy} onChange={e => e.target.value && run(`Sent to ${name(e.target.value)}`, () => sim.sendToFacility(r.id, e.target.value))}>
                            <option value="">Send to eligible facility…</option>{eligible.map(f => <option key={f.id} value={f.id}>{f.name}</option>)}
                          </select>
                        : <Badge tone="critical">No eligible facility</Badge>)}
                      {r.status === 'awaiting_response' && <>
                        <Button size="sm" variant="teal" disabled={busy} onClick={() => run('Accepted (as receiving clinician)', () => sim.decide(r.id, 'accepted'))}>Accept</Button>
                        <select className="input w-auto py-1 text-xs" value="" disabled={busy} onChange={e => e.target.value && run('Declined (as receiving clinician)', () => sim.decide(r.id, 'declined', e.target.value as DeclineReason))}>
                          <option value="">Decline because…</option>{Object.entries(DECLINE_REASON_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
                        </select>
                      </>}
                      {r.status === 'accepted' && <Button size="sm" disabled={busy} onClick={() => run('Transfer recorded (referring facility)', () => sim.recordProgress(r.id, 'transferred'))}>Record transfer</Button>}
                      {r.status === 'transferred' && <Button size="sm" disabled={busy} onClick={() => run('In transit', () => sim.recordProgress(r.id, 'in_transit'))}>In transit</Button>}
                      {['transferred', 'in_transit'].includes(r.status) && <Button size="sm" variant="teal" disabled={busy} onClick={() => run('Arrival recorded (receiving facility)', () => sim.recordProgress(r.id, 'arrived'))}>Record arrival</Button>}
                      {r.status === 'arrived' && <Button size="sm" disabled={busy} onClick={() => run('Referral completed (receiving facility)', () => sim.recordProgress(r.id, 'completed'))}>Complete</Button>}
                      {!hasOpenEsc && ['submitted', 'declined', 'awaiting_response'].includes(r.status) && (
                        <select className="input w-auto py-1 text-xs" value="" disabled={busy} onChange={e => e.target.value && run('Escalation raised by referring facility', () => sim.raiseEscalation(r.id, e.target.value as EscalationReason, 'Referring facility requests county assistance (simulated).'))}>
                          <option value="">Escalate to county…</option>{Object.entries(ESCALATION_REASON_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
                        </select>
                      )}
                    </div>
                  </td>
                </tr>
              )
            })}
          </tbody>
        </Table>
      </Card>

      <div className="mt-5 grid gap-5 xl:grid-cols-2">
        <OnboardingCard busy={busy} subCounties={['Kuresoi South', 'Njoro', 'Naivasha', 'Molo']} onSubmit={p => run('Onboarding application submitted (facility representative)', () => sim.submitOnboardingApplication(p))} />
        <Card title="Demo controls">
          <div className="space-y-3">
            {view.invited.length > 0 && (
              <div className="flex items-center justify-between gap-3 border-b border-line pb-3">
                <div><div className="text-sm font-medium">Pending staff invitations</div><div className="text-xs text-muted">Simulates the invited person accepting in the Android app.</div></div>
                <select className="input w-auto py-1.5 text-xs" value="" disabled={busy} onChange={e => e.target.value && run('Invitation accepted (as facility staff)', () => sim.acceptInvitation(e.target.value))}>
                  <option value="">Accept invitation for…</option>{view.invited.map(u => <option key={u.id} value={u.id}>{u.fullName} · {name(u.facilityId)}</option>)}
                </select>
              </div>
            )}
            <div className="flex items-center justify-between gap-3">
              <div><div className="text-sm font-medium">Simulate backend outage</div><div className="text-xs text-muted">All API calls fail; the dashboard shows Offline and blocks changes.</div></div>
              <Button icon={WifiOff} variant={sim.isOffline() ? 'danger' : 'secondary'} onClick={() => { sim.setOffline(!sim.isOffline()); setView(simulatorView()) }}>{sim.isOffline() ? 'Restore connection' : 'Go offline'}</Button>
            </div>
            <div className="flex items-center justify-between gap-3">
              <div><div className="text-sm font-medium">Reset demo data</div><div className="text-xs text-muted">Regenerates the synthetic dataset relative to now. Clears all demo changes.</div></div>
              <Button icon={RotateCcw} variant="danger" onClick={() => { if (confirm('Reset all synthetic demo data?')) { sim.reset(); setView(simulatorView()); qc.invalidateQueries(); toast.success('Demo data reset') } }}>Reset</Button>
            </div>
          </div>
        </Card>
      </div>
    </>
  )
}

function CreateReferral({ facs, busy, onCreate }: { facs: { id: string; name: string }[]; busy: boolean; onCreate(fid: string, cat: EmergencyCategory, text: string): void }) {
  const [fid, setFid] = useState(facs[0]?.id ?? '')
  const [cat, setCat] = useState<EmergencyCategory>('postpartum_haemorrhage')
  const [text, setText] = useState('Suspected postpartum haemorrhage after vaginal delivery')
  return (
    <Card title="Referring facility: create referral" subtitle="As a nurse at a lower-level facility">
      <div className="grid gap-3 sm:grid-cols-2">
        <Field label="Referring facility"><select className="input" value={fid} onChange={e => setFid(e.target.value)}>{facs.map(f => <option key={f.id} value={f.id}>{f.name}</option>)}</select></Field>
        <Field label="Emergency category"><select className="input" value={cat} onChange={e => setCat(e.target.value as EmergencyCategory)}>{CATEGORIES.map(c => <option key={c} value={c}>{CATEGORY_LABEL[c]}</option>)}</select></Field>
      </div>
      <Field label="Presenting complaint (synthetic, no real patient data)"><input className="input" value={text} onChange={e => setText(e.target.value)} /></Field>
      <Button variant="primary" className="mt-3" disabled={busy || !fid || !text.trim()} onClick={() => onCreate(fid, cat, text)}>Create & submit referral</Button>
    </Card>
  )
}

function ReadinessUpdate({ facs, readiness, busy, onUpdate }: { facs: { id: string; name: string }[]; readiness: { facilityId: string; resource: ResourceKey; status: ReadinessStatus; updatedAt: string }[]; busy: boolean; onUpdate(fid: string, res: ResourceKey, st: ReadinessStatus): void }) {
  const [fid, setFid] = useState(facs.find(f => f.id === 'fac_gilgil')?.id ?? facs[0]?.id ?? '')
  const [res, setRes] = useState<ResourceKey>('blood')
  const [st, setSt] = useState<ReadinessStatus>('available')
  const cur = readiness.find(r => r.facilityId === fid && r.resource === res)
  return (
    <Card title="Receiving facility: update readiness" subtitle="As authorised receiving-facility staff">
      <div className="grid gap-3 sm:grid-cols-3">
        <Field label="Facility"><select className="input" value={fid} onChange={e => setFid(e.target.value)}>{facs.map(f => <option key={f.id} value={f.id}>{f.name}</option>)}</select></Field>
        <Field label="Resource"><select className="input" value={res} onChange={e => setRes(e.target.value as ResourceKey)}>{RESOURCES.map(r => <option key={r} value={r}>{RESOURCE_LABEL[r]}</option>)}</select></Field>
        <Field label="New status"><select className="input" value={st} onChange={e => setSt(e.target.value as ReadinessStatus)}>{(['available', 'limited', 'unavailable'] as const).map(s => <option key={s} value={s}>{READINESS_LABEL[s]}</option>)}</select></Field>
      </div>
      <p className="mt-2 text-xs text-muted">Currently reported: {cur ? `${READINESS_LABEL[cur.status]}, ${fmtAgo(cur.updatedAt)}` : 'never'}</p>
      <Button variant="primary" className="mt-3" disabled={busy || !fid} onClick={() => onUpdate(fid, res, st)}>Submit readiness update</Button>
    </Card>
  )
}

function OnboardingCard({ busy, subCounties, onSubmit }: { busy: boolean; subCounties: string[]; onSubmit(p: Parameters<NonNullable<typeof simulator>['submitOnboardingApplication']>[0]): void }) {
  const [name, setName] = useState('Ngata Maternity Centre')
  const [code, setCode] = useState(`DEMO-${Math.floor(30000 + Math.random() * 9999)}`)
  const [sub, setSub] = useState(subCounties[0])
  const [caps, setCaps] = useState<string[]>(['bemonc', 'cemonc', 'operating_theatre', 'anaesthesia', 'blood_transfusion', 'maternity_services', 'obstetric_services'])
  return (
    <Card title="External onboarding: facility applies to join" subtitle="As a facility representative via the onboarding process. Always lands as Submitted, never active.">
      <div className="grid gap-3 sm:grid-cols-3">
        <Field label="Facility name"><input className="input" value={name} onChange={e => setName(e.target.value)} /></Field>
        <Field label="Registration code"><input className="input font-mono" value={code} onChange={e => setCode(e.target.value)} /></Field>
        <Field label="Sub-county"><select className="input" value={sub} onChange={e => setSub(e.target.value)}>{subCounties.map(s => <option key={s}>{s}</option>)}</select></Field>
      </div>
      <div className="mt-3 flex flex-wrap gap-x-4 gap-y-1">{CAPABILITIES.map(k => <label key={k} className="flex items-center gap-1.5 text-xs"><input type="checkbox" className="accent-primary" checked={caps.includes(k)} onChange={e => setCaps(e.target.checked ? [...caps, k] : caps.filter(c => c !== k))} />{CAPABILITY_LABEL[k]}</label>)}</div>
      <Button variant="primary" className="mt-3" disabled={busy || !name.trim() || !code.trim()} onClick={() => onSubmit({
        basics: { name, registrationCode: code.toUpperCase(), level: 4, ownership: 'private', countyId: 'county_nakuru', subCounty: sub, ward: sub, address: `${sub} town (synthetic)`, phone: '+254 700 555 010', email: 'admin@onboarding.demo.ke' },
        contacts: [{ id: 'c1', role: 'medical_superintendent', name: 'Dr. Synthetic Applicant', phone: '+254 700 555 011' }, { id: 'c2', role: 'maternity_in_charge', name: 'Nurse Synthetic Applicant', phone: '+254 700 555 012' }],
        capabilities: CAPABILITIES.map(k => ({ key: k, declared: caps.includes(k), verification: 'unverified' })),
        participation: { canInitiate: true, canReceive: true, canReceiveMaternal: true, receivableCategories: ['postpartum_haemorrhage', 'obstructed_prolonged_labour'] },
        supportingInfo: 'Licence and assessment documents (synthetic placeholders).',
      })}>Submit application</Button>
    </Card>
  )
}
