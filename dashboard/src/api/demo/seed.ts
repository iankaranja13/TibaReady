/**
 * SYNTHETIC demonstration data. All facilities, people and patients are fictional.
 * County and sub-county names are used only for realistic geography.
 */
import type {
  CapabilityKey, ClinicalSummary, EmergencyCategory, Escalation, Facility, FacilityApplication,
  FacilityCapability, ReadinessRecord, ReadinessStatus, Referral, ReferralDecision, ReferralEvent,
  ReferralParticipation, ResourceKey, User, DeclineReason, FacilityLevel, FacilityOwnership, ApplicationPayload,
} from '@/api/types'
import { CAPABILITIES, CATEGORIES, CATEGORY_PROTOCOL, RESOURCES } from '@/domain/labels'
import { DB_VERSION, type DemoDB } from './db'

const MIN = 60_000
const HOUR = 60 * MIN
const DAY = 24 * HOUR

function rng(seed: number) {
  return () => {
    seed |= 0; seed = (seed + 0x6d2b79f5) | 0
    let t = Math.imul(seed ^ (seed >>> 15), 1 | seed)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

export function buildSeed(nowMs = Date.now()): DemoDB {
  const rand = rng(20261215)
  const pick = <T,>(xs: T[]) => xs[Math.floor(rand() * xs.length)]
  const between = (a: number, b: number) => a + rand() * (b - a)
  const iso = (ms: number) => new Date(ms).toISOString()
  const ago = (ms: number) => iso(nowMs - ms)

  const NKR = 'county_nakuru'
  const BRG = 'county_baringo'

  const counties = [
    { id: NKR, name: 'Nakuru', subCounties: ['Nakuru East', 'Nakuru West', 'Naivasha', 'Gilgil', 'Molo', 'Njoro', 'Rongai', 'Bahati', 'Subukia', 'Kuresoi South', 'Kuresoi North'] },
    { id: BRG, name: 'Baringo', subCounties: ['Baringo Central', 'Eldama Ravine', 'Mogotio'] },
  ]

  // ---------------------------------------------------------------- facilities
  const allVerified = (keys: CapabilityKey[], by: string, at: string): FacilityCapability[] =>
    CAPABILITIES.map(key => keys.includes(key)
      ? { key, declared: true, verification: 'verified' as const, verifiedAt: at, verifiedBy: by, notes: 'Confirmed during county facility assessment (synthetic).' }
      : { key, declared: false, verification: 'unverified' as const })

  const recv = (cats: EmergencyCategory[]): ReferralParticipation => ({ canInitiate: true, canReceive: true, canReceiveMaternal: true, receivableCategories: cats })
  const initOnly: ReferralParticipation = { canInitiate: true, canReceive: false, canReceiveMaternal: false, receivableCategories: [] }
  const full: CapabilityKey[] = [...CAPABILITIES]
  const verifiedAt = ago(120 * DAY)

  type FSpec = [id: string, name: string, code: string, level: FacilityLevel, own: FacilityOwnership, county: string, sub: string, ward: string, caps: CapabilityKey[], part: ReferralParticipation, status: Facility['adminStatus'], gps?: [number, number]]
  const specs: FSpec[] = [
    ['fac_lakeview', 'Lakeview County Referral Hospital', 'DEMO-15001', 5, 'public', NKR, 'Nakuru East', 'Biashara', full, recv(CATEGORIES), 'active', [-0.2836, 36.0702]],
    ['fac_menengai', 'Menengai Sub-County Hospital', 'DEMO-14002', 4, 'public', NKR, 'Nakuru West', 'Kaptembwo', ['bemonc', 'cemonc', 'blood_transfusion', 'operating_theatre', 'anaesthesia', 'obstetric_services', 'laboratory', 'maternity_services', 'neonatal_care'], recv(['postpartum_haemorrhage', 'antepartum_haemorrhage', 'severe_preeclampsia_eclampsia', 'obstructed_prolonged_labour', 'maternal_sepsis', 'ruptured_ectopic', 'neonatal_emergency']), 'active', [-0.3031, 36.0548]],
    ['fac_naivasha', 'Naivasha Riverside Hospital', 'DEMO-14003', 4, 'private', NKR, 'Naivasha', 'Lakeview', ['bemonc', 'cemonc', 'blood_transfusion', 'operating_theatre', 'anaesthesia', 'obstetric_services', 'laboratory', 'maternity_services'], recv(['postpartum_haemorrhage', 'antepartum_haemorrhage', 'severe_preeclampsia_eclampsia', 'obstructed_prolonged_labour', 'maternal_sepsis', 'ruptured_ectopic']), 'active', [-0.7167, 36.4333]],
    ['fac_stagnes', 'St. Agnes Mission Hospital', 'DEMO-14004', 4, 'faith_based', NKR, 'Molo', 'Molo', ['bemonc', 'cemonc', 'operating_theatre', 'anaesthesia', 'obstetric_services', 'laboratory', 'maternity_services'], recv(['severe_preeclampsia_eclampsia', 'obstructed_prolonged_labour', 'maternal_sepsis']), 'active'],
    ['fac_gilgil', 'Gilgil Sub-County Hospital', 'DEMO-14005', 4, 'public', NKR, 'Gilgil', 'Gilgil', ['bemonc', 'cemonc', 'blood_transfusion', 'operating_theatre', 'anaesthesia', 'obstetric_services', 'laboratory', 'maternity_services'], recv(['postpartum_haemorrhage', 'antepartum_haemorrhage', 'severe_preeclampsia_eclampsia', 'obstructed_prolonged_labour', 'maternal_sepsis']), 'active', [-0.4989, 36.3231]],
    ['fac_njoro', 'Njoro Health Centre', 'DEMO-13006', 3, 'public', NKR, 'Njoro', 'Njoro', ['bemonc', 'maternity_services', 'laboratory'], initOnly, 'active'],
    ['fac_rongai', 'Rongai Health Centre', 'DEMO-13007', 3, 'public', NKR, 'Rongai', 'Solai', ['bemonc', 'maternity_services'], initOnly, 'active'],
    ['fac_bahati', 'Bahati Dispensary', 'DEMO-12008', 2, 'public', NKR, 'Bahati', 'Bahati', ['maternity_services'], initOnly, 'active'],
    ['fac_subukia', 'Subukia Health Centre', 'DEMO-13009', 3, 'faith_based', NKR, 'Subukia', 'Subukia', ['bemonc', 'maternity_services'], initOnly, 'active'],
    ['fac_elburgon', 'Elburgon Nursing Home', 'DEMO-13010', 3, 'private', NKR, 'Molo', 'Elburgon', ['bemonc', 'maternity_services'], initOnly, 'suspended'],
    ['fac_kabarnet', 'Kabarnet Lakeside Hospital', 'DEMO-24011', 4, 'public', BRG, 'Baringo Central', 'Kabarnet', ['bemonc', 'cemonc', 'blood_transfusion', 'operating_theatre', 'anaesthesia', 'obstetric_services', 'maternity_services'], recv(['postpartum_haemorrhage', 'obstructed_prolonged_labour']), 'active'],
  ]

  const facilities: Facility[] = specs.map(([id, name, code, level, own, county, sub, ward, caps, part, status, gps], i) => {
    const slug = name.toLowerCase().replace(/[^a-z]+/g, '')
    return {
      id, name, registrationCode: code, level, ownership: own, countyId: county, subCounty: sub, ward,
      address: `${ward} Road, ${sub} (synthetic address)`,
      gps: gps ? { lat: gps[0], lng: gps[1] } : undefined,
      phone: `+254 700 ${String(100 + i).padStart(3, '0')} ${String(200 + i * 7).padStart(3, '0')}`,
      email: `info@${slug.slice(0, 14)}.demo.ke`,
      contacts: [
        { id: `${id}_c1`, role: 'medical_superintendent', name: `Dr. ${pick(['Kamau', 'Achieng', 'Kiprono', 'Wairimu', 'Mutua', 'Nyambura'])} (synthetic)`, phone: `+254 711 ${100 + i}0${i}`, email: `ms@${slug.slice(0, 14)}.demo.ke` },
        { id: `${id}_c2`, role: 'maternity_in_charge', name: `${pick(['Nurse Jeptoo', 'Nurse Atieno', 'Nurse Muthoni', 'Nurse Chepkoech'])} (synthetic)`, phone: `+254 722 ${200 + i}1${i}` },
        ...(part.canReceive ? [{ id: `${id}_c3`, role: 'referral_coordinator' as const, name: `${pick(['Brian Kiptoo', 'Faith Njeri', 'Moses Ouma', 'Ruth Wambui'])} (synthetic)`, phone: `+254 733 ${300 + i}2${i}` }] : []),
      ],
      capabilities: allVerified(caps, 'usr_peter', verifiedAt),
      participation: part,
      adminStatus: status,
      applicationId: `app_seed_${id}`,
      createdAt: ago(200 * DAY),
      updatedAt: ago(30 * DAY),
    }
  })
  // A declared-but-not-yet-verified capability, to show the distinction.
  facilities.find(f => f.id === 'fac_stagnes')!.capabilities.find(c => c.key === 'blood_transfusion')!
    .declared = true
  const gilCrit = facilities.find(f => f.id === 'fac_gilgil')!.capabilities.find(c => c.key === 'critical_care')!
  Object.assign(gilCrit, { declared: true, verification: 'reverification_requested', notes: 'HDU reported closed for renovation; re-verify before matching.' })

  // ---------------------------------------------------------------- users
  const u = (id: string, fullName: string, designation: string, role: User['role'], countyId: string, facilityId?: string, status: User['status'] = 'active'): User => ({
    id, fullName, designation, role, countyId, facilityId, status,
    email: `${id.replace('usr_', '')}@demo.tibaready.ke`, phone: '+254 7xx xxx xxx',
    lastLoginAt: status === 'active' ? ago(between(1, 72) * HOUR) : undefined, createdAt: ago(180 * DAY),
  })
  const users: User[] = [
    u('usr_amina', 'Amina Wanjiru', 'Senior Nursing Officer', 'county_referral_coordinator', NKR),
    u('usr_kevin', 'Kevin Odhiambo', 'Clinical Officer', 'county_referral_coordinator', NKR),
    u('usr_peter', 'Dr. Peter Otieno', 'County Director of Health', 'county_health_administrator', NKR),
    u('usr_grace', 'Grace Chebet', 'Reproductive Health Coordinator', 'county_mnh_coordinator', NKR),
    u('usr_james', 'James Mwangi', 'Health Information Systems Officer', 'system_administrator', NKR),
    u('usr_baringo', 'Daniel Kiprotich', 'Referral Coordinator', 'county_referral_coordinator', BRG),
    // facility personnel (Android users)
    u('usr_nurse_njoro', 'Nurse Mercy Akinyi', 'Registered Midwife', 'nurse', NKR, 'fac_njoro'),
    u('usr_co_rongai', 'Samuel Langat', 'Clinical Officer', 'clinical_officer', NKR, 'fac_rongai'),
    u('usr_nurse_bahati', 'Nurse Lilian Wafula', 'Enrolled Nurse', 'nurse', NKR, 'fac_bahati'),
    u('usr_nurse_subukia', 'Nurse Esther Kendi', 'Registered Midwife', 'nurse', NKR, 'fac_subukia'),
    u('usr_obs_lakeview', 'Dr. Halima Abdi', 'Consultant Obstetrician', 'on_call_obstetrician', NKR, 'fac_lakeview'),
    u('usr_frc_lakeview', 'Brian Kiptoo', 'Referral Desk Officer', 'facility_referral_coordinator', NKR, 'fac_lakeview'),
    u('usr_doc_menengai', 'Dr. John Mutai', 'Medical Officer', 'doctor', NKR, 'fac_menengai'),
    u('usr_mic_naivasha', 'Joyce Wangari', 'Maternity In-charge', 'maternity_in_charge', NKR, 'fac_naivasha'),
    u('usr_doc_stagnes', 'Dr. Paul Mwenda', 'Medical Officer', 'doctor', NKR, 'fac_stagnes'),
    u('usr_mic_gilgil', 'Rose Nduta', 'Maternity In-charge', 'maternity_in_charge', NKR, 'fac_gilgil'),
    u('usr_nurse_elburgon', 'Nurse Ann Moraa', 'Registered Nurse', 'nurse', NKR, 'fac_elburgon', 'suspended'),
    u('usr_invited', 'Dr. Felix Barasa', 'Medical Officer', 'doctor', NKR, 'fac_menengai', 'invited'),
  ]
  const staffOf = (fid: string) => users.find(x => x.facilityId === fid && x.status === 'active')?.id ?? 'usr_system'

  // ---------------------------------------------------------------- readiness
  const readiness: ReadinessRecord[] = []
  const readinessHistory: ReadinessRecord[] = []
  const receivers = facilities.filter(f => f.participation.canReceive && f.countyId === NKR)
  const current: Record<string, Partial<Record<ResourceKey, [ReadinessStatus, number]>>> = {
    fac_lakeview: { blood: ['limited', 2 * HOUR], theatre: ['available', 1 * HOUR], anaesthesia: ['available', 1 * HOUR], obstetric_staff: ['available', 1 * HOUR], maternity_beds: ['limited', 3 * HOUR], critical_care: ['available', 2 * HOUR], neonatal_support: ['available', 2 * HOUR] },
    fac_menengai: { blood: ['available', 40 * MIN], theatre: ['available', 40 * MIN], anaesthesia: ['available', 40 * MIN], obstetric_staff: ['available', 40 * MIN], maternity_beds: ['available', 40 * MIN], critical_care: ['unavailable', 40 * MIN], neonatal_support: ['limited', 40 * MIN] },
    fac_naivasha: { blood: ['available', 3 * HOUR], theatre: ['available', 3 * HOUR], anaesthesia: ['limited', 3 * HOUR], obstetric_staff: ['available', 3 * HOUR], maternity_beds: ['unavailable', 3 * HOUR], critical_care: ['unavailable', 3 * HOUR], neonatal_support: ['limited', 3 * HOUR] },
    fac_stagnes: { blood: ['unavailable', 5 * HOUR], theatre: ['available', 5 * HOUR], anaesthesia: ['available', 5 * HOUR], obstetric_staff: ['limited', 5 * HOUR], maternity_beds: ['available', 5 * HOUR], critical_care: ['unavailable', 5 * HOUR], neonatal_support: ['unavailable', 5 * HOUR] },
    fac_gilgil: { blood: ['available', 31 * HOUR], theatre: ['available', 31 * HOUR], anaesthesia: ['available', 31 * HOUR], obstetric_staff: ['available', 31 * HOUR], maternity_beds: ['available', 31 * HOUR], critical_care: ['unavailable', 52 * HOUR], neonatal_support: ['limited', 31 * HOUR] },
    fac_kabarnet: { blood: ['available', 2 * HOUR], theatre: ['available', 2 * HOUR], obstetric_staff: ['available', 2 * HOUR] },
  }
  const states: ReadinessStatus[] = ['available', 'available', 'available', 'limited', 'unavailable']
  for (const f of [...receivers, facilities.find(f => f.id === 'fac_kabarnet')!]) {
    for (const resource of RESOURCES) {
      const cur = current[f.id]?.[resource]
      if (!cur) continue
      // history: a change every ~1–2 days over the last 30 days, ending at the current record
      let t = nowMs - 30 * DAY
      while (t < nowMs - cur[1] - 6 * HOUR) {
        readinessHistory.push({ id: `rh_${f.id}_${resource}_${t}`, facilityId: f.id, resource, status: pick(states), updatedAt: iso(t), updatedBy: staffOf(f.id) })
        t += between(14, 50) * HOUR
      }
      const rec: ReadinessRecord = { id: `rd_${f.id}_${resource}`, facilityId: f.id, resource, status: cur[0], updatedAt: ago(cur[1]), updatedBy: staffOf(f.id) }
      readiness.push(rec)
      readinessHistory.push({ ...rec, id: `rh_${f.id}_${resource}_now` })
    }
  }

  // ---------------------------------------------------------------- historical referrals
  const referrals: Referral[] = []
  const events: ReferralEvent[] = []
  const decisions: ReferralDecision[] = []
  const escalations: Escalation[] = []
  const notes: DemoDB['notes'] = []
  const initiators = facilities.filter(f => f.countyId === NKR && f.participation.canInitiate && f.adminStatus === 'active' && f.level <= 3)
  let refSeq = 0, escSeq = 0
  const catWeights: [EmergencyCategory, number][] = [
    ['postpartum_haemorrhage', 30], ['severe_preeclampsia_eclampsia', 22], ['obstructed_prolonged_labour', 18],
    ['antepartum_haemorrhage', 10], ['maternal_sepsis', 9], ['neonatal_emergency', 7], ['ruptured_ectopic', 4],
  ]
  const pickCat = () => { let x = rand() * 100; for (const [c, w] of catWeights) { if ((x -= w) < 0) return c } return 'postpartum_haemorrhage' as EmergencyCategory }
  const declineFor = (cat: EmergencyCategory): DeclineReason => {
    const res = CATEGORY_PROTOCOL[cat].resources
    const opts: DeclineReason[] = ['maternity_capacity', 'specialist_unavailable', 'other']
    if (res.includes('blood')) opts.push('blood_unavailable', 'blood_unavailable')
    if (res.includes('theatre')) opts.push('theatre_unavailable')
    opts.push('service_unavailable')
    return pick(opts)
  }
  const ev = (referralId: string, type: ReferralEvent['type'], at: number, actorUserId?: string, actorFacilityId?: string, notesText?: string) =>
    events.push({ id: `ev_${referralId}_${events.length}`, referralId, type, at: iso(at), actorUserId, actorFacilityId, notes: notesText })

  const makeReferral = (submitted: number, cat: EmergencyCategory, from: Facility, opts: Partial<Referral> = {}): Referral => {
    refSeq++
    const id = `ref_${String(refSeq).padStart(4, '0')}`
    const r: Referral = {
      id, reference: `TR-${String(refSeq).padStart(5, '0')}`, patientRef: `PT-${(7300 + refSeq * 37) % 99991}`,
      category: cat, referringFacilityId: from.id, requiredResources: CATEGORY_PROTOCOL[cat].resources,
      status: 'submitted', clinical: clinicalFor(cat, submitted), coordinationStatus: 'none',
      createdBy: staffOf(from.id), createdAt: iso(submitted - between(2, 6) * MIN), submittedAt: iso(submitted), updatedAt: iso(submitted),
      ...opts,
    }
    referrals.push(r)
    ev(id, 'created', new Date(r.createdAt).getTime(), r.createdBy, from.id)
    ev(id, 'submitted', submitted, r.createdBy, from.id)
    return r
  }

  const decide = (r: Referral, f: Facility, decision: 'accepted' | 'declined', at: number, reason?: DeclineReason) => {
    ev(r.id, 'reviewed', at - between(1, 3) * MIN, staffOf(f.id), f.id)
    const snap: ReferralDecision['readinessSnapshot'] = {}
    for (const res of r.requiredResources) snap[res] = decision === 'accepted' ? pick(['available', 'available', 'limited']) : (reason === 'blood_unavailable' && res === 'blood') || (reason === 'theatre_unavailable' && res === 'theatre') ? 'unavailable' : pick(['available', 'limited'])
    decisions.push({ id: `dec_${r.id}_${decisions.length}`, referralId: r.id, facilityId: f.id, decision, reason, decidedBy: staffOf(f.id), at: iso(at), readinessSnapshot: snap })
    ev(r.id, decision, at, staffOf(f.id), f.id, reason ? `Reason: ${reason.replace(/_/g, ' ')}` : undefined)
    r.firstResponseAt ??= iso(at)
    r.updatedAt = iso(at)
    if (decision === 'accepted') { r.acceptedAt = iso(at); r.status = 'accepted'; r.receivingFacilityId = f.id } else { r.status = 'declined'; r.receivingFacilityId = f.id }
  }
  const notify = (r: Referral, f: Facility, at: number) => { r.receivingFacilityId = f.id; r.status = 'awaiting_response'; r.updatedAt = iso(at); ev(r.id, 'facility_notified', at, undefined, f.id) }
  const receiversFor = (cat: EmergencyCategory) => receivers.filter(f => f.adminStatus === 'active' && f.participation.receivableCategories.includes(cat))

  for (let i = 0; i < 210; i++) {
    const submitted = nowMs - between(1.2 * DAY, 90 * DAY)
    const cat = pickCat()
    const from = pick(initiators)
    const r = makeReferral(submitted, cat, from)
    let t = submitted + between(1, 4) * MIN
    const cands = [...receiversFor(cat)].sort(() => rand() - 0.5)
    const nDeclines = rand() < 0.62 ? 0 : rand() < 0.75 ? 1 : 2
    let accepted: Facility | undefined
    for (let k = 0; k < cands.length; k++) {
      const f = cands[k]
      notify(r, f, t)
      t += between(3, rand() < 0.15 ? 55 : 22) * MIN
      if (k < nDeclines) { decide(r, f, 'declined', t, declineFor(cat)); t += between(2, 8) * MIN; continue }
      decide(r, f, 'accepted', t); accepted = f; break
    }
    if (nDeclines >= 2 || !accepted) {
      escSeq++
      const e: Escalation = {
        id: `esc_${String(escSeq).padStart(4, '0')}`, reference: `ESC-${String(escSeq).padStart(4, '0')}`, referralId: r.id,
        reason: accepted ? 'multiple_declines' : 'no_eligible_facility', raisedBy: 'system', status: 'resolved',
        assignedCoordinatorId: pick(['usr_amina', 'usr_kevin']), resolution: accepted ? 'receiving_facility_confirmed' : 'escalated_to_management',
        resolutionNote: accepted ? 'Receiving facility confirmed via normal acceptance workflow.' : 'Escalated to County Director for out-of-county coordination.',
        createdAt: iso(t - 10 * MIN), resolvedAt: iso(t + 5 * MIN), updatedAt: iso(t + 5 * MIN),
      }
      escalations.push(e)
      ev(r.id, 'escalated', t - 10 * MIN, undefined, undefined, 'Automatically escalated by referral rules')
      ev(r.id, 'coordinator_assigned', t - 8 * MIN, e.assignedCoordinatorId)
      ev(r.id, 'escalation_resolved', t + 5 * MIN, e.assignedCoordinatorId, undefined, e.resolutionNote)
      if (!accepted) { r.status = 'escalated'; r.updatedAt = iso(t + 5 * MIN); continue }
    }
    if (!accepted) continue
    t += between(10, 30) * MIN; r.transferredAt = iso(t); ev(r.id, 'transferred', t, r.createdBy, from.id)
    t += between(25, 120) * MIN; r.arrivedAt = iso(t); ev(r.id, 'arrived', t, staffOf(accepted.id), accepted.id)
    if (rand() < 0.94) { t += between(2, 20) * HOUR; r.completedAt = iso(t); r.status = 'completed'; ev(r.id, 'completed', t, staffOf(accepted.id), accepted.id) } else r.status = 'arrived'
    r.updatedAt = iso(t)
  }

  // ---------------------------------------------------------------- live, scripted referrals
  const F = (id: string) => facilities.find(f => f.id === id)!

  // 1. PPH awaiting response beyond threshold
  {
    const r = makeReferral(nowMs - 26 * MIN, 'postpartum_haemorrhage', F('fac_njoro'))
    notify(r, F('fac_menengai'), nowMs - 24 * MIN)
  }
  // 2. Pre-eclampsia declined by two facilities → system escalation (open)
  {
    const r = makeReferral(nowMs - 70 * MIN, 'severe_preeclampsia_eclampsia', F('fac_rongai'))
    notify(r, F('fac_naivasha'), nowMs - 68 * MIN)
    decide(r, F('fac_naivasha'), 'declined', nowMs - 55 * MIN, 'maternity_capacity')
    notify(r, F('fac_stagnes'), nowMs - 50 * MIN)
    decide(r, F('fac_stagnes'), 'declined', nowMs - 38 * MIN, 'specialist_unavailable')
    escSeq++
    escalations.push({ id: `esc_${String(escSeq).padStart(4, '0')}`, reference: `ESC-${String(escSeq).padStart(4, '0')}`, referralId: r.id, reason: 'multiple_declines', raisedBy: 'system', status: 'open', createdAt: ago(37 * MIN), updatedAt: ago(37 * MIN) })
    r.status = 'escalated'; r.updatedAt = ago(37 * MIN)
    ev(r.id, 'escalated', nowMs - 37 * MIN, undefined, undefined, 'Automatically escalated: declined by 2 facilities')
  }
  // 3. Obstructed labour accepted, in transit
  {
    const r = makeReferral(nowMs - 95 * MIN, 'obstructed_prolonged_labour', F('fac_subukia'))
    notify(r, F('fac_lakeview'), nowMs - 93 * MIN)
    decide(r, F('fac_lakeview'), 'accepted', nowMs - 84 * MIN)
    r.transferredAt = ago(70 * MIN); ev(r.id, 'transferred', nowMs - 70 * MIN, r.createdBy, r.referringFacilityId, 'Ambulance KDN-xxx dispatched (synthetic)')
    ev(r.id, 'in_transit', nowMs - 30 * MIN, r.createdBy, r.referringFacilityId, 'ETA 20 minutes')
    r.status = 'in_transit'; r.updatedAt = ago(30 * MIN)
  }
  // 4. APH accepted at Gilgil, whose readiness is stale
  {
    const r = makeReferral(nowMs - 40 * MIN, 'antepartum_haemorrhage', F('fac_bahati'))
    notify(r, F('fac_gilgil'), nowMs - 38 * MIN)
    decide(r, F('fac_gilgil'), 'accepted', nowMs - 31 * MIN)
  }
  // 5. Sepsis just submitted, awaiting
  {
    const r = makeReferral(nowMs - 4 * MIN, 'maternal_sepsis', F('fac_njoro'))
    notify(r, F('fac_lakeview'), nowMs - 3 * MIN)
  }
  // 6. Neonatal emergency, transferred
  {
    const r = makeReferral(nowMs - 2.2 * HOUR, 'neonatal_emergency', F('fac_rongai'))
    notify(r, F('fac_lakeview'), nowMs - 2.15 * HOUR)
    decide(r, F('fac_lakeview'), 'accepted', nowMs - 2 * HOUR)
    r.transferredAt = ago(1.6 * HOUR); r.status = 'transferred'; r.updatedAt = r.transferredAt
    ev(r.id, 'transferred', nowMs - 1.6 * HOUR, r.createdBy, r.referringFacilityId)
  }
  // 7. PPH escalated by referring facility, assigned, in progress
  {
    const r = makeReferral(nowMs - 55 * MIN, 'postpartum_haemorrhage', F('fac_subukia'))
    notify(r, F('fac_naivasha'), nowMs - 53 * MIN)
    decide(r, F('fac_naivasha'), 'declined', nowMs - 45 * MIN, 'blood_unavailable')
    escSeq++
    const e: Escalation = { id: `esc_${String(escSeq).padStart(4, '0')}`, reference: `ESC-${String(escSeq).padStart(4, '0')}`, referralId: r.id, reason: 'resources_unavailable', raisedBy: 'referring_facility', raisedByUserId: r.createdBy, status: 'in_progress', assignedCoordinatorId: 'usr_kevin', createdAt: ago(42 * MIN), updatedAt: ago(30 * MIN) }
    escalations.push(e)
    r.status = 'escalated'; r.assignedCoordinatorId = 'usr_kevin'; r.coordinationStatus = 'under_coordination'; r.updatedAt = ago(30 * MIN)
    ev(r.id, 'escalated', nowMs - 42 * MIN, r.createdBy, r.referringFacilityId, 'Referring facility requested county assistance: blood unavailable at first choice')
    ev(r.id, 'coordinator_assigned', nowMs - 35 * MIN, 'usr_kevin', undefined, 'Assigned to Kevin Odhiambo')
    ev(r.id, 'facility_contacted', nowMs - 30 * MIN, 'usr_kevin', 'fac_menengai', 'Called Menengai referral desk to confirm blood stock (phone)')
    notes.push({ id: 'note_seed_1', referralId: r.id, escalationId: e.id, authorId: 'usr_kevin', kind: 'contact', channel: 'phone', targetFacilityId: 'fac_menengai', text: 'Menengai referral desk reports 4 units O-neg available. Asked referring facility to send referral to Menengai via TibaReady.', at: ago(30 * MIN) })
  }
  // 8. Arrived today
  {
    const r = makeReferral(nowMs - 5 * HOUR, 'severe_preeclampsia_eclampsia', F('fac_bahati'))
    notify(r, F('fac_menengai'), nowMs - 4.95 * HOUR)
    decide(r, F('fac_menengai'), 'accepted', nowMs - 4.8 * HOUR)
    r.transferredAt = ago(4.5 * HOUR); ev(r.id, 'transferred', nowMs - 4.5 * HOUR, r.createdBy, r.referringFacilityId)
    r.arrivedAt = ago(3.6 * HOUR); ev(r.id, 'arrived', nowMs - 3.6 * HOUR, staffOf('fac_menengai'), 'fac_menengai')
    r.status = 'arrived'; r.updatedAt = r.arrivedAt
  }
  // Baringo referral (county isolation demo — never visible to Nakuru users)
  {
    const r = makeReferral(nowMs - 30 * MIN, 'postpartum_haemorrhage', F('fac_kabarnet'))
    r.status = 'submitted'
  }

  events.sort((a, b) => a.at.localeCompare(b.at))

  // ---------------------------------------------------------------- applications
  const payloadFrom = (f: Facility): ApplicationPayload => ({
    basics: { name: f.name, registrationCode: f.registrationCode, level: f.level, ownership: f.ownership, countyId: f.countyId, subCounty: f.subCounty, ward: f.ward, address: f.address, gps: f.gps, phone: f.phone, email: f.email },
    contacts: f.contacts, capabilities: f.capabilities, participation: f.participation,
  })
  let appSeq = 0
  const applications: FacilityApplication[] = facilities.map(f => {
    appSeq++
    const sub = ago(180 * DAY)
    return {
      id: `app_seed_${f.id}`, reference: `FAC-APP-${String(appSeq).padStart(4, '0')}`, source: 'county_registration', status: 'approved',
      payload: payloadFrom(f), submittedBy: 'usr_peter', submittedAt: sub, reviewedBy: 'usr_peter', reviewedAt: ago(170 * DAY), facilityId: f.id,
      history: [
        { id: `h_${f.id}_1`, at: sub, by: 'usr_peter', action: 'submitted', previousStatus: 'draft', newStatus: 'submitted' },
        { id: `h_${f.id}_2`, at: ago(170 * DAY), by: 'usr_peter', action: 'approved', previousStatus: 'under_review', newStatus: 'approved', reason: 'Initial network onboarding (synthetic).' },
      ],
      createdAt: sub, updatedAt: ago(170 * DAY),
    }
  })
  const declared = (keys: CapabilityKey[]): FacilityCapability[] => CAPABILITIES.map(key => ({ key, declared: keys.includes(key), verification: 'unverified' }))
  const newApp = (name: string, code: string, level: FacilityLevel, own: FacilityOwnership, sub: string, ward: string, caps: CapabilityKey[], part: ReferralParticipation, status: FacilityApplication['status'], daysAgo: number, source: FacilityApplication['source'], extra: Partial<FacilityApplication> = {}): FacilityApplication => {
    appSeq++
    const id = `app_${String(appSeq).padStart(4, '0')}`
    const at = ago(daysAgo * DAY)
    const slug = name.toLowerCase().replace(/[^a-z]+/g, '').slice(0, 14)
    return {
      id, reference: `FAC-APP-${String(appSeq).padStart(4, '0')}`, source, status,
      payload: {
        basics: { name, registrationCode: code, level, ownership: own, countyId: NKR, subCounty: sub, ward, address: `${ward} Centre, ${sub} (synthetic)`, phone: `+254 790 ${appSeq}00 ${appSeq}11`, email: `admin@${slug}.demo.ke` },
        contacts: [
          { id: `${id}_c1`, role: 'medical_superintendent', name: 'Dr. Synthetic In-charge', phone: '+254 700 000 001', email: `ms@${slug}.demo.ke` },
          { id: `${id}_c2`, role: 'maternity_in_charge', name: 'Nurse Synthetic Midwife', phone: '+254 700 000 002' },
        ],
        capabilities: declared(caps), participation: part,
        supportingInfo: 'KMPDC licence copy, latest facility assessment report and staffing roster attached (synthetic placeholders).',
      },
      submittedBy: source === 'facility_onboarding' ? 'external:onboarding-portal' : 'usr_peter', submittedAt: at,
      history: [{ id: `${id}_h1`, at, by: source === 'facility_onboarding' ? 'external:onboarding-portal' : 'usr_peter', action: 'submitted', previousStatus: 'draft', newStatus: 'submitted' }],
      createdAt: at, updatedAt: at, ...extra,
    }
  }
  applications.push(
    newApp('Mau Narok Health Centre', 'DEMO-13012', 3, 'public', 'Kuresoi South', 'Mau Narok', ['bemonc', 'maternity_services', 'laboratory'], initOnly, 'submitted', 1, 'facility_onboarding'),
    newApp('Kuresoi Maternity & Nursing Home', 'DEMO-14013', 4, 'private', 'Kuresoi North', 'Kamara', ['bemonc', 'cemonc', 'operating_theatre', 'anaesthesia', 'obstetric_services', 'maternity_services', 'blood_transfusion'], recv(['obstructed_prolonged_labour', 'severe_preeclampsia_eclampsia', 'postpartum_haemorrhage']), 'under_review', 4, 'facility_onboarding'),
  )
  const info = newApp('Salgaa Medical Clinic', 'DEMO-12014', 2, 'private', 'Rongai', 'Salgaa', ['maternity_services'], initOnly, 'info_required', 9, 'facility_onboarding')
  info.history.push({ id: 'h_info', at: ago(7 * DAY), by: 'usr_peter', action: 'info_requested', previousStatus: 'under_review', newStatus: 'info_required', reason: 'Please provide current KMPDC licence and confirm 24-hour maternity cover.' })
  info.reviewNotes = 'Licence copy illegible.'; info.reviewedBy = 'usr_peter'; info.reviewedAt = ago(7 * DAY)
  const rej = newApp('Lanet Quick Care Clinic', 'DEMO-12015', 2, 'private', 'Nakuru East', 'Lanet', ['maternity_services', 'cemonc'], recv(['postpartum_haemorrhage']), 'rejected', 40, 'facility_onboarding')
  rej.history.push({ id: 'h_rej', at: ago(35 * DAY), by: 'usr_peter', action: 'rejected', previousStatus: 'under_review', newStatus: 'rejected', reason: 'Declared CEmONC capability could not be verified on site; facility may reapply after assessment.' })
  rej.reviewedBy = 'usr_peter'; rej.reviewedAt = ago(35 * DAY)
  applications.push(info, rej)

  // ---------------------------------------------------------------- notifications
  const notifications: DemoDB['notifications'] = [
    { id: 'n_seed_1', type: 'escalation_created', severity: 'critical', title: 'New escalation: multiple declines', body: 'A severe pre-eclampsia referral from Rongai Health Centre was declined by 2 facilities.', referralId: referrals.find(r => r.status === 'escalated' && r.referringFacilityId === 'fac_rongai')?.id, escalationId: escalations.find(e => e.status === 'open')?.id, countyId: NKR, readBy: [], at: ago(37 * MIN) },
    { id: 'n_seed_2', type: 'application_submitted', severity: 'attention', title: 'New facility application', body: 'Mau Narok Health Centre submitted an application to join the referral network.', applicationId: applications.find(a => a.payload.basics.name.startsWith('Mau Narok'))?.id, countyId: NKR, readBy: [], at: ago(1 * DAY) },
    { id: 'n_seed_3', type: 'escalation_assigned', severity: 'info', title: 'Escalation assigned', body: 'Escalation for a PPH referral from Subukia Health Centre was assigned to Kevin Odhiambo.', escalationId: escalations.find(e => e.status === 'in_progress')?.id, countyId: NKR, readBy: [], at: ago(35 * MIN) },
  ]

  return {
    version: DB_VERSION,
    seededAt: iso(nowMs),
    counties, users, facilities, applications, readiness, readinessHistory,
    referrals, events, decisions, notes, escalations, notifications,
    audit: [],
    settings: counties.map(c => ({ countyId: c.id, responseThresholdMinutes: 15, criticalResponseThresholdMinutes: 30, readinessFreshnessHours: 12, multipleDeclineThreshold: 2, updatedAt: ago(30 * DAY) })),
    notificationKeys: [],
    seq: { referral: refSeq, escalation: escSeq, application: appSeq },
  }

  function clinicalFor(cat: EmergencyCategory, at: number): ClinicalSummary {
    const T: Record<EmergencyCategory, [string, string, [string, string][], string[]]> = {
      postpartum_haemorrhage: ['Heavy vaginal bleeding 40 minutes after spontaneous vaginal delivery', 'P2+0, term delivery, no known bleeding disorder', [['Blood pressure', '86/54 mmHg'], ['Pulse', '124 bpm'], ['Estimated blood loss', '>1000 ml']], ['IV oxytocin infusion started', 'Uterine massage', 'Two large-bore IV lines, crystalloids running', 'Tranexamic acid given']],
      antepartum_haemorrhage: ['Painless vaginal bleeding at 34 weeks', 'G3P2, previous caesarean section', [['Blood pressure', '98/62 mmHg'], ['Pulse', '108 bpm'], ['Fetal heart rate', '146 bpm']], ['IV access secured, fluids started', 'Left lateral position']],
      severe_preeclampsia_eclampsia: ['Severe headache and blurred vision at 36 weeks', 'Primigravida, no prior hypertension recorded', [['Blood pressure', '168/112 mmHg'], ['Urine protein', '+++'], ['Pulse', '96 bpm']], ['Magnesium sulphate loading dose', 'Oral nifedipine given']],
      obstructed_prolonged_labour: ['Labour > 18 hours with no descent, caput and moulding', 'G1P0 at term', [['Cervical dilatation', '7 cm for 6 h'], ['Fetal heart rate', '168 bpm'], ['Maternal pulse', '110 bpm']], ['IV fluids', 'Bladder catheterised']],
      maternal_sepsis: ['Fever and foul-smelling lochia day 4 postpartum', 'Home delivery, retained products suspected', [['Temperature', '39.2 °C'], ['Pulse', '118 bpm'], ['Blood pressure', '100/64 mmHg']], ['IV antibiotics started', 'IV fluids']],
      ruptured_ectopic: ['Acute lower abdominal pain and collapse, 7 weeks amenorrhoea', 'G2P1', [['Blood pressure', '80/50 mmHg'], ['Pulse', '130 bpm'], ['Pregnancy test', 'Positive']], ['Two IV lines, fluids', 'Nil by mouth']],
      neonatal_emergency: ['Newborn with poor respiratory effort after birth', 'Term delivery, meconium-stained liquor', [['APGAR 5 min', '5'], ['SpO₂', '82%'], ['Birth weight', '2.9 kg']], ['Bag-mask ventilation', 'Kept warm, skin-to-skin']],
      other: ['Maternal emergency requiring specialist review', 'Not otherwise categorised', [['Blood pressure', '110/70 mmHg'], ['Pulse', '96 bpm']], ['IV access secured']],
    }
    const [pc, hx, obs, iv] = T[cat]
    return {
      presentingComplaint: pc, relevantHistory: hx,
      observations: obs.map(([label, value]) => ({ label, value, recordedAt: iso(at - 8 * MIN) })),
      interventions: iv,
      originalNotes: `${pc.toLowerCase()}. ${hx}. ${obs.map(o => `${o[0]} ${o[1]}`).join(', ')}. done: ${iv.join('; ').toLowerCase()}. pls receive urgently. (SYNTHETIC)`,
      aiStructuredNotes: { text: `Presenting problem: ${pc}.\nHistory: ${hx}.\nKey observations: ${obs.map(o => `${o[0]}: ${o[1]}`).join('; ')}.\nInterventions recorded: ${iv.join('; ')}.`, generatedAt: iso(at - 3 * MIN), confirmedByClinician: rand() > 0.3 },
    }
  }
}
