import type {
  AdminSettings, AppNotification, ApplicationPayload, AuditEntry, CapabilityKey, CoordinationNote,
  CountyRole, DeclineReason, EmergencyCategory, Escalation, EscalationReason, EscalationResolution,
  EscalationStatus, Facility, FacilityAdminStatus, FacilityApplication, FacilityBasics, FacilityContact,
  ReadinessRecord, ReadinessStatus, ReferralDetail, ReferralParticipation, ResourceKey, Role, Session,
  Snapshot, User, VerificationStatus, AccountStatus,
} from './types'

export class ApiError extends Error {
  constructor(public status: number, message: string, public code?: string) {
    super(message)
  }
  get isNetwork() { return this.status === 0 }
  get isAuth() { return this.status === 401 }
  get isForbidden() { return this.status === 403 }
}

export interface FacilityDetail {
  facility: Facility
  readinessHistory: ReadinessRecord[]
  audit: AuditEntry[]
  application?: FacilityApplication
}

export type ApplicationAction = 'start_review' | 'request_info' | 'approve' | 'reject' | 'note'

/** Server-computed county overview (only provided by the live backend; demo mode derives it from the snapshot). */
export interface Overview {
  generatedAt: string
  kpi: { active: number; awaiting: number; accepted: number; transit: number; escalated: number; facilities: number }
  attention: { referralId: string; reason: string; severity: 'critical' | 'high' | 'attention' }[]
}

export interface CsvExportQuery { [key: string]: string | undefined }

export interface InviteUserInput {
  fullName: string
  email: string
  designation: string
  role: Role
  facilityId?: string
}

/**
 * Every call the dashboard makes. Implementations:
 *  - demo: synthetic in-browser store (src/api/demo)
 *  - http: TibaReady REST backend   (src/api/http)
 * The server is responsible for authorisation and county scoping in both cases.
 */
export interface TibaApi {
  mode: 'demo' | 'http'
  login(email: string, password: string): Promise<Session>
  logout(): Promise<void>
  restoreSession(): Promise<Session | null>
  ping(): Promise<{ serverTime: string }>
  /** Subscribe to server-side change events. Returns an unsubscribe fn. */
  subscribe(onChange: (topic: string) => void): () => void

  getSnapshot(): Promise<Snapshot>
  /** Live backend only: KPIs and attention alerts as calculated by the server. */
  getOverview?(): Promise<Overview>
  /** Live backend only: download the server-generated (audited) CSV. Rejects with ApiError on failure. */
  exportReferralsCsv?(q: CsvExportQuery): Promise<void>
  exportAnalyticsCsv?(q: CsvExportQuery): Promise<void>
  getReferral(id: string): Promise<ReferralDetail>
  getFacility(id: string): Promise<FacilityDetail>
  listReadinessHistory(q: { facilityId?: string; resource?: ResourceKey; from?: string }): Promise<ReadinessRecord[]>

  // facility applications & registration
  listApplications(): Promise<FacilityApplication[]>
  getApplication(id: string): Promise<FacilityApplication>
  checkRegistrationCode(code: string, excludeApplicationId?: string): Promise<{ available: boolean; conflict?: string }>
  saveApplication(input: { id?: string; payload: ApplicationPayload; submit: boolean }): Promise<FacilityApplication>
  reviewApplication(id: string, action: ApplicationAction, reason?: string): Promise<FacilityApplication>
  verifyApplicationCapability(id: string, key: CapabilityKey, outcome: VerificationStatus, notes?: string): Promise<FacilityApplication>

  // facility profile
  updateFacility(id: string, patch: { basics?: Partial<FacilityBasics>; contacts?: FacilityContact[]; participation?: ReferralParticipation }, reason?: string): Promise<Facility>
  setFacilityStatus(id: string, status: FacilityAdminStatus, reason: string): Promise<Facility>
  reviewFacilityCapability(id: string, key: CapabilityKey, outcome: VerificationStatus, notes?: string, declared?: boolean): Promise<Facility>

  // referral coordination (never clinical decisions)
  assignReferralCoordinator(referralId: string, userId: string): Promise<void>
  addCoordinationNote(referralId: string, note: Pick<CoordinationNote, 'kind' | 'text' | 'channel' | 'targetFacilityId' | 'escalationId'>): Promise<void>
  setCoordinationStatus(referralId: string, status: 'under_coordination' | 'closed', note?: string): Promise<void>
  escalateReferral(referralId: string, reason: EscalationReason, note: string): Promise<Escalation>

  // escalations
  assignEscalation(id: string, userId: string): Promise<Escalation>
  updateEscalation(id: string, input: { status: EscalationStatus; resolution?: EscalationResolution; note?: string }): Promise<Escalation>

  // notifications
  listNotifications(): Promise<AppNotification[]>
  markNotificationsRead(ids: string[]): Promise<void>

  // users
  listUsers(): Promise<User[]>
  inviteUser(input: InviteUserInput): Promise<User>
  updateUser(id: string, patch: { role?: Role; facilityId?: string | null; status?: AccountStatus; designation?: string }, reason?: string): Promise<User>

  // settings & audit
  updateSettings(patch: Partial<Omit<AdminSettings, 'countyId' | 'updatedAt' | 'updatedBy'>>): Promise<AdminSettings>
  listAudit(q?: { entityType?: AuditEntry['entityType']; entityId?: string; limit?: number }): Promise<AuditEntry[]>
}

/** Actions that in production originate from the Android app. Demo mode only. */
export interface AndroidSimulator {
  createReferral(input: { referringFacilityId: string; category: EmergencyCategory; presentingComplaint: string }): Promise<string>
  sendToFacility(referralId: string, facilityId: string): Promise<void>
  decide(referralId: string, decision: 'accepted' | 'declined', reason?: DeclineReason, note?: string): Promise<void>
  recordProgress(referralId: string, step: 'transferred' | 'in_transit' | 'arrived' | 'completed'): Promise<void>
  raiseEscalation(referralId: string, reason: EscalationReason, note: string): Promise<void>
  updateReadiness(facilityId: string, resource: ResourceKey, status: ReadinessStatus, note?: string): Promise<void>
  submitOnboardingApplication(payload: ApplicationPayload): Promise<string>
  /** Invited facility staff member accepts the invitation and sets up their account. */
  acceptInvitation(userId: string): Promise<void>
  setOffline(offline: boolean): void
  isOffline(): boolean
  reset(): void
}

export const COUNTY_ROLE_SET: ReadonlySet<CountyRole> = new Set<CountyRole>([
  'county_referral_coordinator', 'county_health_administrator', 'county_mnh_coordinator', 'system_administrator',
])
