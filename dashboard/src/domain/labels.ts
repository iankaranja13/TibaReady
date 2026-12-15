import type {
  AccountStatus, ApplicationStatus, CapabilityKey, ContactRole, CoordinationStatus, DeclineReason,
  EmergencyCategory, EscalationReason, EscalationResolution, EscalationStatus, FacilityAdminStatus,
  FacilityOwnership, ReadinessStatus, ReferralEventType, ReferralStatus, ResourceKey, Role, Severity,
  VerificationStatus,
} from '@/api/types'

export const ROLE_LABEL: Record<Role, string> = {
  county_referral_coordinator: 'County Referral Coordinator',
  county_health_administrator: 'County Health Administrator',
  county_mnh_coordinator: 'County Maternal & Newborn Health Coordinator',
  system_administrator: 'System Administrator',
  nurse: 'Nurse',
  clinical_officer: 'Clinical Officer',
  doctor: 'Doctor',
  on_call_obstetrician: 'On-call Obstetrician',
  maternity_in_charge: 'Maternity Unit In-charge',
  facility_referral_coordinator: 'Facility Referral Coordinator',
}

export const COUNTY_ROLES: Role[] = [
  'county_referral_coordinator', 'county_health_administrator', 'county_mnh_coordinator', 'system_administrator',
]
export const FACILITY_ROLES: Role[] = [
  'nurse', 'clinical_officer', 'doctor', 'on_call_obstetrician', 'maternity_in_charge', 'facility_referral_coordinator',
]
/** Roles that act on incoming referrals; require an approved, active facility. */
export const RECEIVING_ROLES: Role[] = ['doctor', 'on_call_obstetrician', 'maternity_in_charge', 'facility_referral_coordinator']

export const ACCOUNT_STATUS_LABEL: Record<AccountStatus, string> = {
  invited: 'Invited', active: 'Active', suspended: 'Suspended', deactivated: 'Deactivated',
}

export const REFERRAL_STATUS_LABEL: Record<ReferralStatus, string> = {
  submitted: 'Submitted',
  awaiting_response: 'Awaiting Response',
  accepted: 'Accepted',
  declined: 'Declined',
  transferred: 'Transferred',
  in_transit: 'In Transit',
  arrived: 'Arrived',
  completed: 'Completed',
  escalated: 'Escalated',
}
export const REFERRAL_STATUS_HELP: Record<ReferralStatus, string> = {
  submitted: 'Submitted by the referring facility; not yet sent to a receiving facility.',
  awaiting_response: 'Sent to a receiving facility; no explicit decision yet.',
  accepted: 'Explicitly accepted by the receiving facility.',
  declined: 'Declined by the most recent receiving facility; awaiting re-routing.',
  transferred: 'Patient departure / hand-over to transport recorded.',
  in_transit: 'Patient en route to the receiving facility.',
  arrived: 'Arrival recorded by the receiving facility.',
  completed: 'Referral closed by the receiving facility.',
  escalated: 'Requires county-level coordination.',
}
/** Statuses that mean a referral is still in progress. */
export const ACTIVE_STATUSES: ReferralStatus[] = [
  'submitted', 'awaiting_response', 'accepted', 'declined', 'transferred', 'in_transit', 'escalated',
]

export const COORDINATION_LABEL: Record<CoordinationStatus, string> = {
  none: 'Not under coordination', under_coordination: 'Under coordination', closed: 'Coordination closed',
}

export const CATEGORY_LABEL: Record<EmergencyCategory, string> = {
  postpartum_haemorrhage: 'Postpartum haemorrhage',
  antepartum_haemorrhage: 'Antepartum haemorrhage',
  severe_preeclampsia_eclampsia: 'Severe pre-eclampsia / eclampsia',
  obstructed_prolonged_labour: 'Obstructed / prolonged labour',
  maternal_sepsis: 'Maternal sepsis',
  ruptured_ectopic: 'Ruptured ectopic pregnancy',
  neonatal_emergency: 'Neonatal emergency',
  other: 'Other maternal emergency',
}
export const CATEGORIES = Object.keys(CATEGORY_LABEL) as EmergencyCategory[]

export const CAPABILITY_LABEL: Record<CapabilityKey, string> = {
  bemonc: 'Basic EmONC',
  cemonc: 'Comprehensive EmONC',
  blood_transfusion: 'Blood transfusion services',
  operating_theatre: 'Operating theatre',
  anaesthesia: 'Anaesthesia services',
  obstetric_services: 'Obstetric services',
  critical_care: 'Critical care / ICU',
  neonatal_care: 'Neonatal care',
  laboratory: 'Laboratory services',
  maternity_services: 'Maternity services',
}
export const CAPABILITIES = Object.keys(CAPABILITY_LABEL) as CapabilityKey[]

export const VERIFICATION_LABEL: Record<VerificationStatus, string> = {
  unverified: 'Unverified', verified: 'Verified', not_confirmed: 'Not confirmed', reverification_requested: 'Re-verification requested',
}

export const RESOURCE_LABEL: Record<ResourceKey, string> = {
  blood: 'Blood transfusion',
  theatre: 'Operating theatre',
  anaesthesia: 'Anaesthesia',
  obstetric_staff: 'Obstetric staff',
  maternity_beds: 'Maternity beds',
  critical_care: 'Critical care',
  neonatal_support: 'Neonatal support',
}
export const RESOURCES = Object.keys(RESOURCE_LABEL) as ResourceKey[]

