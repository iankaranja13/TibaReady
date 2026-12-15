/**
 * TibaReady shared domain model.
 *
 * These types are the integration contract between the County Dashboard, the Android
 * application and the backend. Enum string values are the wire values (snake_case) and
 * must stay identical across all three clients. See docs/BACKEND_CONTRACT.md.
 */

export type ID = string
export type ISODate = string

// ---------------------------------------------------------------- Users & roles

export type CountyRole =
  | 'county_referral_coordinator'
  | 'county_health_administrator'
  | 'county_mnh_coordinator'
  | 'system_administrator'

export type FacilityRole =
  | 'nurse'
  | 'clinical_officer'
  | 'doctor'
  | 'on_call_obstetrician'
  | 'maternity_in_charge'
  | 'facility_referral_coordinator'

export type Role = CountyRole | FacilityRole

export type AccountStatus = 'invited' | 'active' | 'suspended' | 'deactivated'

export interface County {
  id: ID
  name: string
  subCounties: string[]
}

export interface User {
  id: ID
  fullName: string
  email: string
  phone?: string
  designation: string
  role: Role
  countyId: ID
  facilityId?: ID
  status: AccountStatus
  lastLoginAt?: ISODate
  createdAt: ISODate
}

export interface Session {
  token: string
  user: User
  county: County
  permissions: Permission[]
  expiresAt: ISODate
}

export type Permission =
  | 'referrals:read'
  | 'clinical:read'
  | 'referrals:coordinate'
  | 'escalations:manage'
  | 'facilities:read'
  | 'facilities:register'
  | 'applications:review'
  | 'facilities:edit'
  | 'facilities:status'
  | 'readiness:read'
  | 'analytics:read'
  | 'reports:export'
  | 'users:read'
  | 'users:manage'
  | 'users:manage_county_roles'
  | 'settings:manage'
  | 'audit:read'

// ---------------------------------------------------------------- Facilities

export type FacilityLevel = 2 | 3 | 4 | 5 | 6
export type FacilityOwnership = 'public' | 'private' | 'faith_based' | 'other'

/** Administrative registration status — NOT operational readiness. */
export type FacilityAdminStatus = 'pending_verification' | 'active' | 'suspended' | 'inactive' | 'rejected'

export type CapabilityKey =
  | 'bemonc'
  | 'cemonc'
  | 'blood_transfusion'
  | 'operating_theatre'
  | 'anaesthesia'
  | 'obstetric_services'
  | 'critical_care'
  | 'neonatal_care'
  | 'laboratory'
  | 'maternity_services'

export type VerificationStatus = 'unverified' | 'verified' | 'not_confirmed' | 'reverification_requested'

/** A registered (declared) capability and its verification state. Never proof of current availability. */
export interface FacilityCapability {
  key: CapabilityKey
  declared: boolean
  verification: VerificationStatus
  verifiedAt?: ISODate
  verifiedBy?: ID
  notes?: string
}

export type ContactRole =
  | 'medical_superintendent'
  | 'maternity_in_charge'
  | 'referral_coordinator'
  | 'other'

export interface FacilityContact {
  id: ID
  role: ContactRole
  name: string
  phone: string
  email?: string
}

export type EmergencyCategory =
  | 'postpartum_haemorrhage'
  | 'antepartum_haemorrhage'
  | 'severe_preeclampsia_eclampsia'
  | 'obstructed_prolonged_labour'
  | 'maternal_sepsis'
  | 'ruptured_ectopic'
  | 'neonatal_emergency'
  | 'other'

export interface ReferralParticipation {
  canInitiate: boolean
  canReceive: boolean
  canReceiveMaternal: boolean
  receivableCategories: EmergencyCategory[]
}

export interface FacilityBasics {
  name: string
  registrationCode: string
  level: FacilityLevel
  ownership: FacilityOwnership
  countyId: ID
  subCounty: string
  ward: string
  address: string
  /** Only set when provided by the facility / verified; never invented. */
  gps?: { lat: number; lng: number }
  phone: string
  email: string
}

export interface Facility extends FacilityBasics {
  id: ID
  contacts: FacilityContact[]
  capabilities: FacilityCapability[]
  participation: ReferralParticipation
  adminStatus: FacilityAdminStatus
  applicationId?: ID
  createdAt: ISODate
  updatedAt: ISODate
}

// ---------------------------------------------------------------- Applications

export type ApplicationStatus =
  | 'draft'
  | 'submitted'
  | 'under_review'
  | 'info_required'
  | 'approved'
  | 'rejected'

