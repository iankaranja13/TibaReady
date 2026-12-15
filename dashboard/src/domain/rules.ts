/**
 * Deterministic business rules shared by the dashboard (and mirrored by the demo backend).
 * No AI is involved anywhere in this file.
 */
import type {
  AdminSettings, EmergencyCategory, Escalation, Facility, ReadinessRecord, ReadinessStatus,
  Referral, ReferralDecision, ResourceKey, Severity,
} from '@/api/types'
import { ACTIVE_STATUSES, CATEGORY_PROTOCOL, RESOURCES } from './labels'

const HOUR = 3_600_000
const MINUTE = 60_000

// ---------------------------------------------------------------- Readiness

export interface EffectiveReadiness {
  resource: ResourceKey
  /** Status after applying freshness: stale records become 'unknown'. */
  status: ReadinessStatus
  reported?: ReadinessStatus
  stale: boolean
  record?: ReadinessRecord
}

export function isStale(rec: ReadinessRecord | undefined, settings: AdminSettings, now = Date.now()): boolean {
  if (!rec) return true
  return now - new Date(rec.updatedAt).getTime() > settings.readinessFreshnessHours * HOUR
}

export function effectiveReadiness(
  facilityId: string, readiness: ReadinessRecord[], settings: AdminSettings, now = Date.now(),
): Record<ResourceKey, EffectiveReadiness> {
  const out = {} as Record<ResourceKey, EffectiveReadiness>
  for (const resource of RESOURCES) {
    const record = readiness.find(r => r.facilityId === facilityId && r.resource === resource)
    const stale = isStale(record, settings, now)
    out[resource] = { resource, record, reported: record?.status, stale, status: stale || !record ? 'unknown' : record.status }
  }
  return out
}

export type ReadinessSummary = 'available' | 'limited' | 'unavailable' | 'unknown'

/** Facility-level roll-up used for overview counts. */
export function readinessSummary(eff: Record<ResourceKey, EffectiveReadiness>): ReadinessSummary {
  const s = Object.values(eff).map(e => e.status)
  if (s.every(x => x === 'unknown')) return 'unknown'
  if (s.includes('unavailable')) return 'unavailable'
  if (s.includes('limited') || s.includes('unknown')) return 'limited'
  return 'available'
}

export function lastReadinessUpdate(facilityId: string, readiness: ReadinessRecord[]): string | undefined {
  return readiness.filter(r => r.facilityId === facilityId).map(r => r.updatedAt).sort().at(-1)
}

// ---------------------------------------------------------------- Matching eligibility

export interface EligibilityCheck { label: string; ok: boolean; detail?: string }
export interface Eligibility { facility: Facility; eligible: boolean; checks: EligibilityCheck[] }

/**
 * A facility may be recommended as a receiving facility only when ALL hold:
 * 1. administrative status is active,
 * 2. required capabilities are VERIFIED (declared alone is not enough),
 * 3. participation allows receiving this category,
 * 4. current readiness of required resources is available/limited (not unavailable),
 * 5. that readiness is fresh (stale = unknown = not eligible).
 */
export function checkEligibility(
  facility: Facility, category: EmergencyCategory, readiness: ReadinessRecord[], settings: AdminSettings, now = Date.now(),
): Eligibility {
  const proto = CATEGORY_PROTOCOL[category]
  const eff = effectiveReadiness(facility.id, readiness, settings, now)
  const unverified = proto.capabilities.filter(k => facility.capabilities.find(c => c.key === k)?.verification !== 'verified')
  const p = facility.participation
  const stale = proto.resources.filter(r => eff[r].stale)
  const blocked = proto.resources.filter(r => !eff[r].stale && eff[r].status === 'unavailable')
  const checks: EligibilityCheck[] = [
    { label: 'Approved and active registration', ok: facility.adminStatus === 'active', detail: facility.adminStatus },
    { label: 'Required capabilities verified', ok: unverified.length === 0, detail: unverified.join(', ') || undefined },
    {
      label: 'Configured to receive this category',
      ok: p.canReceive && p.canReceiveMaternal && p.receivableCategories.includes(category),
    },
    { label: 'Readiness data fresh', ok: stale.length === 0, detail: stale.join(', ') || undefined },
    { label: 'Required resources not unavailable', ok: blocked.length === 0, detail: blocked.join(', ') || undefined },
  ]
  return { facility, eligible: checks.every(c => c.ok), checks }
}

