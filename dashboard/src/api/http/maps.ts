/**
 * Thin adapters between the Django REST API (snake_case, its own enum vocabulary) and the dashboard's types.
 * Pure functions only: no I/O, no invented data. Where Django has no equivalent value, the field is left
 * undefined rather than guessed.
 */
import { CAPABILITIES } from '@/domain/labels'
import type {
  AppNotification, ApplicationHistoryEntry, ApplicationStatus, AuditEntry, CapabilityKey, ContactRole,
  CoordinationNote, County, DeclineReason, EmergencyCategory, Escalation, EscalationReason, EscalationResolution,
  EscalationStatus, Facility, FacilityApplication, FacilityCapability, FacilityContact, FacilityLevel, Permission,
  ReadinessRecord, ReadinessStatus, Referral, ReferralDecision, ReferralDetail, ReferralEvent, ReferralEventType,
  ReferralStatus, ResourceKey, Role, Severity, User, VerificationStatus,
} from '@/api/types'
import { ROLE_PERMISSIONS } from '@/domain/permissions'

// ------------------------------------------------------------------ enum vocabularies (Django <-> dashboard)

const inv = <A extends string, B extends string>(m: Record<A, B>) =>
  Object.fromEntries(Object.entries(m).map(([k, v]) => [v, k])) as Record<B, A>
const from = <T extends string>(m: Record<string, T>, v: string): T => (m[v] ?? v) as T

export const ROLE_IN = { county_health_admin: 'county_health_administrator', system_admin: 'system_administrator' } as const
export const CATEGORY_IN = { pre_eclampsia_eclampsia: 'severe_preeclampsia_eclampsia', obstructed_labour: 'obstructed_prolonged_labour' } as const
export const CATEGORY_OUT = inv(CATEGORY_IN)
export const RESOURCE_IN = { blood_transfusion: 'blood', operating_theatre: 'theatre' } as const
export const RESOURCE_OUT = inv(RESOURCE_IN)
export const CAP_IN = { maternity: 'maternity_services' } as const
export const CAP_OUT = inv(CAP_IN)
const CONTACT_IN = { superintendent: 'medical_superintendent' } as const
export const CONTACT_OUT = inv(CONTACT_IN)
const APP_STATUS_IN = { additional_info_required: 'info_required' } as const
const VERIFY_IN = { rejected: 'not_confirmed' } as const
export const VERIFY_OUT: Partial<Record<VerificationStatus, 'verified' | 'rejected'>> = { verified: 'verified', not_confirmed: 'rejected' }
const ESC_STATUS_IN = { under_coordination: 'in_progress' } as const
const RESOLUTION_IN = {
  facility_confirmed: 'receiving_facility_confirmed', alternative_identified: 'alternative_facility_identified',
  escalated_to_county: 'escalated_to_management',
} as const
export const RESOLUTION_OUT = inv(RESOLUTION_IN) as Record<string, string>

/** Capability code (what Django's `required_resources` holds) -> the live resource that backs it, if any. */
const CAP_RESOURCE: Record<string, ResourceKey> = {
  blood_transfusion: 'blood', operating_theatre: 'theatre', anaesthesia: 'anaesthesia', obstetric_services: 'obstetric_staff',
  maternity: 'maternity_beds', critical_care: 'critical_care', neonatal_care: 'neonatal_support',
}

export const roleIn = (r: string) => from<Role>(ROLE_IN, r)
export const categoryIn = (c: string) => from<EmergencyCategory>(CATEGORY_IN, c)
export const categoryOut = (c: string) => from<string>(CATEGORY_OUT as Record<string, string>, c)
export const resourceIn = (r: string) => from<ResourceKey>(RESOURCE_IN, r)
export const resourceOut = (r: string) => from<string>(RESOURCE_OUT as Record<string, string>, r)
export const capIn = (c: string) => from<CapabilityKey>(CAP_IN, c)
export const capOut = (c: string) => from<string>(CAP_OUT as Record<string, string>, c)

// ------------------------------------------------------------------ Django payload shapes (fields we read)

