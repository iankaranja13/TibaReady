/**
 * TibaApi implementation backed by the Django REST API described in docs/api-contract.md.
 * Authorisation and county scoping are enforced by the server; nothing here is a security boundary.
 * Operations the backend does not implement reject with an explicit ApiError(501) instead of faking success.
 */
import { ApiError, COUNTY_ROLE_SET, type ApplicationAction, type FacilityDetail, type Overview, type TibaApi } from '../client'
import type {
  AdminSettings, AppNotification, ApplicationPayload, AuditEntry, CapabilityKey, Escalation, Facility, FacilityApplication,
  ReadinessRecord, ReferralDetail, Session, Snapshot, User,
} from '../types'
import { download, get, getAll, jwtExpiry, patch, post, tokenStore } from './httpClient'
import * as M from './maps'

const unsupported = (what: string): never => {
  throw new ApiError(501, `${what} is not supported by the TibaReady backend yet.`, 'not_supported')
}

// ------------------------------------------------------------------ session state

let session: Session | null = null
const people = new Map<string, User>()          // known users, harvested from names the API returns
let settingsCache: { at: number; value: AdminSettings } | null = null

const isAdmin = (r: string) => r === 'county_health_administrator' || r === 'system_administrator'

async function buildSession(): Promise<Session> {
  const me = await get<M.DUser & { permissions?: string[] }>('/auth/me/')
  const user = M.toUser(me)
  if (!COUNTY_ROLE_SET.has(user.role as never) || !me.county) {
    tokenStore.clear()
    throw new ApiError(403, 'This dashboard is for county administration accounts only.', 'not_county_user')
  }
  const tokens = tokenStore.get()
  // Sub-counties are not a county field in the API; they are derived from the facility list on each snapshot.
  session = {
    token: tokens?.access ?? '', user, county: M.toCounty(me.county, me.county_name ?? 'County', session?.county.id === me.county ? session.county.subCounties : []),
    permissions: M.sessionPermissions(user.role), expiresAt: jwtExpiry(tokens?.access ?? ''),
  }
  people.set(user.id, user)
  return session
}

const needSession = (): Session => {
  if (!session) throw new ApiError(401, 'Please sign in.')
  return session
}
const countyId = () => needSession().county.id

// ------------------------------------------------------------------ helpers

const iso = (d: Date) => d.toISOString()

async function loadSettings(): Promise<AdminSettings> {
  if (settingsCache && Date.now() - settingsCache.at < 60_000) return settingsCache.value
  const ov = await get<M.DOverview>('/dashboard/overview/')
  const s = ov.settings
  const value: AdminSettings = {
    countyId: countyId(), responseThresholdMinutes: s.response_threshold_minutes,
    criticalResponseThresholdMinutes: s.critical_response_threshold_minutes,
    readinessFreshnessHours: s.readiness_freshness_hours, multipleDeclineThreshold: s.multiple_decline_threshold,
    updatedAt: ov.generated_at,
  }
  settingsCache = { at: Date.now(), value }
  return value
}

/** Names appear on events, decisions, notes and readiness updates; keep them so labels never fall back to "System". */
function remember(id: string | null | undefined, name: string | undefined) {
  if (id && name && !people.has(id)) people.set(id, M.namedUser(id, name, session?.county.id ?? ''))
}

async function allUsers(): Promise<User[]> {
  const admin = isAdmin(needSession().user.role)
  const rows = await getAll<M.DUser>('/users/', admin ? {} : { assignable: 1 })
  const users = rows.map(u => M.toUser(u, countyId()))
  users.forEach(u => people.set(u.id, u))
  return users
}

async function escalationsFor(referralId?: string) {
  return getAll<M.DEscalation>('/escalations/', referralId ? { referral: referralId } : {})
}

async function applications(): Promise<FacilityApplication[]> {
  return (await getAll<M.DApplication>('/facilities/applications/')).map(M.toApplication)
}

async function applicationOf(id: string) {
  const a = (await applications()).find(x => x.id === id)
  return a ?? (() => { throw new ApiError(404, 'Application not found.') })()
}

