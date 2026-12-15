/**
 * DEMO BACKEND — runs entirely in the browser against synthetic data (localStorage).
 *
 * It deliberately behaves like the real server should: it authenticates, scopes every
 * read to the caller's county, enforces role permissions, validates state transitions,
 * redacts clinical data, and writes audit + notification records. The UI must never
 * assume an action succeeded; it always re-reads from this layer.
 */
import type {
  AndroidSimulator, ApplicationAction, FacilityDetail, InviteUserInput, TibaApi,
} from '@/api/client'
import { ApiError } from '@/api/client'
import type {
  AdminSettings, AppNotification, ApplicationPayload, AuditEntry, CapabilityKey, County, Escalation,
  Facility, FacilityApplication, NotificationType, Permission, ReadinessRecord, Referral, ReferralEvent,
  Session, Severity, User,
} from '@/api/types'
import { permissionsFor } from '@/domain/permissions'
import { CATEGORY_LABEL, CATEGORY_PROTOCOL, COUNTY_ROLES, DECLINE_REASON_LABEL, RESOURCES } from '@/domain/labels'
import { checkEligibility, minutesSince, isStale } from '@/domain/rules'
import { DB_KEY, DB_VERSION, newId, nextRef, type DemoDB } from './db'
import { buildSeed } from './seed'

const SESSION_KEY = 'tibaready.session'
const OFFLINE_KEY = 'tibaready.demo.offline'
export const DEMO_PASSWORD = 'TibaDemo!2026'

// ---------------------------------------------------------------- persistence & realtime

let cache: DemoDB | null = null
const listeners = new Set<(topic: string) => void>()
const channel = typeof BroadcastChannel !== 'undefined' ? new BroadcastChannel('tibaready-demo') : null
channel?.addEventListener('message', e => { cache = null; listeners.forEach(l => l(String(e.data))) })

function load(): DemoDB {
  if (cache) return cache
  try {
    const raw = localStorage.getItem(DB_KEY)
    if (raw) {
      const parsed = JSON.parse(raw) as DemoDB
      if (parsed.version === DB_VERSION) return (cache = parsed)
    }
  } catch { /* corrupted → reseed */ }
  cache = buildSeed()
  persist(cache)
  return cache
}
function persist(db: DemoDB) {
  localStorage.setItem(DB_KEY, JSON.stringify(db))
}
function commit(db: DemoDB, topic: string) {
  persist(db)
  channel?.postMessage(topic)
  listeners.forEach(l => l(topic))
}

const delay = () => new Promise(r => setTimeout(r, 120 + Math.random() * 180))
async function net() {
  await delay()
  if (localStorage.getItem(OFFLINE_KEY) === '1') throw new ApiError(0, 'Unable to reach the TibaReady server.')
}

// ---------------------------------------------------------------- auth context

interface Ctx { db: DemoDB; user: User; county: County; perms: Set<Permission>; settings: AdminSettings }

function ctx(): Ctx {
  const raw = sessionStorage.getItem(SESSION_KEY)
  if (!raw) throw new ApiError(401, 'Your session has ended. Please sign in again.')
  const { userId, expiresAt } = JSON.parse(raw) as { userId: string; expiresAt: string }
  if (new Date(expiresAt).getTime() < Date.now()) { sessionStorage.removeItem(SESSION_KEY); throw new ApiError(401, 'Your session has expired. Please sign in again.') }
  const db = load()
  const user = db.users.find(u => u.id === userId)
  if (!user || user.status !== 'active' || !COUNTY_ROLES.includes(user.role)) { sessionStorage.removeItem(SESSION_KEY); throw new ApiError(401, 'Account is not authorised for the county dashboard.') }
  const county = db.counties.find(c => c.id === user.countyId)!
  const settings = db.settings.find(s => s.countyId === county.id)!
  return { db, user, county, perms: new Set(permissionsFor(user.role)), settings }
}
function need(c: Ctx, p: Permission) {
  if (!c.perms.has(p)) throw new ApiError(403, 'You do not have permission to perform this action.')
}
const now = () => new Date().toISOString()

function audit(c: Ctx, entityType: AuditEntry['entityType'], entityId: string, action: string, prev?: unknown, next?: unknown, reason?: string, userId = c.user.id) {
  c.db.audit.unshift({ id: newId('aud'), entityType, entityId, action, previousValue: prev, newValue: next, reason, userId, countyId: c.county.id, at: now() })
}
function notify(db: DemoDB, countyId: string, type: NotificationType, severity: Severity, title: string, body: string, links: Partial<AppNotification> = {}, dedupKey?: string) {
  if (dedupKey) { if (db.notificationKeys.includes(dedupKey)) return; db.notificationKeys.push(dedupKey) }
  db.notifications.unshift({ id: newId('ntf'), type, severity, title, body, countyId, readBy: [], at: now(), ...links })
}
function event(db: DemoDB, referralId: string, type: ReferralEvent['type'], actorUserId?: string, actorFacilityId?: string, notes?: string) {
  db.events.push({ id: newId('ev'), referralId, type, at: now(), actorUserId, actorFacilityId, notes })
}

// county scoping helpers
const facilityInCounty = (db: DemoDB, fid: string | undefined, countyId: string) => !!fid && db.facilities.find(f => f.id === fid)?.countyId === countyId
const referralInCounty = (db: DemoDB, r: Referral, countyId: string) => facilityInCounty(db, r.referringFacilityId, countyId) || facilityInCounty(db, r.receivingFacilityId, countyId)
function getRef(c: Ctx, id: string) {
  const r = c.db.referrals.find(x => x.id === id)
  if (!r || !referralInCounty(c.db, r, c.county.id)) throw new ApiError(404, 'Referral not found.')
  return r
}
function getFac(c: Ctx, id: string) {
  const f = c.db.facilities.find(x => x.id === id)
  if (!f || f.countyId !== c.county.id) throw new ApiError(404, 'Facility not found.')
  return f
}
function getApp(c: Ctx, id: string) {
  const a = c.db.applications.find(x => x.id === id)
  if (!a || a.payload.basics.countyId !== c.county.id) throw new ApiError(404, 'Application not found.')
  return a
}
function getEsc(c: Ctx, id: string) {
  const e = c.db.escalations.find(x => x.id === id)
  if (!e) throw new ApiError(404, 'Escalation not found.')
  getRef(c, e.referralId)
  return e
}
const clone = <T,>(x: T): T => JSON.parse(JSON.stringify(x))