export type ApplicationSource = 'county_registration' | 'facility_onboarding'

export interface ApplicationPayload {
  basics: FacilityBasics
  contacts: FacilityContact[]
  capabilities: FacilityCapability[]
  participation: ReferralParticipation
  supportingInfo?: string
}

export interface ApplicationHistoryEntry {
  id: ID
  at: ISODate
  by: ID
  action: 'created' | 'submitted' | 'review_started' | 'info_requested' | 'approved' | 'rejected' | 'note' | 'capability_verified' | 'updated'
  previousStatus?: ApplicationStatus
  newStatus?: ApplicationStatus
  reason?: string
}

export interface FacilityApplication {
  id: ID
  reference: string
  source: ApplicationSource
  status: ApplicationStatus
  payload: ApplicationPayload
  submittedBy: ID
  submittedAt?: ISODate
  reviewNotes?: string
  reviewedBy?: ID
  reviewedAt?: ISODate
  facilityId?: ID
  history: ApplicationHistoryEntry[]
  createdAt: ISODate
  updatedAt: ISODate
}

// ---------------------------------------------------------------- Readiness

export type ResourceKey =
  | 'blood'
  | 'theatre'
  | 'anaesthesia'
  | 'obstetric_staff'
  | 'maternity_beds'
  | 'critical_care'
  | 'neonatal_support'

export type ReadinessStatus = 'available' | 'limited' | 'unavailable' | 'unknown'

/** Latest readiness record as entered by receiving-facility personnel (Android). */
export interface ReadinessRecord {
  id: ID
  facilityId: ID
  resource: ResourceKey
  status: ReadinessStatus
  note?: string
  updatedAt: ISODate
  updatedBy: ID
}

// ---------------------------------------------------------------- Referrals

/**
 * Referral lifecycle status. Distinct states are kept distinct:
 *  submitted          created & submitted by the referring facility, not yet routed
 *  awaiting_response  sent to a receiving facility, no explicit decision yet
 *  accepted           explicitly accepted by the receiving facility
 *  declined           most recent receiving facility declined; not yet re-routed
 *  transferred        patient departure / hand-over to transport recorded
 *  in_transit         en-route updates being received
 *  arrived            arrival recorded by receiving facility
 *  completed          referral closed by receiving facility
 *  escalated          requires county-level coordination
 */
export type ReferralStatus =
  | 'submitted'
  | 'awaiting_response'
  | 'accepted'
  | 'declined'
  | 'transferred'
  | 'in_transit'
  | 'arrived'
  | 'completed'
  | 'escalated'

export type CoordinationStatus = 'none' | 'under_coordination' | 'closed'

export interface ClinicalObservation {
  label: string
  value: string
  recordedAt: ISODate
}

export interface ClinicalSummary {
  presentingComplaint: string
  relevantHistory: string
  observations: ClinicalObservation[]
  interventions: string[]
  /** Free-text notes as written by the clinician. */
  originalNotes: string
  /** AI-structured version of the notes. Must be displayed as AI-generated. */
  aiStructuredNotes?: { text: string; generatedAt: ISODate; confirmedByClinician: boolean }
}

export interface Referral {
  id: ID
  reference: string
  /** Pseudonymous patient reference — never a name. */
  patientRef: string
  category: EmergencyCategory
  referringFacilityId: ID
  receivingFacilityId?: ID
  requiredResources: ResourceKey[]
  status: ReferralStatus
  /** Null when the caller lacks clinical:read (server-side redaction). */
  clinical: ClinicalSummary | null
  assignedCoordinatorId?: ID
  coordinationStatus: CoordinationStatus
  createdBy: ID
  createdAt: ISODate
  submittedAt: ISODate
  firstResponseAt?: ISODate
  acceptedAt?: ISODate
  transferredAt?: ISODate
  arrivedAt?: ISODate
  completedAt?: ISODate
  updatedAt: ISODate
}

export type ReferralEventType =
  | 'created'
  | 'submitted'
  | 'facility_notified'
  | 'reviewed'
  | 'accepted'
  | 'declined'
  | 'transferred'
  | 'in_transit'
  | 'arrived'
  | 'completed'
  | 'escalated'
  | 'escalation_resolved'
  | 'coordinator_assigned'
  | 'coordination_started'
  | 'coordination_closed'
  | 'facility_contacted'
  | 'note_added'