function facilityBody(p: { basics?: Partial<ApplicationPayload['basics']>; participation?: ApplicationPayload['participation'] }) {
  const b = p.basics, o: Record<string, unknown> = {}
  if (b) {
    if (b.name !== undefined) o.name = b.name
    if (b.level !== undefined) o.level = b.level
    if (b.ownership !== undefined) o.facility_type = b.ownership
    if (b.subCounty !== undefined) o.sub_county = b.subCounty
    if (b.ward !== undefined) o.ward = b.ward
    if (b.address !== undefined) o.physical_address = b.address
    if (b.phone !== undefined) o.phone = b.phone
    if (b.email !== undefined) o.email = b.email
    if (b.gps) { o.latitude = b.gps.lat.toFixed(6); o.longitude = b.gps.lng.toFixed(6) }
  }
  const part = p.participation
  if (part) {
    o.can_initiate_referrals = part.canInitiate
    o.can_receive_referrals = part.canReceive
    o.can_receive_maternal_emergencies = part.canReceiveMaternal
    o.accepted_emergency_categories = part.receivableCategories.map(M.categoryOut)
  }
  return o
}

const contactsBody = (cs: ApplicationPayload['contacts']) =>
  cs.map(c => ({ contact_role: (M.CONTACT_OUT as Record<string, string>)[c.role] ?? c.role, full_name: c.name, phone: c.phone, email: c.email ?? '' }))

// ------------------------------------------------------------------ the adapter