/** System sweeps a real backend would run as scheduled jobs. */
function sweep(db: DemoDB) {
  for (const s of db.settings) {
    for (const r of db.referrals) {
      if (r.status !== 'awaiting_response' || !referralInCounty(db, r, s.countyId)) continue
      if (minutesSince(r.submittedAt) >= s.responseThresholdMinutes) {
        const fac = db.facilities.find(f => f.id === r.receivingFacilityId)
        notify(db, s.countyId, 'response_overdue', 'high', `Referral ${r.reference} awaiting response`, `${CATEGORY_LABEL[r.category]} referral has waited over ${s.responseThresholdMinutes} min for a decision from ${fac?.name ?? 'the receiving facility'}.`, { referralId: r.id, facilityId: r.receivingFacilityId }, `overdue:${r.id}:${r.receivingFacilityId}`)
      }
    }
    for (const f of db.facilities) {
      if (f.countyId !== s.countyId || f.adminStatus !== 'active' || !f.participation.canReceive) continue
      const recs = db.readiness.filter(x => x.facilityId === f.id)
      const stale = recs.filter(x => isStale(x, s))
      if (stale.length) {
        const latest = recs.map(x => x.updatedAt).sort().at(-1)
        notify(db, s.countyId, 'readiness_stale', 'attention', `Readiness stale: ${f.name}`, `${stale.length} resource(s) not updated within ${s.readinessFreshnessHours} h; shown as UNKNOWN.`, { facilityId: f.id }, `stale:${f.id}:${latest}`)
      }
    }
  }
}

function payloadToFacility(p: ApplicationPayload, existing?: Facility): Facility {
  const t = now()
  return {
    ...(existing ?? { id: newId('fac'), createdAt: t, adminStatus: 'pending_verification' as const }),
    ...p.basics, contacts: p.contacts, capabilities: p.capabilities, participation: p.participation, updatedAt: t,
  } as Facility
}

function categoriesMissingVerification(capabilities: Facility['capabilities'], cats: Facility['participation']['receivableCategories']) {
  return cats.filter(cat => CATEGORY_PROTOCOL[cat].capabilities.some(k => capabilities.find(c => c.key === k)?.verification !== 'verified'))
}

function codeConflict(db: DemoDB, code: string, excludeAppId?: string, excludeFacilityId?: string): string | undefined {
  const norm = code.trim().toUpperCase()
  const exApp = excludeAppId ? db.applications.find(a => a.id === excludeAppId) : undefined
  const exFac = excludeFacilityId ?? exApp?.facilityId
  const f = db.facilities.find(x => x.registrationCode.toUpperCase() === norm && x.id !== exFac)
  if (f) return `Already registered to ${f.name}`
  const a = db.applications.find(x => x.payload.basics.registrationCode.toUpperCase() === norm && x.id !== excludeAppId && x.status !== 'rejected' && (!exFac || x.facilityId !== exFac))
  if (a) return `Used by application ${a.reference}`
  return undefined
}

// ---------------------------------------------------------------- API