type ID = string
export interface DUser { id: ID; email: string; full_name: string; designation?: string; phone?: string; role: string; county: ID | null; county_name?: string; facility: ID | null; status: string; last_login?: string | null }
export interface DContact { id?: ID; contact_role: string; full_name: string; phone?: string; email?: string }
export interface DCapability { id: ID; capability: string; declared: boolean; verification_status: string; verified_at?: string | null; verified_by?: ID | null; notes?: string }
export interface DReadinessCell { status: string; effective_status: string; last_updated: string | null; updated_by_id: ID | null }
export interface DFacility {
  id: ID; name: string; registration_code: string; level: number; facility_type: string; county: ID; sub_county: string
  ward?: string; physical_address?: string; latitude: string | null; longitude: string | null; phone?: string; email?: string
  admin_status: string; can_initiate_referrals: boolean; can_receive_referrals: boolean; can_receive_maternal_emergencies: boolean
  accepted_emergency_categories: string[]; contacts?: DContact[]; capabilities?: DCapability[]
  readiness?: Record<string, DReadinessCell>; created_at: string; updated_at: string
}
export interface DReferral {
  id: ID; reference: string; patient_reference: string; emergency_category: string; referring_facility: ID
  receiving_facility: ID | null; status: string; submitted_at: string; updated_at: string; created_at?: string
  assigned_coordinator: ID | null; is_escalated?: boolean; required_resources?: string[]; created_by?: ID
  first_response_at?: string | null; accepted_at?: string | null; transferred_at?: string | null; arrived_at?: string | null; completed_at?: string | null
  presenting_complaint?: string; relevant_history?: string; original_notes?: string; clinical_observations?: Record<string, unknown>
  interventions_documented?: string; ai_structured_notes?: Record<string, string> | null; clinician_confirmed?: boolean
  events?: DEvent[]; decisions?: DDecision[]
}
export interface DEvent { id: ID; event_type: string; responsible_user: ID | null; facility: ID | null; notes: string; created_at: string }
export interface DDecision {
  id: ID; referral: ID; receiving_facility: ID; decision: 'accepted' | 'declined'; decline_reason: string; reason_notes: string
  responsible_user: ID; responsible_user_name?: string; readiness_snapshot: Record<string, string>; created_at: string
}
export interface DNote { id: ID; referral: ID; escalation: ID | null; coordinator: ID; coordinator_name?: string; note: string; action_taken: string; created_at: string }
export interface DEscalation {
  id: ID; referral: ID; reason: string; raised_by: ID | null; raised_by_role: string | null; assigned_coordinator: ID | null
  coordinator_name?: string; status: string; resolution: string; resolution_notes: string; resolved_at: string | null; created_at: string; notes?: DNote[]
}
export interface DApplication {
  id: ID; reference: string; facility: DFacility; status: string; requested_services: string[]; supporting_information: string
  review_notes: string; reviewed_by: ID | null; reviewed_at: string | null; submitted_at: string | null
  history: { id: ID; administrator: ID; decision: string; previous_status: string; new_status: string; reason: string; created_at: string }[]
}
export interface DNotification { id: ID; notification_type: string; description: string; severity: string; referral: ID | null; facility: ID | null; is_read: boolean; created_at: string }
export interface DAudit { id: ID; entity_type: string; entity_id: string; action: string; previous_value: unknown; new_value: unknown; responsible_user: ID | null; county: ID | null; created_at: string }
export interface DReadinessHistory { id: ID; facility: ID; resource: string; status: string; updated_by: ID | null; recorded_at: string }
export interface DOverview {
  generated_at: string
  kpis: { active: number; awaiting_acceptance: number; accepted: number; in_transit: number; escalated: number; active_facilities: number }
  immediate_attention: { referral: ID; reason: string; severity: string }[]
  settings: { response_threshold_minutes: number; critical_response_threshold_minutes: number; readiness_freshness_hours: number; multiple_decline_threshold: number }
}

// ------------------------------------------------------------------ side table: capability row ids
// Verification endpoints address a capability row by id; the dashboard addresses it by key.
const capabilityIds = new Map<string, string>()
export const capabilityId = (facilityId: string, key: CapabilityKey) => capabilityIds.get(`${facilityId}:${key}`)

// ------------------------------------------------------------------ users, session

export function toUser(d: DUser, fallbackCounty = ''): User {
  return {
    id: d.id, fullName: d.full_name, email: d.email, phone: d.phone || undefined, designation: d.designation ?? '',
    role: roleIn(d.role), countyId: d.county ?? fallbackCounty, facilityId: d.facility ?? undefined,
    status: d.status as User['status'], lastLoginAt: d.last_login ?? undefined, createdAt: d.last_login ?? new Date().toISOString(),
  }
}

/** A person known only by name (from events, decisions, readiness updates). Used for display lookups, never for access. */
export function namedUser(id: string, fullName: string, countyId: string): User {
  return { id, fullName, email: '', designation: '', role: 'nurse', countyId, status: 'active', createdAt: '' }
}