export interface ReferralEvent {
  id: ID
  referralId: ID
  type: ReferralEventType
  at: ISODate
  actorUserId?: ID
  actorFacilityId?: ID
  notes?: string
}

export type DeclineReason =
  | 'blood_unavailable'
  | 'theatre_unavailable'
  | 'specialist_unavailable'
  | 'maternity_capacity'
  | 'service_unavailable'
  | 'other'

export interface ReferralDecision {
  id: ID
  referralId: ID
  facilityId: ID
  decision: 'accepted' | 'declined'
  reason?: DeclineReason
  reasonNote?: string
  decidedBy: ID
  at: ISODate
  /** Readiness of the deciding facility captured at decision time. */
  readinessSnapshot?: Partial<Record<ResourceKey, ReadinessStatus>>
}

export interface CoordinationNote {
  id: ID
  referralId: ID
  escalationId?: ID
  authorId: ID
  kind: 'note' | 'action' | 'contact'
  channel?: 'phone' | 'sms' | 'in_app'
  targetFacilityId?: ID
  text: string
  at: ISODate
}

// ---------------------------------------------------------------- Escalations

export type EscalationReason =
  | 'no_eligible_facility'
  | 'multiple_declines'
  | 'no_response'
  | 'resources_unavailable'
  | 'readiness_unknown'
  | 'other'

export type EscalationStatus = 'open' | 'assigned' | 'in_progress' | 'resolved' | 'closed'

export type EscalationResolution =
  | 'receiving_facility_confirmed'
  | 'alternative_facility_identified'
  | 'coordination_completed'
  | 'escalated_to_management'
  | 'unresolved'
  | 'other'

export interface Escalation {
  id: ID
  reference: string
  referralId: ID
  reason: EscalationReason
  raisedBy: 'referring_facility' | 'system' | 'county'
  raisedByUserId?: ID
  status: EscalationStatus
  assignedCoordinatorId?: ID
  resolution?: EscalationResolution
  resolutionNote?: string
  createdAt: ISODate
  resolvedAt?: ISODate
  updatedAt: ISODate
}

// ---------------------------------------------------------------- Notifications, audit, settings

export type Severity = 'critical' | 'high' | 'attention' | 'info'

export type NotificationType =
  | 'escalation_created'
  | 'multiple_declines'
  | 'response_overdue'
  | 'readiness_stale'
  | 'no_eligible_facility'
  | 'escalation_assigned'
  | 'escalation_resolved'
  | 'application_submitted'
  | 'application_needs_review'
  | 'facility_approved'
  | 'facility_rejected'
  | 'facility_status_changed'

export interface AppNotification {
  id: ID
  type: NotificationType
  severity: Severity
  title: string
  body: string
  referralId?: ID
  facilityId?: ID
  escalationId?: ID
  applicationId?: ID
  countyId: ID
  /** Ids of users who have read it. */
  readBy: ID[]
  at: ISODate
}

export interface AuditEntry {
  id: ID
  entityType: 'facility' | 'application' | 'referral' | 'escalation' | 'user' | 'settings' | 'readiness' | 'session'
  entityId: ID
  action: string
  previousValue?: unknown
  newValue?: unknown
  reason?: string
  userId: ID
  countyId: ID
  at: ISODate
}

/** Administrative thresholds. These are coordination SLAs, not clinical triage rules. */
export interface AdminSettings {
  countyId: ID
  responseThresholdMinutes: number
  criticalResponseThresholdMinutes: number
  readinessFreshnessHours: number
  multipleDeclineThreshold: number
  updatedAt: ISODate
  updatedBy?: ID
}

// ---------------------------------------------------------------- Query shapes

export interface ReferralFilters {
  search?: string
  status?: ReferralStatus | ''
  category?: EmergencyCategory | ''
  referringFacilityId?: ID
  receivingFacilityId?: ID
  subCounty?: string
  from?: ISODate
  to?: ISODate
  escalated?: 'yes' | 'no' | ''
}

export interface ReferralDetail {
  referral: Referral
  events: ReferralEvent[]
  decisions: ReferralDecision[]
  notes: CoordinationNote[]
  escalations: Escalation[]
}

export interface Snapshot {
  /** Data shared by most pages, scoped server-side to the caller's county. */
  facilities: Facility[]
  readiness: ReadinessRecord[]
  referrals: Referral[]
  decisions: ReferralDecision[]
  escalations: Escalation[]
  users: User[]
  settings: AdminSettings
  serverTime: ISODate
}