export const demoApi: TibaApi = {
  mode: 'demo',

  async login(email, password) {
    await net()
    const db = load()
    const user = db.users.find(u => u.email.toLowerCase() === email.trim().toLowerCase())
    if (!user || password !== DEMO_PASSWORD) throw new ApiError(401, 'Incorrect email or password.')
    if (user.status !== 'active') throw new ApiError(403, 'This account is not active. Contact your system administrator.')
    if (!COUNTY_ROLES.includes(user.role)) throw new ApiError(403, 'Facility accounts use the TibaReady Android app. This dashboard is for county administration roles.')
    const expiresAt = new Date(Date.now() + 8 * 3_600_000).toISOString()
    sessionStorage.setItem(SESSION_KEY, JSON.stringify({ userId: user.id, expiresAt }))
    user.lastLoginAt = now()
    const c = ctx()
    audit(c, 'session', user.id, 'login')
    commit(db, 'users')
    return { token: `demo.${user.id}`, user: clone(user), county: clone(c.county), permissions: [...c.perms], expiresAt }
  },

  async logout() {
    try { const c = ctx(); audit(c, 'session', c.user.id, 'logout'); persist(c.db) } catch { /* already gone */ }
    sessionStorage.removeItem(SESSION_KEY)
  },

  async restoreSession(): Promise<Session | null> {
    try {
      const c = ctx()
      const { expiresAt } = JSON.parse(sessionStorage.getItem(SESSION_KEY)!)
      return { token: `demo.${c.user.id}`, user: clone(c.user), county: clone(c.county), permissions: [...c.perms], expiresAt }
    } catch { return null }
  },

  async ping() { await net(); return { serverTime: now() } },

  subscribe(fn) { listeners.add(fn); return () => { listeners.delete(fn) } },

  async getSnapshot() {
    await net()
    const c = ctx()
    need(c, 'facilities:read')
    sweep(c.db); persist(c.db)
    const cid = c.county.id
    const facilities = c.db.facilities.filter(f => f.countyId === cid)
    const fids = new Set(facilities.map(f => f.id))
    const canRefs = c.perms.has('referrals:read')
    const referrals = canRefs ? c.db.referrals.filter(r => referralInCounty(c.db, r, cid)).map(r => ({ ...r, clinical: null })) : []
    const rids = new Set(referrals.map(r => r.id))
    const fullUsers = c.perms.has('users:read')
    return clone({
      facilities,
      readiness: c.db.readiness.filter(r => fids.has(r.facilityId)),
      referrals,
      decisions: c.db.decisions.filter(d => rids.has(d.referralId)),
      escalations: c.db.escalations.filter(e => rids.has(e.referralId)),
      users: c.db.users.filter(u => u.countyId === cid).map(u => fullUsers ? u : { ...u, email: '', phone: undefined, lastLoginAt: undefined }),
      settings: c.settings,
      serverTime: now(),
    })
  },

  async getReferral(id) {
    await net()
    const c = ctx()
    need(c, 'referrals:read')
    const r = getRef(c, id)
    const canClinical = c.perms.has('clinical:read')
    if (canClinical) { audit(c, 'referral', r.id, 'clinical_record_viewed'); persist(c.db) }
    return clone({
      referral: { ...r, clinical: canClinical ? r.clinical : null },
      events: c.db.events.filter(e => e.referralId === id).sort((a, b) => a.at.localeCompare(b.at)),
      decisions: c.db.decisions.filter(d => d.referralId === id),
      notes: c.perms.has('referrals:coordinate') || c.perms.has('escalations:manage') || canClinical ? c.db.notes.filter(n => n.referralId === id) : [],
      escalations: c.db.escalations.filter(e => e.referralId === id),
    })
  },

  async getFacility(id): Promise<FacilityDetail> {
    await net()
    const c = ctx()
    need(c, 'facilities:read')
    const facility = getFac(c, id)
    return clone({
      facility,
      readinessHistory: c.db.readinessHistory.filter(r => r.facilityId === id).sort((a, b) => b.updatedAt.localeCompare(a.updatedAt)),
      audit: c.perms.has('audit:read') || c.perms.has('facilities:edit') ? c.db.audit.filter(a => a.entityType === 'facility' && a.entityId === id) : [],
      application: c.db.applications.find(a => a.facilityId === id || a.id === facility.applicationId),
    })
  },

  async listReadinessHistory({ facilityId, resource, from }) {
    await net()
    const c = ctx()
    need(c, 'readiness:read')
    const fids = new Set(c.db.facilities.filter(f => f.countyId === c.county.id).map(f => f.id))
    return clone(c.db.readinessHistory.filter(r => fids.has(r.facilityId) && (!facilityId || r.facilityId === facilityId) && (!resource || r.resource === resource) && (!from || r.updatedAt >= from)).sort((a, b) => b.updatedAt.localeCompare(a.updatedAt)))
  },

  // -------------------------------------------------------------- applications

  async listApplications() {
    await net()
    const c = ctx()
    need(c, 'facilities:read')
    return clone(c.db.applications.filter(a => a.payload.basics.countyId === c.county.id).sort((a, b) => (b.submittedAt ?? b.createdAt).localeCompare(a.submittedAt ?? a.createdAt)))
  },

  async getApplication(id) {
    await net()
    const c = ctx()
    need(c, 'facilities:read')
    return clone(getApp(c, id))
  },

  async checkRegistrationCode(code, excludeApplicationId) {
    await net()
    const c = ctx()
    const conflict = codeConflict(c.db, code, excludeApplicationId)
    return { available: !conflict, conflict }
  },

  async saveApplication({ id, payload, submit }) {
    await net()
    const c = ctx()
    need(c, 'facilities:register')
    if (payload.basics.countyId !== c.county.id) throw new ApiError(403, 'You can only register facilities in your own county.')
    const conflict = codeConflict(c.db, payload.basics.registrationCode, id)
    if (conflict) throw new ApiError(409, `Registration code is not unique: ${conflict}.`)
    // Declaring a capability never verifies it: verification only happens during review.
    const existing = id ? getApp(c, id) : undefined
    const prevCaps = existing?.payload.capabilities ?? []
    payload = clone(payload)
    payload.capabilities = payload.capabilities.map(cap => {
      const prev = prevCaps.find(p => p.key === cap.key)
      return prev && prev.declared === cap.declared && prev.verification !== 'unverified'
        ? { ...prev, notes: cap.notes }
        : { key: cap.key, declared: cap.declared, verification: 'unverified', notes: cap.notes }
    })
    const t = now()
    let app: FacilityApplication
    if (existing) {
      if (!['draft', 'info_required'].includes(existing.status)) throw new ApiError(409, `An application in status "${existing.status}" cannot be edited.`)
      const prevStatus = existing.status
      existing.payload = payload
      existing.updatedAt = t
      existing.history.push({ id: newId('h'), at: t, by: c.user.id, action: 'updated' })
      if (submit) {
        existing.status = 'submitted'; existing.submittedAt = t
        existing.history.push({ id: newId('h'), at: t, by: c.user.id, action: 'submitted', previousStatus: prevStatus, newStatus: 'submitted' })
      }
      app = existing
      audit(c, 'application', app.id, submit ? 'application_submitted' : 'application_updated', prevStatus, app.status)
    } else {
      app = {
        id: newId('app'), reference: nextRef(c.db, 'application', 'FAC-APP', 4), source: 'county_registration',
        status: submit ? 'submitted' : 'draft', payload, submittedBy: c.user.id, submittedAt: submit ? t : undefined,
        history: [{ id: newId('h'), at: t, by: c.user.id, action: 'created', newStatus: 'draft' }],
        createdAt: t, updatedAt: t,
      }
      if (submit) app.history.push({ id: newId('h'), at: t, by: c.user.id, action: 'submitted', previousStatus: 'draft', newStatus: 'submitted' })
      c.db.applications.push(app)
      audit(c, 'application', app.id, submit ? 'application_created_and_submitted' : 'application_draft_created', undefined, app.status)
    }
    if (submit) {
      // A pending facility record is created/updated; it is NOT eligible for referrals until approved.
      const fac = app.facilityId ? c.db.facilities.find(f => f.id === app.facilityId) : undefined
      const f = payloadToFacility(app.payload, fac)
      f.applicationId = app.id
      if (!fac) { c.db.facilities.push(f); app.facilityId = f.id } else Object.assign(fac, f)
      notify(c.db, c.county.id, 'application_needs_review', 'attention', 'Facility application awaiting verification', `${payload.basics.name} (${app.reference}) was submitted for verification.`, { applicationId: app.id, facilityId: app.facilityId })
    }
    commit(c.db, 'applications')
    return clone(app)
  },

  async reviewApplication(id, action: ApplicationAction, reason) {
    await net()
    const c = ctx()
    need(c, 'applications:review')
    const app = getApp(c, id)
    const prev = app.status
    const t = now()
    const fac = app.facilityId ? c.db.facilities.find(f => f.id === app.facilityId) : undefined
    const requireReason = (min: number, what: string) => { if (!reason || reason.trim().length < min) throw new ApiError(422, `${what} requires a reason of at least ${min} characters.`) }
    const decide = (next: FacilityApplication['status'], act: FacilityApplication['history'][number]['action']) => {
      app.status = next; app.updatedAt = t; app.reviewedBy = c.user.id; app.reviewedAt = t
      if (reason) app.reviewNotes = reason
      app.history.push({ id: newId('h'), at: t, by: c.user.id, action: act, previousStatus: prev, newStatus: next, reason })
      audit(c, 'application', app.id, `application_${act}`, prev, next, reason)
    }
    switch (action) {
      case 'note':
        requireReason(1, 'A review note')
        app.reviewNotes = reason
        app.history.push({ id: newId('h'), at: t, by: c.user.id, action: 'note', reason })
        audit(c, 'application', app.id, 'review_note_saved', undefined, undefined, reason)
        break
      case 'start_review':
        if (prev !== 'submitted') throw new ApiError(409, 'Only submitted applications can be moved to review.')
        decide('under_review', 'review_started')
        break
      case 'request_info':
        if (!['submitted', 'under_review'].includes(prev)) throw new ApiError(409, 'Additional information can only be requested for applications under review.')
        requireReason(10, 'Requesting information')
        decide('info_required', 'info_requested')
        break
      case 'reject':
        if (!['submitted', 'under_review', 'info_required'].includes(prev)) throw new ApiError(409, 'This application can no longer be rejected.')
        requireReason(10, 'Rejection')
        decide('rejected', 'rejected')
        if (fac) { audit(c, 'facility', fac.id, 'admin_status_changed', fac.adminStatus, 'rejected', reason); fac.adminStatus = 'rejected'; fac.updatedAt = t }
        notify(c.db, c.county.id, 'facility_rejected', 'info', 'Facility application rejected', `${app.payload.basics.name} (${app.reference}) was rejected.`, { applicationId: app.id, facilityId: fac?.id })
        break
      case 'approve': {
        if (!['submitted', 'under_review'].includes(prev)) throw new ApiError(409, 'Only applications under review can be approved.')
        const p = app.payload
        if (codeConflict(c.db, p.basics.registrationCode, app.id)) throw new ApiError(409, 'Registration code conflicts with another facility.')
        // Receiving categories are limited to those whose required capabilities were verified.
        const removed = categoriesMissingVerification(p.capabilities, p.participation.receivableCategories)
        p.participation.receivableCategories = p.participation.receivableCategories.filter(x => !removed.includes(x))
        if (!p.participation.receivableCategories.length) p.participation.canReceiveMaternal = p.participation.canReceive = p.participation.canReceive && false
        const note = [reason, removed.length ? `Receiving categories limited to verified capabilities (removed: ${removed.map(x => CATEGORY_LABEL[x]).join(', ')}).` : ''].filter(Boolean).join(' ')
        reason = note || undefined
        decide('approved', 'approved')
        const f = payloadToFacility(p, fac)
        f.adminStatus = 'active'; f.applicationId = app.id
        if (!fac) { c.db.facilities.push(f); app.facilityId = f.id } else Object.assign(fac, f)
        audit(c, 'facility', app.facilityId!, 'facility_approved_and_activated', prev === 'submitted' ? 'pending_verification' : fac?.adminStatus, 'active', reason)
        notify(c.db, c.county.id, 'facility_approved', 'info', 'Facility approved', `${p.basics.name} is now an active participant in the referral network.`, { applicationId: app.id, facilityId: app.facilityId })
        break
      }
    }
    commit(c.db, 'applications')
    return clone(app)
  },

  async verifyApplicationCapability(id, key, outcome, notes) {
    await net()
    const c = ctx()
    need(c, 'applications:review')
    const app = getApp(c, id)
    if (!['submitted', 'under_review'].includes(app.status)) throw new ApiError(409, 'Capabilities can only be verified while the application is under review.')
    const cap = app.payload.capabilities.find(x => x.key === key)
    if (!cap?.declared) throw new ApiError(422, 'Only declared capabilities can be verified.')
    const t = now()
    if (app.status === 'submitted') {
      app.history.push({ id: newId('h'), at: t, by: c.user.id, action: 'review_started', previousStatus: 'submitted', newStatus: 'under_review' })
      app.status = 'under_review'
    }
    const prev = cap.verification
    Object.assign(cap, { verification: outcome, verifiedAt: t, verifiedBy: c.user.id, notes: notes ?? cap.notes })
    app.history.push({ id: newId('h'), at: t, by: c.user.id, action: 'capability_verified', reason: `${key}: ${prev} → ${outcome}${notes ? ` — ${notes}` : ''}` })
    app.updatedAt = t
    const fac = app.facilityId ? c.db.facilities.find(f => f.id === app.facilityId) : undefined
    if (fac) fac.capabilities = clone(app.payload.capabilities)
    audit(c, 'application', app.id, 'capability_verification', { key, verification: prev }, { key, verification: outcome }, notes)
    commit(c.db, 'applications')
    return clone(app)
  },

  // -------------------------------------------------------------- facility profile

  async updateFacility(id, patch, reason) {
    await net()
    const c = ctx()
    need(c, 'facilities:edit')
    const f = getFac(c, id)
    const prev = { basics: { name: f.name, registrationCode: f.registrationCode, level: f.level, ownership: f.ownership, subCounty: f.subCounty, ward: f.ward, address: f.address, gps: f.gps, phone: f.phone, email: f.email }, contacts: f.contacts, participation: f.participation }
    if (patch.basics) {
      const { countyId: _ignored, ...b } = patch.basics
      if (b.registrationCode && codeConflict(c.db, b.registrationCode, undefined, f.id)) throw new ApiError(409, 'Registration code is already in use.')
      Object.assign(f, b)
    }
    if (patch.contacts) {
      if (!patch.contacts.length) throw new ApiError(422, 'At least one designated contact is required.')
      f.contacts = patch.contacts
    }
    if (patch.participation) {
      const missing = patch.participation.canReceive ? categoriesMissingVerification(f.capabilities, patch.participation.receivableCategories) : []
      if (missing.length) throw new ApiError(422, `Cannot enable receiving for categories without verified capabilities: ${missing.map(m => CATEGORY_LABEL[m]).join(', ')}.`)
      f.participation = patch.participation.canReceive ? patch.participation : { ...patch.participation, canReceiveMaternal: false, receivableCategories: [] }
    }
    f.updatedAt = now()
    audit(c, 'facility', f.id, 'facility_profile_updated', prev, patch, reason)
    commit(c.db, 'facilities')
    return clone(f)
  },

  async setFacilityStatus(id, status, reason) {
    await net()
    const c = ctx()
    need(c, 'facilities:status')
    const f = getFac(c, id)
    const allowed: Record<string, string[]> = { active: ['suspended', 'inactive'], suspended: ['active', 'inactive'], inactive: ['active'] }
    if (!allowed[f.adminStatus]?.includes(status)) throw new ApiError(409, `Cannot change status from ${f.adminStatus} to ${status}. Pending and rejected facilities are managed through the application workflow.`)
    if (!reason || reason.trim().length < 10) throw new ApiError(422, 'A reason of at least 10 characters is required.')
    const prev = f.adminStatus
    f.adminStatus = status; f.updatedAt = now()
    audit(c, 'facility', f.id, 'admin_status_changed', prev, status, reason)
    notify(c.db, c.county.id, 'facility_status_changed', status === 'active' ? 'info' : 'attention', `Facility ${status === 'active' ? 'reactivated' : status}`, `${f.name}: ${prev} → ${status}. ${reason}`, { facilityId: f.id })
    commit(c.db, 'facilities')
    return clone(f)
  },

  async reviewFacilityCapability(id, key: CapabilityKey, outcome, notes, declared) {
    await net()
    const c = ctx()
    need(c, 'facilities:edit')
    const f = getFac(c, id)
    const cap = f.capabilities.find(x => x.key === key)!
    const prev = clone(cap)
    if (declared !== undefined) cap.declared = declared
    if (!cap.declared && outcome === 'verified') throw new ApiError(422, 'A capability must be declared before it can be verified.')
    if (declared !== undefined && declared !== prev.declared) {
      cap.verification = 'unverified'; cap.verifiedAt = undefined; cap.verifiedBy = undefined
    } else {
      Object.assign(cap, { verification: outcome, verifiedAt: now(), verifiedBy: c.user.id })
    }
    if (notes) cap.notes = notes
    // Categories depending on a no-longer-verified capability stop being receivable.
    const missing = categoriesMissingVerification(f.capabilities, f.participation.receivableCategories)
    if (missing.length) f.participation.receivableCategories = f.participation.receivableCategories.filter(x => !missing.includes(x))
    f.updatedAt = now()
    audit(c, 'facility', f.id, 'capability_review', prev, clone(cap), [notes, missing.length ? `Receiving disabled for: ${missing.join(', ')}` : ''].filter(Boolean).join(' '))
    commit(c.db, 'facilities')
    return clone(f)
  },

  // -------------------------------------------------------------- coordination

  async assignReferralCoordinator(referralId, userId) {
    await net()
    const c = ctx()
    need(c, 'referrals:coordinate')
    const r = getRef(c, referralId)
    const target = c.db.users.find(u => u.id === userId && u.countyId === c.county.id && u.role === 'county_referral_coordinator' && u.status === 'active')
    if (!target) throw new ApiError(422, 'Coordinator must be an active county referral coordinator.')
    const prev = r.assignedCoordinatorId
    r.assignedCoordinatorId = userId; r.updatedAt = now()
    event(c.db, r.id, 'coordinator_assigned', c.user.id, undefined, `Assigned to ${target.fullName}`)
    audit(c, 'referral', r.id, 'coordinator_assigned', prev, userId)
    commit(c.db, 'referrals')
  },

  async addCoordinationNote(referralId, note) {
    await net()
    const c = ctx()
    if (!c.perms.has('referrals:coordinate') && !c.perms.has('escalations:manage')) need(c, 'referrals:coordinate')
    const r = getRef(c, referralId)
    if (!note.text.trim()) throw new ApiError(422, 'Note text is required.')
    if (note.targetFacilityId) getFac(c, note.targetFacilityId)
    c.db.notes.push({ id: newId('note'), referralId, authorId: c.user.id, at: now(), ...note })
    event(c.db, r.id, note.kind === 'contact' ? 'facility_contacted' : 'note_added', c.user.id, note.targetFacilityId, note.kind === 'contact' ? `${note.channel ?? 'phone'}: ${note.text}` : note.kind === 'action' ? `Action: ${note.text}` : undefined)
    r.updatedAt = now()
    audit(c, 'referral', r.id, `coordination_${note.kind}`, undefined, { escalationId: note.escalationId, channel: note.channel })
    commit(c.db, 'referrals')
  },

  async setCoordinationStatus(referralId, status, note) {
    await net()
    const c = ctx()
    need(c, 'referrals:coordinate')
    const r = getRef(c, referralId)
    const prev = r.coordinationStatus
    if (prev === status) return
    r.coordinationStatus = status; r.updatedAt = now()
    event(c.db, r.id, status === 'closed' ? 'coordination_closed' : 'coordination_started', c.user.id, undefined, note)
    audit(c, 'referral', r.id, 'coordination_status', prev, status, note)
    commit(c.db, 'referrals')
  },

  async escalateReferral(referralId, reason, note) {
    await net()
    const c = ctx()
    need(c, 'escalations:manage')
    const r = getRef(c, referralId)
    if (['arrived', 'completed'].includes(r.status)) throw new ApiError(409, 'Arrived or completed referrals cannot be escalated.')
    if (c.db.escalations.some(e => e.referralId === r.id && !['resolved', 'closed'].includes(e.status))) throw new ApiError(409, 'This referral already has an open escalation.')
    if (!note.trim()) throw new ApiError(422, 'Escalation note is required.')
    const t = now()
    const e: Escalation = { id: newId('esc'), reference: nextRef(c.db, 'escalation', 'ESC', 4), referralId, reason, raisedBy: 'county', raisedByUserId: c.user.id, status: 'open', createdAt: t, updatedAt: t }
    c.db.escalations.push(e)
    if (['submitted', 'declined'].includes(r.status)) r.status = 'escalated'
    r.updatedAt = t
    event(c.db, r.id, 'escalated', c.user.id, undefined, note)
    c.db.notes.push({ id: newId('note'), referralId, escalationId: e.id, authorId: c.user.id, kind: 'note', text: note, at: t })
    audit(c, 'escalation', e.id, 'escalation_created', undefined, e, note)
    notify(c.db, c.county.id, 'escalation_created', 'critical', `New escalation ${e.reference}`, `${CATEGORY_LABEL[r.category]} referral ${r.reference} escalated by county.`, { referralId, escalationId: e.id })
    commit(c.db, 'escalations')
    return clone(e)
  },

  async assignEscalation(id, userId) {
    await net()
    const c = ctx()
    need(c, 'escalations:manage')
    const e = getEsc(c, id)
    if (['resolved', 'closed'].includes(e.status)) throw new ApiError(409, 'This escalation is already resolved.')
    const target = c.db.users.find(u => u.id === userId && u.countyId === c.county.id && u.role === 'county_referral_coordinator' && u.status === 'active')
    if (!target) throw new ApiError(422, 'Escalations can only be assigned to active county referral coordinators.')
    const prev = { assignedCoordinatorId: e.assignedCoordinatorId, status: e.status }
    e.assignedCoordinatorId = userId
    if (e.status === 'open') e.status = 'assigned'
    e.updatedAt = now()
    const r = getRef(c, e.referralId)
    r.assignedCoordinatorId = userId
    event(c.db, r.id, 'coordinator_assigned', c.user.id, undefined, `Escalation ${e.reference} assigned to ${target.fullName}`)
    audit(c, 'escalation', e.id, 'escalation_assigned', prev, { assignedCoordinatorId: userId, status: e.status })
    notify(c.db, c.county.id, 'escalation_assigned', 'info', `Escalation ${e.reference} assigned`, `Assigned to ${target.fullName}.`, { escalationId: e.id, referralId: r.id })
    commit(c.db, 'escalations')
    return clone(e)
  },

  async updateEscalation(id, { status, resolution, note }) {
    await net()
    const c = ctx()
    need(c, 'escalations:manage')
    const e = getEsc(c, id)
    const r = getRef(c, e.referralId)
    const prev = { status: e.status, resolution: e.resolution }
    if (e.status === 'closed') throw new ApiError(409, 'Closed escalations cannot be changed.')
    if (status === 'in_progress') {
      if (!e.assignedCoordinatorId) throw new ApiError(409, 'Assign a coordinator before starting work on the escalation.')
    } else if (status === 'resolved' || status === 'closed') {
      const res = resolution ?? e.resolution
      if (!res) throw new ApiError(422, 'A resolution category is required.')
      if (!note?.trim() && !e.resolutionNote) throw new ApiError(422, 'A resolution note is required.')
      if (res === 'receiving_facility_confirmed' && !c.db.decisions.some(d => d.referralId === r.id && d.decision === 'accepted')) {
        throw new ApiError(409, 'No receiving facility has explicitly accepted this referral. A facility must accept through the normal referral workflow before this resolution can be recorded.')
      }
      e.resolution = res
      if (note?.trim()) e.resolutionNote = note
      if (status === 'resolved' || !e.resolvedAt) e.resolvedAt = now()
    } else {
      throw new ApiError(422, 'Unsupported escalation status change.')
    }
    e.status = status; e.updatedAt = now()
    if (status === 'resolved') {
      event(c.db, r.id, 'escalation_resolved', c.user.id, undefined, `${e.reference}: ${resolution} — ${note ?? ''}`)
      notify(c.db, c.county.id, 'escalation_resolved', 'info', `Escalation ${e.reference} resolved`, `Resolution: ${(resolution ?? '').replace(/_/g, ' ')}.`, { escalationId: e.id, referralId: r.id })
    }
    if (note?.trim()) c.db.notes.push({ id: newId('note'), referralId: r.id, escalationId: e.id, authorId: c.user.id, kind: 'action', text: `[${status}] ${note}`, at: now() })
    audit(c, 'escalation', e.id, `escalation_${status}`, prev, { status, resolution: e.resolution }, note)
    commit(c.db, 'escalations')
    return clone(e)
  },

  // -------------------------------------------------------------- notifications

  async listNotifications() {
    await net()
    const c = ctx()
    sweep(c.db); persist(c.db)
    const appTypes: NotificationType[] = ['application_submitted', 'application_needs_review', 'facility_approved', 'facility_rejected', 'facility_status_changed']
    const canRefs = c.perms.has('referrals:read')
    return clone(c.db.notifications.filter(n => n.countyId === c.county.id && (canRefs || appTypes.includes(n.type) || n.type === 'readiness_stale')))
  },

  async markNotificationsRead(ids) {
    await net()
    const c = ctx()
    for (const n of c.db.notifications) if (ids.includes(n.id) && n.countyId === c.county.id && !n.readBy.includes(c.user.id)) n.readBy.push(c.user.id)
    commit(c.db, 'notifications')
  },

  // -------------------------------------------------------------- users

  async listUsers() {
    await net()
    const c = ctx()
    need(c, 'users:read')
    return clone(c.db.users.filter(u => u.countyId === c.county.id))
  },

  async inviteUser(input: InviteUserInput) {
    await net()
    const c = ctx()
    need(c, 'users:manage')
    validateRoleAssignment(c, input.role, input.facilityId)
    if (c.db.users.some(u => u.email.toLowerCase() === input.email.toLowerCase())) throw new ApiError(409, 'A user with this email already exists.')
    const user: User = { id: newId('usr'), fullName: input.fullName, email: input.email, designation: input.designation, role: input.role, countyId: c.county.id, facilityId: input.facilityId, status: 'invited', createdAt: now() }
    c.db.users.push(user)
    audit(c, 'user', user.id, 'user_invited', undefined, { role: user.role, facilityId: user.facilityId })
    commit(c.db, 'users')
    return clone(user)
  },

  async updateUser(id, patch, reason) {
    await net()
    const c = ctx()
    need(c, 'users:manage')
    const u = c.db.users.find(x => x.id === id && x.countyId === c.county.id)
    if (!u) throw new ApiError(404, 'User not found.')
    if (u.id === c.user.id && (patch.role || patch.status)) throw new ApiError(403, 'You cannot change your own role or account status.')
    if (COUNTY_ROLES.includes(u.role) && !c.perms.has('users:manage_county_roles')) throw new ApiError(403, 'Only system administrators can manage county-level accounts.')
    const role = patch.role ?? u.role
    const facilityId = patch.facilityId === null ? undefined : (patch.facilityId ?? u.facilityId)
    if (patch.role || patch.facilityId !== undefined || patch.status === 'active') validateRoleAssignment(c, role, facilityId)
    const prev = { role: u.role, facilityId: u.facilityId, status: u.status, designation: u.designation }
    Object.assign(u, { role, facilityId: COUNTY_ROLES.includes(role) ? undefined : facilityId }, patch.status ? { status: patch.status } : {}, patch.designation ? { designation: patch.designation } : {})
    audit(c, 'user', u.id, 'user_updated', prev, { role: u.role, facilityId: u.facilityId, status: u.status, designation: u.designation }, reason)
    commit(c.db, 'users')
    return clone(u)
  },

  // -------------------------------------------------------------- settings & audit

  async updateSettings(patch) {
    await net()
    const c = ctx()
    need(c, 'settings:manage')
    const s = c.settings
    const next = { ...s, ...patch }
    if (next.responseThresholdMinutes < 1 || next.criticalResponseThresholdMinutes <= next.responseThresholdMinutes) throw new ApiError(422, 'Critical threshold must be greater than the response threshold, and both must be positive.')
    if (next.readinessFreshnessHours < 1 || next.readinessFreshnessHours > 168) throw new ApiError(422, 'Readiness freshness must be between 1 and 168 hours.')
    if (next.multipleDeclineThreshold < 2) throw new ApiError(422, 'Multiple-decline threshold must be at least 2.')
    const prev = clone(s)
    Object.assign(s, patch, { updatedAt: now(), updatedBy: c.user.id })
    audit(c, 'settings', c.county.id, 'settings_updated', prev, clone(s))
    commit(c.db, 'settings')
    return clone(s)
  },

  async listAudit(q = {}) {
    await net()
    const c = ctx()
    need(c, 'audit:read')
    return clone(c.db.audit.filter(a => a.countyId === c.county.id && (!q.entityType || a.entityType === q.entityType) && (!q.entityId || a.entityId === q.entityId)).slice(0, q.limit ?? 500))
  },
}