export const READINESS_LABEL: Record<ReadinessStatus, string> = {
  available: 'Available', limited: 'Limited', unavailable: 'Unavailable', unknown: 'Unknown',
}

export const ADMIN_STATUS_LABEL: Record<FacilityAdminStatus, string> = {
  pending_verification: 'Pending Verification', active: 'Active', suspended: 'Suspended', inactive: 'Inactive', rejected: 'Rejected',
}

export const OWNERSHIP_LABEL: Record<FacilityOwnership, string> = {
  public: 'Public', private: 'Private', faith_based: 'Faith-based', other: 'Other',
}

export const CONTACT_ROLE_LABEL: Record<ContactRole, string> = {
  medical_superintendent: 'Medical superintendent / in-charge',
  maternity_in_charge: 'Maternity unit in-charge',
  referral_coordinator: 'Referral coordinator',
  other: 'Other authorised contact',
}

export const APPLICATION_STATUS_LABEL: Record<ApplicationStatus, string> = {
  draft: 'Draft',
  submitted: 'Submitted',
  under_review: 'Under Review',
  info_required: 'Additional Information Required',
  approved: 'Approved',
  rejected: 'Rejected',
}

export const DECLINE_REASON_LABEL: Record<DeclineReason, string> = {
  blood_unavailable: 'Blood unavailable',
  theatre_unavailable: 'Operating theatre unavailable',
  specialist_unavailable: 'Specialist unavailable',
  maternity_capacity: 'Maternity capacity limitations',
  service_unavailable: 'Required service unavailable',
  other: 'Other',
}

export const ESCALATION_REASON_LABEL: Record<EscalationReason, string> = {
  no_eligible_facility: 'No eligible receiving facility',
  multiple_declines: 'Multiple facilities declined',
  no_response: 'No response within configured timeframe',
  resources_unavailable: 'Required resources unavailable',
  readiness_unknown: 'Facility readiness unknown',
  other: 'Other coordination issue',
}
export const ESCALATION_STATUS_LABEL: Record<EscalationStatus, string> = {
  open: 'Open', assigned: 'Assigned', in_progress: 'In progress', resolved: 'Resolved', closed: 'Closed',
}
export const RESOLUTION_LABEL: Record<EscalationResolution, string> = {
  receiving_facility_confirmed: 'Receiving facility confirmed',
  alternative_facility_identified: 'Alternative facility identified',
  coordination_completed: 'Referral coordination completed',
  escalated_to_management: 'Escalated to county management',
  unresolved: 'Unresolved',
  other: 'Other',
}

export const EVENT_LABEL: Record<ReferralEventType, string> = {
  created: 'Referral created',
  submitted: 'Referral submitted',
  facility_notified: 'Receiving facility notified',
  reviewed: 'Referral reviewed',
  accepted: 'Referral accepted',
  declined: 'Referral declined',
  transferred: 'Patient transferred',
  in_transit: 'Patient in transit',
  arrived: 'Patient arrived',
  completed: 'Referral completed',
  escalated: 'Escalated to county',
  escalation_resolved: 'Escalation resolved',
  coordinator_assigned: 'Coordinator assigned',
  coordination_started: 'Marked under coordination',
  coordination_closed: 'Coordination case closed',
  facility_contacted: 'Facility contacted',
  note_added: 'Coordination note added',
}

export const SEVERITY_LABEL: Record<Severity, string> = {
  critical: 'Critical', high: 'High', attention: 'Attention Required', info: 'Information',
}

/**
 * DEMO referral protocol configuration: capabilities and live resources a receiving
 * facility needs per emergency category. Placeholder only — must be replaced by the
 * county's clinically validated referral protocol before real use.
 */
export const CATEGORY_PROTOCOL: Record<EmergencyCategory, { capabilities: CapabilityKey[]; resources: ResourceKey[] }> = {
  postpartum_haemorrhage: { capabilities: ['cemonc', 'blood_transfusion', 'operating_theatre'], resources: ['blood', 'theatre', 'obstetric_staff'] },
  antepartum_haemorrhage: { capabilities: ['cemonc', 'blood_transfusion', 'operating_theatre'], resources: ['blood', 'theatre', 'obstetric_staff'] },
  severe_preeclampsia_eclampsia: { capabilities: ['cemonc', 'obstetric_services'], resources: ['obstetric_staff', 'maternity_beds'] },
  obstructed_prolonged_labour: { capabilities: ['cemonc', 'operating_theatre', 'anaesthesia'], resources: ['theatre', 'anaesthesia', 'obstetric_staff'] },
  maternal_sepsis: { capabilities: ['cemonc', 'laboratory'], resources: ['obstetric_staff', 'maternity_beds'] },
  ruptured_ectopic: { capabilities: ['operating_theatre', 'anaesthesia', 'blood_transfusion'], resources: ['theatre', 'anaesthesia', 'blood'] },
  neonatal_emergency: { capabilities: ['neonatal_care'], resources: ['neonatal_support'] },
  other: { capabilities: [], resources: [] },
}