export const toCounty = (id: string, name: string, subCounties: string[]): County => ({ id, name, subCounties })

/**
 * The role -> permission table in the dashboard is a reference; this trims it to what the Django API actually
 * enforces today, so the UI never offers an action the server will refuse (the server remains the authority).
 */
export function sessionPermissions(role: Role): Permission[] {
  const admin = role === 'county_health_administrator' || role === 'system_administrator'
  const base = new Set<Permission>(ROLE_PERMISSIONS[role] ?? [])
  // Not exposed to county roles by the API (clinical redaction), nor implemented server-side yet.
  for (const p of ['clinical:read', 'users:manage', 'users:manage_county_roles', 'settings:manage'] as Permission[]) base.delete(p)
  if (!admin) base.delete('users:read')           // full user list is admin-only; coordinators use the assignable list
  if (admin) base.add('escalations:manage')       // the API lets admins assign, annotate, resolve and escalate
  if (admin) base.add('referrals:coordinate')
  return [...base]
}

// ------------------------------------------------------------------ facilities

export function toFacility(d: DFacility): Facility {
  const rows = new Map((d.capabilities ?? []).map(c => [capIn(c.capability), c]))
  rows.forEach((c, key) => capabilityIds.set(`${d.id}:${key}`, c.id))
  const capabilities: FacilityCapability[] = CAPABILITIES.map(key => {
    const c = rows.get(key)
    return c
      ? { key, declared: c.declared, verification: from<VerificationStatus>(VERIFY_IN, c.verification_status), verifiedAt: c.verified_at ?? undefined, verifiedBy: c.verified_by ?? undefined, notes: c.notes || undefined }
      : { key, declared: false, verification: 'unverified' }
  })
  const contacts: FacilityContact[] = (d.contacts ?? []).filter(c => (c as { is_active?: boolean }).is_active !== false)
    .map((c, i) => ({ id: c.id ?? `${d.id}:c${i}`, role: from<ContactRole>(CONTACT_IN, c.contact_role), name: c.full_name, phone: c.phone ?? '', email: c.email || undefined }))
  const lat = d.latitude, lng = d.longitude
  return {
    id: d.id, name: d.name, registrationCode: d.registration_code, level: d.level as FacilityLevel,
    ownership: d.facility_type as Facility['ownership'], countyId: d.county, subCounty: d.sub_county, ward: d.ward ?? '',
    address: d.physical_address ?? '', gps: lat != null && lng != null ? { lat: Number(lat), lng: Number(lng) } : undefined,
    phone: d.phone ?? '', email: d.email ?? '', contacts, capabilities,
    participation: {
      canInitiate: d.can_initiate_referrals, canReceive: d.can_receive_referrals, canReceiveMaternal: d.can_receive_maternal_emergencies,
      receivableCategories: (d.accepted_emergency_categories ?? []).map(categoryIn),
    },
    adminStatus: d.admin_status as Facility['adminStatus'], createdAt: d.created_at, updatedAt: d.updated_at,
  }
}

/** Latest readiness per resource as reported by facility staff. Freshness (stale -> unknown) is applied by the UI rules. */
export function toReadiness(d: DFacility): ReadinessRecord[] {
  return Object.entries(d.readiness ?? {}).filter(([, c]) => c.last_updated).map(([resource, c]) => ({
    id: `${d.id}:${resource}`, facilityId: d.id, resource: resourceIn(resource), status: c.status as ReadinessStatus,
    updatedAt: c.last_updated!, updatedBy: c.updated_by_id ?? '',
  }))
}

export const toReadinessHistory = (d: DReadinessHistory): ReadinessRecord => ({
  id: d.id, facilityId: d.facility, resource: resourceIn(d.resource), status: d.status as ReadinessStatus,
  updatedAt: d.recorded_at, updatedBy: d.updated_by ?? '',
})

// ------------------------------------------------------------------ referrals

const REQUIRED_RESOURCES = (caps: string[] = []) => [...new Set(caps.map(c => CAP_RESOURCE[c]).filter(Boolean))]