function validateRoleAssignment(c: Ctx, role: User['role'], facilityId?: string) {
  if (COUNTY_ROLES.includes(role)) {
    if (!c.perms.has('users:manage_county_roles')) throw new ApiError(403, 'Only system administrators can assign county-level roles.')
    return
  }
  if (!facilityId) throw new ApiError(422, 'Facility personnel must be associated with a registered facility.')
  const f = getFac(c, facilityId)
  if (f.adminStatus !== 'active') throw new ApiError(409, `${f.name} is not an approved, active facility. Personnel can only be authorised for approved facilities.`)
}

// ---------------------------------------------------------------- Android simulator (demo only)

function asFacilityUser(db: DemoDB, facilityId: string): User {
  const u = db.users.find(x => x.facilityId === facilityId && x.status === 'active')
  if (!u) throw new ApiError(409, 'No active personnel account at this facility.')
  return u
}
function sysCtx(db: DemoDB, user: User): Ctx {
  const county = db.counties.find(c => c.id === user.countyId)!
  return { db, user, county, perms: new Set(), settings: db.settings.find(s => s.countyId === county.id)! }
}

export const demoSimulator: AndroidSimulator = {
  async createReferral({ referringFacilityId, category, presentingComplaint }) {
    await delay()
    const db = load()
    const f = db.facilities.find(x => x.id === referringFacilityId)
    if (!f || f.adminStatus !== 'active' || !f.participation.canInitiate) throw new ApiError(409, 'Facility is not authorised to initiate referrals.')
    const user = asFacilityUser(db, f.id)
    const t = now()
    const seq = nextRef(db, 'referral', 'TR')
    const id = newId('ref')
    db.referrals.push({
      id, reference: seq, patientRef: `PT-${Math.floor(10000 + Math.random() * 89999)}`, category, referringFacilityId: f.id,
      requiredResources: CATEGORY_PROTOCOL[category].resources, status: 'submitted', coordinationStatus: 'none',
      clinical: {
        presentingComplaint, relevantHistory: 'Synthetic patient. P1+0, term delivery at referring facility.',
        observations: [{ label: 'Blood pressure', value: '88/56 mmHg', recordedAt: t }, { label: 'Pulse', value: '122 bpm', recordedAt: t }],
        interventions: ['Oxytocin infusion', 'IV fluids via two large-bore lines', 'Uterine massage'],
        originalNotes: `${presentingComplaint}. bp 88/56 p122. oxytocin + fluids started. need blood + theatre. (SYNTHETIC)`,
        aiStructuredNotes: { text: `Presenting problem: ${presentingComplaint}.\nObservations: BP 88/56 mmHg; pulse 122 bpm.\nInterventions recorded: oxytocin infusion; IV fluids; uterine massage.\nResources requested: blood, theatre.`, generatedAt: t, confirmedByClinician: false },
      },
      createdBy: user.id, createdAt: t, submittedAt: t, updatedAt: t,
    })
    event(db, id, 'created', user.id, f.id)
    event(db, id, 'submitted', user.id, f.id)
    commit(db, 'referrals')
    return id
  },

  async sendToFacility(referralId, facilityId) {
    await delay()
    const db = load()
    const r = db.referrals.find(x => x.id === referralId)!
    if (!['submitted', 'declined', 'escalated'].includes(r.status)) throw new ApiError(409, `Cannot route a referral in status ${r.status}.`)
    const f = db.facilities.find(x => x.id === facilityId)!
    const s = db.settings.find(x => x.countyId === f.countyId)!
    const elig = checkEligibility(f, r.category, db.readiness, s)
    if (!elig.eligible) throw new ApiError(422, `${f.name} is not eligible: ${elig.checks.filter(c => !c.ok).map(c => c.label).join('; ')}.`)
    if (db.decisions.some(d => d.referralId === r.id && d.facilityId === f.id)) throw new ApiError(409, 'This facility has already decided on this referral.')
    r.receivingFacilityId = f.id; r.status = 'awaiting_response'; r.updatedAt = now()
    event(db, r.id, 'facility_notified', r.createdBy, f.id)
    commit(db, 'referrals')
  },

  async decide(referralId, decision, reason, note) {
    await delay()
    const db = load()
    const r = db.referrals.find(x => x.id === referralId)!
    if (r.status !== 'awaiting_response' || !r.receivingFacilityId) throw new ApiError(409, 'Referral is not awaiting a response.')
    if (decision === 'declined' && !reason) throw new ApiError(422, 'A decline reason is required.')
    const f = db.facilities.find(x => x.id === r.receivingFacilityId)!
    const user = asFacilityUser(db, f.id)
    const t = now()
    const snap: Record<string, string> = {}
    const s = db.settings.find(x => x.countyId === f.countyId)!
    for (const res of RESOURCES) {
      const rec = db.readiness.find(x => x.facilityId === f.id && x.resource === res)
      snap[res] = !rec || isStale(rec, s) ? 'unknown' : rec.status
    }
    db.decisions.push({ id: newId('dec'), referralId, facilityId: f.id, decision, reason, reasonNote: note, decidedBy: user.id, at: t, readinessSnapshot: snap as never })
    event(db, r.id, 'reviewed', user.id, f.id)
    event(db, r.id, decision, user.id, f.id, reason ? `Reason: ${DECLINE_REASON_LABEL[reason]}${note ? ` — ${note}` : ''}` : note)
    r.firstResponseAt ??= t
    r.updatedAt = t
    if (decision === 'accepted') { r.status = 'accepted'; r.acceptedAt = t }
    else {
      r.status = 'declined'
      const declines = db.decisions.filter(d => d.referralId === r.id && d.decision === 'declined').length
      const hasOpen = db.escalations.some(e => e.referralId === r.id && !['resolved', 'closed'].includes(e.status))
      if (declines >= s.multipleDeclineThreshold) {
        notify(db, f.countyId, 'multiple_declines', 'high', `Referral ${r.reference} declined by ${declines} facilities`, `Latest: ${f.name} — ${DECLINE_REASON_LABEL[reason!]}.`, { referralId: r.id }, `multidecline:${r.id}:${declines}`)
        if (!hasOpen) {
          const e: Escalation = { id: newId('esc'), reference: nextRef(db, 'escalation', 'ESC', 4), referralId: r.id, reason: 'multiple_declines', raisedBy: 'system', status: 'open', createdAt: t, updatedAt: t }
          db.escalations.push(e)
          r.status = 'escalated'
          event(db, r.id, 'escalated', undefined, undefined, `Automatically escalated: declined by ${declines} facilities`)
          notify(db, f.countyId, 'escalation_created', 'critical', `New escalation ${e.reference}`, `${CATEGORY_LABEL[r.category]} referral ${r.reference} declined by ${declines} facilities.`, { referralId: r.id, escalationId: e.id })
        }
      }
      const eligible = db.facilities.filter(x => x.id !== r.referringFacilityId && !db.decisions.some(d => d.referralId === r.id && d.facilityId === x.id) && checkEligibility(x, r.category, db.readiness, s).eligible)
      if (!eligible.length) notify(db, f.countyId, 'no_eligible_facility', 'critical', `No eligible facility for ${r.reference}`, 'No remaining facility meets the matching rules for this referral.', { referralId: r.id }, `noelig:${r.id}:${t}`)
    }
    audit(sysCtx(db, user), 'referral', r.id, `referral_${decision}`, undefined, { facilityId: f.id, reason })
    commit(db, 'referrals')
  },

  async recordProgress(referralId, step) {
    await delay()
    const db = load()
    const r = db.referrals.find(x => x.id === referralId)!
    const from: Record<typeof step, Referral['status'][]> = { transferred: ['accepted'], in_transit: ['transferred'], arrived: ['transferred', 'in_transit'], completed: ['arrived'] }
    if (!from[step].includes(r.status)) throw new ApiError(409, `Cannot record "${step}" while referral is ${r.status}.`)
    const actorFac = step === 'arrived' || step === 'completed' ? r.receivingFacilityId! : r.referringFacilityId
    const user = asFacilityUser(db, actorFac)
    const t = now()
    r.status = step; r.updatedAt = t
    if (step === 'transferred') r.transferredAt = t
    if (step === 'arrived') r.arrivedAt = t
    if (step === 'completed') r.completedAt = t
    event(db, r.id, step, user.id, actorFac)
    commit(db, 'referrals')
  },

  async raiseEscalation(referralId, reason, note) {
    await delay()
    const db = load()
    const r = db.referrals.find(x => x.id === referralId)!
    if (db.escalations.some(e => e.referralId === r.id && !['resolved', 'closed'].includes(e.status))) throw new ApiError(409, 'Referral already has an open escalation.')
    const user = asFacilityUser(db, r.referringFacilityId)
    const t = now()
    const e: Escalation = { id: newId('esc'), reference: nextRef(db, 'escalation', 'ESC', 4), referralId, reason, raisedBy: 'referring_facility', raisedByUserId: user.id, status: 'open', createdAt: t, updatedAt: t }
    db.escalations.push(e)
    if (['submitted', 'declined'].includes(r.status)) r.status = 'escalated'
    r.updatedAt = t
    event(db, r.id, 'escalated', user.id, r.referringFacilityId, note)
    const countyId = db.facilities.find(f => f.id === r.referringFacilityId)!.countyId
    notify(db, countyId, 'escalation_created', 'critical', `Escalation ${e.reference} from referring facility`, note, { referralId, escalationId: e.id })
    commit(db, 'escalations')
  },

  async updateReadiness(facilityId, resource, status, note) {
    await delay()
    const db = load()
    const f = db.facilities.find(x => x.id === facilityId)!
    if (f.adminStatus !== 'active') throw new ApiError(409, 'Only active facilities can report readiness.')
    const user = asFacilityUser(db, facilityId)
    const t = now()
    let rec = db.readiness.find(x => x.facilityId === facilityId && x.resource === resource)
    const prev = rec ? { status: rec.status, updatedAt: rec.updatedAt } : undefined
    if (!rec) { rec = { id: newId('rd'), facilityId, resource, status, updatedAt: t, updatedBy: user.id }; db.readiness.push(rec) }
    Object.assign(rec, { status, note, updatedAt: t, updatedBy: user.id })
    db.readinessHistory.push({ ...rec, id: newId('rh') } as ReadinessRecord)
    audit(sysCtx(db, user), 'readiness', rec.id, 'readiness_updated', prev, { status })
    commit(db, 'readiness')
  },

  async submitOnboardingApplication(payload) {
    await delay()
    const db = load()
    if (codeConflict(db, payload.basics.registrationCode)) throw new ApiError(409, 'Registration code already in use.')
    const t = now()
    const app: FacilityApplication = {
      id: newId('app'), reference: nextRef(db, 'application', 'FAC-APP', 4), source: 'facility_onboarding', status: 'submitted',
      payload: { ...payload, capabilities: payload.capabilities.map(c => ({ key: c.key, declared: c.declared, verification: 'unverified' })) },
      submittedBy: 'external:onboarding-portal', submittedAt: t,
      history: [{ id: newId('h'), at: t, by: 'external:onboarding-portal', action: 'submitted', previousStatus: 'draft', newStatus: 'submitted' }],
      createdAt: t, updatedAt: t,
    }
    const f = payloadToFacility(app.payload)
    f.applicationId = app.id; app.facilityId = f.id
    db.facilities.push(f); db.applications.push(app)
    notify(db, payload.basics.countyId, 'application_submitted', 'attention', 'New facility application', `${payload.basics.name} applied to join the referral network.`, { applicationId: app.id, facilityId: f.id })
    commit(db, 'applications')
    return app.id
  },

  async acceptInvitation(userId) {
    await delay()
    const db = load()
    const u = db.users.find(x => x.id === userId)
    if (!u || u.status !== 'invited') throw new ApiError(409, 'No pending invitation for this user.')
    const f = u.facilityId ? db.facilities.find(x => x.id === u.facilityId) : undefined
    if (u.facilityId && f?.adminStatus !== 'active') throw new ApiError(409, 'The facility is not active; the invitation cannot be accepted.')
    u.status = 'active'
    audit(sysCtx(db, u), 'user', u.id, 'invitation_accepted', 'invited', 'active')
    commit(db, 'users')
  },

  setOffline(offline) {
    if (offline) localStorage.setItem(OFFLINE_KEY, '1'); else localStorage.removeItem(OFFLINE_KEY)
    channel?.postMessage('connection'); listeners.forEach(l => l('connection'))
  },
  isOffline: () => localStorage.getItem(OFFLINE_KEY) === '1',
  reset() {
    cache = buildSeed(); persist(cache)
    localStorage.removeItem(OFFLINE_KEY)
    channel?.postMessage('reset'); listeners.forEach(l => l('reset'))
  },
}

/** Read-only peek for the simulator page (it plays the Android app, which has its own data access). */
export function simulatorView() {
  const db = load()
  return clone({ facilities: db.facilities, referrals: db.referrals.map(r => ({ ...r, clinical: null })), readiness: db.readiness, settings: db.settings, decisions: db.decisions, escalations: db.escalations, invited: db.users.filter(u => u.status === 'invited' && u.facilityId).map(u => ({ id: u.id, fullName: u.fullName, facilityId: u.facilityId })) })
}