// ---------------------------------------------------------------- Attention items

export interface AttentionItem {
  key: string
  referral: Referral
  severity: Severity
  reason: string
  escalation?: Escalation
  facilityId?: string
}

export function minutesSince(iso: string, now = Date.now()) {
  return Math.max(0, Math.round((now - new Date(iso).getTime()) / MINUTE))
}

export function attentionItems(
  referrals: Referral[], decisions: ReferralDecision[], escalations: Escalation[],
  facilities: Facility[], readiness: ReadinessRecord[], settings: AdminSettings, now = Date.now(),
): AttentionItem[] {
  const items: AttentionItem[] = []
  for (const r of referrals) {
    if (!ACTIVE_STATUSES.includes(r.status)) continue
    const openEsc = escalations.find(e => e.referralId === r.id && e.status !== 'resolved' && e.status !== 'closed')
    const declines = decisions.filter(d => d.referralId === r.id && d.decision === 'declined').length

    if (openEsc) {
      items.push({
        key: r.id + ':esc', referral: r, escalation: openEsc,
        severity: openEsc.status === 'open' ? 'critical' : 'high',
        reason: openEsc.raisedBy === 'referring_facility' ? 'Escalated by referring facility' : 'Open escalation requiring county coordination',
      })
      continue
    }
    if (declines >= settings.multipleDeclineThreshold) {
      items.push({ key: r.id + ':dec', referral: r, severity: 'high', reason: `Declined by ${declines} facilities` })
      continue
    }
    if (r.status === 'awaiting_response' || r.status === 'submitted') {
      const m = minutesSince(r.submittedAt, now)
      if (m >= settings.criticalResponseThresholdMinutes) {
        items.push({ key: r.id + ':resp', referral: r, severity: 'critical', reason: `No response after ${m} min (threshold ${settings.criticalResponseThresholdMinutes} min)`, facilityId: r.receivingFacilityId })
        continue
      }
      if (m >= settings.responseThresholdMinutes) {
        items.push({ key: r.id + ':resp', referral: r, severity: 'high', reason: `Awaiting response for ${m} min (threshold ${settings.responseThresholdMinutes} min)`, facilityId: r.receivingFacilityId })
        continue
      }
    }
    if (r.status === 'declined') {
      const eligible = facilities.filter(f => f.id !== r.referringFacilityId && checkEligibility(f, r.category, readiness, settings, now).eligible)
      if (eligible.length === 0) {
        items.push({ key: r.id + ':elig', referral: r, severity: 'critical', reason: 'No eligible receiving facility under current rules' })
        continue
      }
    }
    if (r.receivingFacilityId && ['awaiting_response', 'accepted', 'transferred', 'in_transit'].includes(r.status)) {
      const eff = effectiveReadiness(r.receivingFacilityId, readiness, settings, now)
      const stale = r.requiredResources.filter(x => eff[x].stale)
      if (stale.length) {
        items.push({ key: r.id + ':stale', referral: r, severity: 'attention', reason: `Receiving facility readiness stale for: ${stale.join(', ')}`, facilityId: r.receivingFacilityId })
        continue
      }
    }
    if (r.coordinationStatus === 'under_coordination') {
      items.push({ key: r.id + ':coord', referral: r, severity: 'attention', reason: 'Unresolved coordination case' })
    }
  }
  const order: Record<Severity, number> = { critical: 0, high: 1, attention: 2, info: 3 }
  return items.sort((a, b) => order[a.severity] - order[b.severity] || a.referral.submittedAt.localeCompare(b.referral.submittedAt))
}

// ---------------------------------------------------------------- Analytics

