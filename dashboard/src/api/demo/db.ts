import type {
  AdminSettings, AppNotification, AuditEntry, CoordinationNote, County, Escalation, Facility,
  FacilityApplication, ReadinessRecord, Referral, ReferralDecision, ReferralEvent, User,
} from '@/api/types'

export const DB_VERSION = 3
export const DB_KEY = 'tibaready.demo.db'

/** Shape of the in-browser demo database. Mirrors the proposed backend tables. */
export interface DemoDB {
  version: number
  seededAt: string
  counties: County[]
  users: User[]
  facilities: Facility[]
  applications: FacilityApplication[]
  /** Latest readiness per facility/resource. */
  readiness: ReadinessRecord[]
  /** Append-only readiness change log. */
  readinessHistory: ReadinessRecord[]
  referrals: Referral[]
  events: ReferralEvent[]
  decisions: ReferralDecision[]
  notes: CoordinationNote[]
  escalations: Escalation[]
  notifications: AppNotification[]
  audit: AuditEntry[]
  settings: AdminSettings[]
  /** Dedup keys for system-generated notifications. */
  notificationKeys: string[]
  seq: Record<string, number>
}

let counter = 0
export function newId(prefix: string) {
  counter = (counter + 1) % 1e6
  return `${prefix}_${Date.now().toString(36)}${Math.random().toString(36).slice(2, 7)}${counter.toString(36)}`
}

export function nextRef(db: DemoDB, kind: string, prefix: string, pad = 5) {
  db.seq[kind] = (db.seq[kind] ?? 0) + 1
  return `${prefix}-${String(db.seq[kind]).padStart(pad, '0')}`
}