export const httpApi: TibaApi = {
  mode: 'http',

  async login(email, password) {
    const t = await post<{ access: string; refresh: string }>('/auth/login/', { email, password }, false)
    tokenStore.set(t)
    return buildSession()
  },
  async logout() { tokenStore.clear(); session = null; settingsCache = null; people.clear() },
  async restoreSession() {
    if (!tokenStore.get()) return null
    try { return await buildSession() } catch (e) {
      if (e instanceof ApiError && !e.isNetwork) { tokenStore.clear(); return null }
      throw e
    }
  },
  async ping() { await get('/auth/me/'); return { serverTime: iso(new Date()) } },
  subscribe() { return () => {} },          // no push channel in the API; the UI polls

  async getSnapshot(): Promise<Snapshot> {
    const [facilities, referrals, decisions, escalations, , settings] = await Promise.all([
      getAll<M.DFacility>('/facilities/', { expand: 'full' }),
      getAll<M.DReferral>('/referrals/'),
      getAll<M.DDecision>('/referrals/decisions/'),
      escalationsFor(),
      allUsers(),
      loadSettings(),
    ])
    decisions.forEach(d => remember(d.responsible_user, d.responsible_user_name))
    escalations.forEach(e => remember(e.assigned_coordinator, e.coordinator_name))
    const readiness = facilities.flatMap(M.toReadiness)
    const subs = [...new Set(facilities.map(f => f.sub_county).filter(Boolean))].sort()
    needSession().county.subCounties = subs
    return {
      facilities: facilities.map(M.toFacility), readiness, referrals: referrals.map(r => M.toReferral(r)),
      decisions: decisions.map(M.toDecision), escalations: escalations.map(M.toEscalation),
      users: [...people.values()], settings, serverTime: iso(new Date()),
    }
  },

  async getOverview(): Promise<Overview> {
    const o = await get<M.DOverview>('/dashboard/overview/')
    const k = o.kpis
    return {
      generatedAt: o.generated_at,
      kpi: { active: k.active, awaiting: k.awaiting_acceptance, accepted: k.accepted, transit: k.in_transit, escalated: k.escalated, facilities: k.active_facilities },
      attention: o.immediate_attention.map(a => ({ referralId: a.referral, reason: a.reason, severity: a.severity as Overview['attention'][number]['severity'] })),
    }
  },

  async exportReferralsCsv(q) { await download('/referrals/', { ...q, export: 'csv' }, 'referrals.csv') },
  async exportAnalyticsCsv(q) { await download('/analytics/', { ...q, export: 'csv' }, 'analytics.csv') },

  async getReferral(id): Promise<ReferralDetail> {
    const [d, esc] = await Promise.all([get<M.DReferral>(`/referrals/${id}/`), escalationsFor(id)])
    d.events?.forEach(e => remember(e.responsible_user, undefined))
    esc.forEach(e => { remember(e.assigned_coordinator, e.coordinator_name); e.notes?.forEach(n => remember(n.coordinator, n.coordinator_name)) })
    d.decisions?.forEach(x => remember(x.responsible_user, x.responsible_user_name))
    return M.toReferralDetail(d, esc)
  },

  async getFacility(id): Promise<FacilityDetail> {
    const [f, hist, apps] = await Promise.all([
      get<M.DFacility>(`/facilities/${id}/`),
      getAll<M.DReadinessHistory>('/facilities/readiness/history/', { facility: id }),
      applications().catch(() => [] as FacilityApplication[]),
    ])
    const audit = isAdmin(needSession().user.role)
      ? await getAll<M.DAudit>('/audit-logs/', { entity_id: id }).then(r => r.map(M.toAudit)).catch(() => [] as AuditEntry[])
      : []
    return { facility: M.toFacility(f), readinessHistory: hist.map(M.toReadinessHistory), audit, application: apps.find(a => a.facilityId === id) }
  },

  async listReadinessHistory(q): Promise<ReadinessRecord[]> {
    const rows = await getAll<M.DReadinessHistory>('/facilities/readiness/history/', {
      facility: q.facilityId, resource: q.resource ? M.resourceOut(q.resource) : undefined, from: q.from,
    })
    return rows.map(M.toReadinessHistory)
  },

  listApplications: applications,
  getApplication: applicationOf,

  async checkRegistrationCode(code) {
    const rows = await getAll<M.DFacility>('/facilities/', { search: code })
    const hit = rows.find(f => f.registration_code.toLowerCase() === code.trim().toLowerCase())
    return hit ? { available: false, conflict: hit.name } : { available: true }
  },

  async saveApplication({ id, payload, submit }) {
    if (id) return unsupported('Editing an existing application')
    if (!submit) return unsupported('Saving a draft application')
    const b = payload.basics
    const created = await post<M.DApplication>('/facilities/applications/', {
      facility: {
        ...facilityBody(payload), registration_code: b.registrationCode, county: b.countyId || countyId(),
        contacts: contactsBody(payload.contacts),
        capabilities: payload.capabilities.filter(c => c.declared).map(c => ({ capability: M.capOut(c.key), declared: true })),
      },
      requested_services: payload.capabilities.filter(c => c.declared).map(c => M.capOut(c.key)),
      supporting_information: payload.supportingInfo ?? '',
    })
    return M.toApplication(created)
  },

  async reviewApplication(id, action: ApplicationAction, reason) {
    if (action === 'note') return unsupported('Adding a note to an application')
    const decision = { start_review: 'under_review', request_info: 'info_required', approve: 'approved', reject: 'rejected' }[action]
    const res = await post<M.DApplication>(`/facilities/applications/${id}/decision/`, { decision, reason: reason ?? '' })
    return M.toApplication(res)
  },

  async verifyApplicationCapability(id, key, outcome, notes) {
    const app = await applicationOf(id)
    await verify(app.facilityId!, key, outcome, notes)
    return applicationOf(id)
  },

  async updateFacility(id, p, reason) {
    const body: Record<string, unknown> = facilityBody(p)
    if (p.contacts) body.contacts = contactsBody(p.contacts)
    if (reason) body.status_reason = reason
    return M.toFacility(await patch<M.DFacility>(`/facilities/${id}/`, body))
  },
  async setFacilityStatus(id, status, reason) {
    return M.toFacility(await patch<M.DFacility>(`/facilities/${id}/`, { admin_status: status, status_reason: reason }))
  },
  async reviewFacilityCapability(id, key, outcome, notes, declared) {
    if (declared !== undefined) {
      const cur = M.toFacility(await get<M.DFacility>(`/facilities/${id}/`)).capabilities.find(c => c.key === key)
      if (cur && cur.declared !== declared) return unsupported('Changing a declared capability')
    }
    await verify(id, key, outcome, notes)
    return M.toFacility(await get<M.DFacility>(`/facilities/${id}/`))
  },

  async assignReferralCoordinator(referralId, userId) {
    const open = (await escalationsFor(referralId)).find(e => e.status === 'open' || e.status === 'assigned')
    if (!open) return unsupported('Assigning a coordinator to a referral without an open escalation')
    await post(`/escalations/${open.id}/assign/`, { coordinator: userId })
  },
  async addCoordinationNote(referralId, note) {
    const esc = note.escalationId ?? (await escalationsFor(referralId)).find(e => e.status !== 'closed' && e.status !== 'resolved')?.id
    if (!esc) return unsupported('Adding a coordination note to a referral without an open escalation')
    await post(`/escalations/${esc}/notes/`, { note: note.text, action_taken: note.kind === 'note' ? '' : note.kind })
  },
  async setCoordinationStatus() { return unsupported('Changing a referral coordination status') },
  async escalateReferral(referralId, reason, note) {
    await post(`/referrals/${referralId}/status/`, { status: 'escalated', escalation_reason: reason, notes: note })
    const e = (await escalationsFor(referralId)).sort((a, b) => b.created_at.localeCompare(a.created_at))[0]
    if (!e) throw new ApiError(502, 'The referral was escalated but no escalation record was returned.')
    return M.toEscalation(e)
  },

  async assignEscalation(id, userId) {
    return M.toEscalation(await post<M.DEscalation>(`/escalations/${id}/assign/`, { coordinator: userId }))
  },
  async updateEscalation(id, input): Promise<Escalation> {
    if (input.status === 'in_progress') return unsupported('Marking an escalation in progress')
    if (input.status === 'resolved' || input.status === 'closed') {
      const category = input.resolution ? M.RESOLUTION_OUT[input.resolution] ?? input.resolution : undefined
      const e = await post<M.DEscalation>(`/escalations/${id}/resolve/`, { resolution_category: category, notes: input.note ?? '' })
      return M.toEscalation(e)
    }
    if (input.note) await post(`/escalations/${id}/notes/`, { note: input.note })
    const e = (await escalationsFor()).find(x => x.id === id)
    if (!e) throw new ApiError(404, 'Escalation not found.')
    return M.toEscalation(e)
  },

  async listNotifications(): Promise<AppNotification[]> {
    const s = needSession()
    return (await getAll<M.DNotification>('/notifications/')).map(n => M.toNotification(n, s.user.id, s.county.id))
  },
  async markNotificationsRead(ids) { await Promise.all(ids.map(id => post(`/notifications/${id}/read/`))) },

  listUsers: allUsers,
  async inviteUser() { return unsupported('Inviting users') },
  async updateUser() { return unsupported('Editing users') },
  async updateSettings() { return unsupported('Editing county settings') },

  async listAudit(q) {
    const rows = await getAll<M.DAudit>('/audit-logs/', {
      entity_type: q?.entityType ? M.ENTITY_OUT[q.entityType] : undefined, entity_id: q?.entityId,
    })
    const out = rows.map(M.toAudit)
    return q?.limit ? out.slice(0, q.limit) : out
  },
}

async function verify(facilityId: string, key: CapabilityKey, outcome: string, notes?: string) {
  const out = M.VERIFY_OUT[outcome as keyof typeof M.VERIFY_OUT]
  if (!out) return unsupported(`Marking a capability "${outcome}"`)
  let capId = M.capabilityId(facilityId, key)
  if (!capId) { M.toFacility(await get<M.DFacility>(`/facilities/${facilityId}/`)); capId = M.capabilityId(facilityId, key) }
  if (!capId) throw new ApiError(404, 'That capability has not been declared by the facility.')
  await post(`/facilities/${facilityId}/capabilities/${capId}/verify/`, { outcome: out, notes: notes ?? '' })
}

export type { Facility }