export function median(xs: number[]): number | null {
  if (!xs.length) return null
  const s = [...xs].sort((a, b) => a - b)
  const m = Math.floor(s.length / 2)
  return s.length % 2 ? s[m] : (s[m - 1] + s[m]) / 2
}
export function mean(xs: number[]): number | null {
  return xs.length ? xs.reduce((a, b) => a + b, 0) / xs.length : null
}
const mins = (a: string, b: string) => (new Date(b).getTime() - new Date(a).getTime()) / MINUTE

export interface PerformanceMetrics {
  total: number
  /** Referrals that received at least one explicit decision. */
  decided: number
  acceptedCount: number
  /** accepted / referrals with ≥1 decision */
  acceptanceRate: number | null
  /** decisions declined / all decisions */
  declineRate: number | null
  declineDecisions: number
  totalDecisions: number
  avgFirstResponseMin: number | null
  medianFirstResponseMin: number | null
  avgTimeToAcceptMin: number | null
  completedCount: number
  /** completed / accepted (accepted ≠ completed) */
  completionRate: number | null
  escalatedCount: number
  escalationRate: number | null
}

export function performanceMetrics(referrals: Referral[], decisions: ReferralDecision[], escalations: Escalation[]): PerformanceMetrics {
  const ids = new Set(referrals.map(r => r.id))
  const ds = decisions.filter(d => ids.has(d.referralId))
  const decidedIds = new Set(ds.map(d => d.referralId))
  const accepted = referrals.filter(r => r.acceptedAt)
  const completed = referrals.filter(r => r.status === 'completed')
  const firstResp = referrals.filter(r => r.firstResponseAt && r.firstResponseAt >= r.submittedAt).map(r => mins(r.submittedAt, r.firstResponseAt!))
  const toAccept = accepted.filter(r => r.acceptedAt! >= r.submittedAt).map(r => mins(r.submittedAt, r.acceptedAt!))
  const escIds = new Set(escalations.filter(e => ids.has(e.referralId)).map(e => e.referralId))
  const declined = ds.filter(d => d.decision === 'declined').length
  return {
    total: referrals.length,
    decided: decidedIds.size,
    acceptedCount: accepted.length,
    acceptanceRate: decidedIds.size ? accepted.length / decidedIds.size : null,
    declineRate: ds.length ? declined / ds.length : null,
    declineDecisions: declined,
    totalDecisions: ds.length,
    avgFirstResponseMin: mean(firstResp),
    medianFirstResponseMin: median(firstResp),
    avgTimeToAcceptMin: mean(toAccept),
    completedCount: completed.length,
    completionRate: accepted.length ? completed.length / accepted.length : null,
    escalatedCount: escIds.size,
    escalationRate: referrals.length ? escIds.size / referrals.length : null,
  }
}

export function inRange(iso: string, from?: string, to?: string) {
  return (!from || iso >= from) && (!to || iso <= to)
}

export interface DailyPoint { date: string; submitted: number; accepted: number; declined: number; completed: number; escalated: number }

export function dailyActivity(
  referrals: Referral[], decisions: ReferralDecision[], escalations: Escalation[],
  from: Date, to: Date,
): DailyPoint[] {
  const days: DailyPoint[] = []
  const idx = new Map<string, DailyPoint>()
  for (let d = new Date(from.getFullYear(), from.getMonth(), from.getDate()); d <= to; d.setDate(d.getDate() + 1)) {
    const key = localDay(d.toISOString())
    const p = { date: key, submitted: 0, accepted: 0, declined: 0, completed: 0, escalated: 0 }
    days.push(p); idx.set(key, p)
  }
  for (const r of referrals) { const p = idx.get(localDay(r.submittedAt)); if (p) p.submitted++ }
  for (const d of decisions) { const p = idx.get(localDay(d.at)); if (p) p[d.decision === 'accepted' ? 'accepted' : 'declined']++ }
  for (const r of referrals) { if (!r.completedAt) continue; const p = idx.get(localDay(r.completedAt)); if (p) p.completed++ }
  for (const e of escalations) { const p = idx.get(localDay(e.createdAt)); if (p) p.escalated++ }
  return days
}

export function localDay(iso: string) {
  const d = new Date(iso)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}