export function toReferral(d: DReferral, times?: Partial<Referral>): Referral {
  const clinical: Referral['clinical'] = d.original_notes !== undefined || d.presenting_complaint !== undefined ? {
    presentingComplaint: d.presenting_complaint ?? '', relevantHistory: d.relevant_history ?? '',
    observations: Object.entries(d.clinical_observations ?? {}).map(([label, value]) => ({ label, value: String(value), recordedAt: d.submitted_at })),
    interventions: d.interventions_documented ? [d.interventions_documented] : [], originalNotes: d.original_notes ?? '',
    aiStructuredNotes: d.ai_structured_notes ? {
      text: ['situation', 'background', 'observations'].map(k => d.ai_structured_notes?.[k]).filter(Boolean).join('\n\n'),
      generatedAt: d.submitted_at, confirmedByClinician: !!d.clinician_confirmed,
    } : undefined,
  } : null
  return {
    id: d.id, reference: d.reference, patientRef: d.patient_reference, category: categoryIn(d.emergency_category),
    referringFacilityId: d.referring_facility, receivingFacilityId: d.receiving_facility ?? undefined,
    requiredResources: REQUIRED_RESOURCES(d.required_resources), status: d.status as ReferralStatus, clinical,
    assignedCoordinatorId: d.assigned_coordinator ?? undefined,
    coordinationStatus: d.is_escalated && d.assigned_coordinator ? 'under_coordination' : 'none',
    createdBy: d.created_by ?? '', createdAt: d.created_at ?? d.submitted_at, submittedAt: d.submitted_at,
    firstResponseAt: d.first_response_at ?? undefined, acceptedAt: d.accepted_at ?? undefined,
    transferredAt: d.transferred_at ?? undefined, arrivedAt: d.arrived_at ?? undefined, completedAt: d.completed_at ?? undefined,
    updatedAt: d.updated_at, ...times,
  }
}

export const toDecision = (d: DDecision): ReferralDecision => ({
  id: d.id, referralId: d.referral, facilityId: d.receiving_facility, decision: d.decision,
  reason: (d.decline_reason || undefined) as DeclineReason | undefined, reasonNote: d.reason_notes || undefined,
  decidedBy: d.responsible_user, at: d.created_at,
  readinessSnapshot: Object.fromEntries(Object.entries(d.readiness_snapshot ?? {}).map(([k, v]) => [resourceIn(k), v as ReadinessStatus])),
})

function eventType(e: DEvent): ReferralEventType {
  if (e.event_type !== 'coordination') return e.event_type as ReferralEventType
  if (/^Escalation assigned/i.test(e.notes)) return 'coordinator_assigned'
  if (/^Escalation resolved/i.test(e.notes)) return 'escalation_resolved'
  return 'note_added'
}

export const toEvent = (referralId: string, e: DEvent): ReferralEvent => ({
  id: e.id, referralId, type: eventType(e), at: e.created_at, actorUserId: e.responsible_user ?? undefined,
  actorFacilityId: e.facility ?? undefined, notes: e.notes || undefined,
})

export function toEscalation(d: DEscalation): Escalation {
  return {
    id: d.id, reference: `ESC-${d.id.slice(0, 8).toUpperCase()}`, referralId: d.referral, reason: d.reason as EscalationReason,
    raisedBy: d.raised_by == null ? 'system' : d.raised_by_role && /^(county_|system_)/.test(d.raised_by_role) ? 'county' : 'referring_facility',
    raisedByUserId: d.raised_by ?? undefined, status: from<EscalationStatus>(ESC_STATUS_IN, d.status),
    assignedCoordinatorId: d.assigned_coordinator ?? undefined,
    resolution: d.resolution ? from<EscalationResolution>(RESOLUTION_IN, d.resolution) : undefined,
    resolutionNote: d.resolution_notes || undefined, createdAt: d.created_at, resolvedAt: d.resolved_at ?? undefined,
    updatedAt: d.resolved_at ?? d.created_at,
  }
}

export const toNote = (n: DNote): CoordinationNote => ({
  id: n.id, referralId: n.referral, escalationId: n.escalation ?? undefined, authorId: n.coordinator,
  kind: n.action_taken ? 'action' : 'note', text: n.action_taken ? `${n.action_taken}: ${n.note}` : n.note, at: n.created_at,
})

/** Lifecycle timestamps for the detail view, derived from the recorded events and decisions. */
function lifecycle(events: DEvent[], decisions: DDecision[]): Partial<Referral> {
  const first = (t: string) => events.find(e => e.event_type === t)?.created_at
  const firstDecision = [...decisions].sort((a, b) => a.created_at.localeCompare(b.created_at))[0]?.created_at
  return { firstResponseAt: firstDecision, acceptedAt: first('accepted'), transferredAt: first('transferred'), arrivedAt: first('arrived'), completedAt: first('completed') }
}

export function toReferralDetail(d: DReferral, escalations: DEscalation[]): ReferralDetail {
  const events = d.events ?? [], decisions = d.decisions ?? []
  const mine = escalations.filter(e => e.referral === d.id)
  return {
    referral: toReferral(d, lifecycle(events, decisions)),
    events: events.map(e => toEvent(d.id, e)),
    decisions: decisions.map(x => toDecision({ ...x, referral: x.referral ?? d.id })),
    notes: mine.flatMap(e => (e.notes ?? []).map(toNote)).sort((a, b) => a.at.localeCompare(b.at)),
    escalations: mine.map(toEscalation),
  }
}

// ------------------------------------------------------------------ applications

const ACTION_IN: Record<string, ApplicationHistoryEntry['action']> = {
  submit: 'submitted', under_review: 'review_started', approved: 'approved', rejected: 'rejected', additional_info_required: 'info_requested',
}

export function toApplication(d: DApplication): FacilityApplication {
  const facility = toFacility(d.facility)
  const { id: _id, contacts, capabilities, participation, createdAt: _c, updatedAt: _u, adminStatus: _s, ...basics } = facility
  void _id; void _c; void _u; void _s
  const history: ApplicationHistoryEntry[] = d.history.map(h => ({
    id: h.id, at: h.created_at, by: h.administrator, action: ACTION_IN[h.decision] ?? 'note',
    previousStatus: from<ApplicationStatus>(APP_STATUS_IN, h.previous_status), newStatus: from<ApplicationStatus>(APP_STATUS_IN, h.new_status),
    reason: h.reason || undefined,
  }))
  return {
    id: d.id, reference: d.reference, source: 'county_registration', status: from<ApplicationStatus>(APP_STATUS_IN, d.status),
    payload: { basics, contacts, capabilities, participation, supportingInfo: d.supporting_information || undefined },
    submittedBy: history[0]?.by ?? '', submittedAt: d.submitted_at ?? undefined, reviewNotes: d.review_notes || undefined,
    reviewedBy: d.reviewed_by ?? undefined, reviewedAt: d.reviewed_at ?? undefined, facilityId: d.facility.id, history,
    createdAt: d.submitted_at ?? d.facility.created_at, updatedAt: d.reviewed_at ?? d.submitted_at ?? d.facility.updated_at,
  }
}

// ------------------------------------------------------------------ notifications, audit

const NOTIFICATION_TITLE: Record<string, string> = {
  escalation_created: 'New escalated referral', multiple_declines: 'Multiple facilities declined',
  response_overdue: 'Referral awaiting response', readiness_stale: 'Facility readiness is stale',
  no_eligible_facility: 'No eligible receiving facility', escalation_assigned: 'Escalation assigned',
  escalation_resolved: 'Escalation resolved', application_submitted: 'New facility application',
  application_review_needed: 'Application needs review', application_decided: 'Facility application decided',
  facility_status_changed: 'Facility status changed',
}

export function toNotification(d: DNotification, userId: string, countyId: string): AppNotification {
  let type = d.notification_type
  if (type === 'application_review_needed') type = 'application_needs_review'
  if (type === 'application_decided') type = /reject/i.test(d.description) ? 'facility_rejected' : 'facility_approved'
  return {
    id: d.id, type: type as AppNotification['type'], severity: d.severity as Severity,
    title: NOTIFICATION_TITLE[d.notification_type] ?? d.notification_type.replace(/_/g, ' '), body: d.description,
    referralId: d.referral ?? undefined, facilityId: d.facility ?? undefined, countyId, readBy: d.is_read ? [userId] : [], at: d.created_at,
  }
}

const ENTITY_IN: Record<string, AuditEntry['entityType']> = {
  facility: 'facility', facility_capability: 'facility', facility_application: 'application', referral: 'referral',
  escalation: 'escalation', referral_export: 'session', analytics: 'session',
}
export const ENTITY_OUT: Partial<Record<AuditEntry['entityType'], string>> = {
  facility: 'facility', application: 'facility_application', referral: 'referral', escalation: 'escalation',
}

export function toAudit(d: DAudit): AuditEntry {
  const nv = (d.new_value ?? {}) as { reason?: string; facility?: string }
  return {
    id: d.id, entityType: ENTITY_IN[d.entity_type] ?? 'session',
    entityId: d.entity_type === 'facility_capability' && nv.facility ? nv.facility : d.entity_id,
    action: d.action, previousValue: d.previous_value ?? undefined, newValue: d.new_value ?? undefined,
    reason: typeof nv.reason === 'string' ? nv.reason : undefined, userId: d.responsible_user ?? '', countyId: d.county ?? '', at: d.created_at,
  }
}
