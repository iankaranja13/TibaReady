/**
 * REST adapter for the shared TibaReady backend. Endpoints are specified in
 * docs/BACKEND_CONTRACT.md. This adapter never fabricates responses: any failure is
 * surfaced as an ApiError and shown to the user.
 */
import { ApiError, type TibaApi } from '@/api/client'
import type { Session } from '@/api/types'
import { config } from '@/config'

const TOKEN_KEY = 'tibaready.http.session'

function token(): string | null {
  const raw = sessionStorage.getItem(TOKEN_KEY)
  if (!raw) return null
  try {
    const s = JSON.parse(raw) as Session
    if (new Date(s.expiresAt).getTime() < Date.now()) { sessionStorage.removeItem(TOKEN_KEY); return null }
    return s.token
  } catch { return null }
}

async function req<T>(method: string, path: string, body?: unknown): Promise<T> {
  let res: Response
  try {
    const t = token()
    res = await fetch(`${config.apiBaseUrl}${path}`, {
      method,
      headers: { 'Content-Type': 'application/json', Accept: 'application/json', ...(t ? { Authorization: `Bearer ${t}` } : {}) },
      body: body === undefined ? undefined : JSON.stringify(body),
      credentials: 'omit',
    })
  } catch {
    throw new ApiError(0, 'Unable to reach the TibaReady server.')
  }
  if (res.status === 401) sessionStorage.removeItem(TOKEN_KEY)
  if (!res.ok) {
    let message = `Request failed (${res.status}).`
    let code: string | undefined
    try { const j = await res.json(); message = j.message ?? j.error ?? message; code = j.code } catch { /* non-JSON */ }
    throw new ApiError(res.status, message, code)
  }
  if (res.status === 204) return undefined as T
  return res.json() as Promise<T>
}

const qs = (o: Record<string, string | number | undefined>) => {
  const p = new URLSearchParams()
  for (const [k, v] of Object.entries(o)) if (v !== undefined && v !== '') p.set(k, String(v))
  const s = p.toString()
  return s ? `?${s}` : ''
}

export const httpApi: TibaApi = {
  mode: 'http',
  async login(email, password) {
    const s = await req<Session>('POST', '/auth/login', { email, password, client: 'county_dashboard' })
    sessionStorage.setItem(TOKEN_KEY, JSON.stringify(s))
    return s
  },
  async logout() {
    try { await req('POST', '/auth/logout') } finally { sessionStorage.removeItem(TOKEN_KEY) }
  },
  async restoreSession() {
    if (!token()) return null
    try {
      const s = await req<Session>('GET', '/auth/session')
      sessionStorage.setItem(TOKEN_KEY, JSON.stringify(s))
      return s
    } catch (e) {
      if (e instanceof ApiError && e.isAuth) return null
      throw e
    }
  },
  ping: () => req('GET', '/health'),
  subscribe(onChange) {
    // Server-Sent Events, if the backend provides them. Falls back silently to polling.
    // A short-lived single-use ticket is used instead of putting the bearer token in a URL.
    if (typeof EventSource === 'undefined' || !token()) return () => {}
    let es: EventSource | null = null
    let closed = false
    req<{ ticket: string }>('POST', '/county/events/ticket').then(({ ticket }) => {
      if (closed) return
      es = new EventSource(`${config.apiBaseUrl}/county/events/stream${qs({ ticket })}`)
      es.onmessage = e => onChange(String(e.data || 'change'))
      es.onerror = () => es?.close()
    }).catch(() => { /* no push channel: polling only */ })
    return () => { closed = true; es?.close() }
  },

  getSnapshot: () => req('GET', '/county/snapshot'),
  getReferral: id => req('GET', `/county/referrals/${encodeURIComponent(id)}`),
  getFacility: id => req('GET', `/county/facilities/${encodeURIComponent(id)}`),
  listReadinessHistory: q => req('GET', `/county/readiness/history${qs(q)}`),

  listApplications: () => req('GET', '/county/facility-applications'),
  getApplication: id => req('GET', `/county/facility-applications/${encodeURIComponent(id)}`),
  checkRegistrationCode: (code, excludeApplicationId) => req('GET', `/county/facilities/registration-code-availability${qs({ code, excludeApplicationId })}`),
  saveApplication: ({ id, payload, submit }) => id
    ? req('PUT', `/county/facility-applications/${encodeURIComponent(id)}`, { payload, submit })
    : req('POST', '/county/facility-applications', { payload, submit }),
  reviewApplication: (id, action, reason) => req('POST', `/county/facility-applications/${encodeURIComponent(id)}/review`, { action, reason }),
  verifyApplicationCapability: (id, key, outcome, notes) => req('POST', `/county/facility-applications/${encodeURIComponent(id)}/capabilities/${key}/verification`, { outcome, notes }),

  updateFacility: (id, patch, reason) => req('PATCH', `/county/facilities/${encodeURIComponent(id)}`, { ...patch, reason }),
  setFacilityStatus: (id, status, reason) => req('POST', `/county/facilities/${encodeURIComponent(id)}/status`, { status, reason }),
  reviewFacilityCapability: (id, key, outcome, notes, declared) => req('POST', `/county/facilities/${encodeURIComponent(id)}/capabilities/${key}/verification`, { outcome, notes, declared }),

  assignReferralCoordinator: (rid, userId) => req('POST', `/county/referrals/${encodeURIComponent(rid)}/coordinator`, { userId }),
  addCoordinationNote: (rid, note) => req('POST', `/county/referrals/${encodeURIComponent(rid)}/coordination-notes`, note),
  setCoordinationStatus: (rid, status, note) => req('POST', `/county/referrals/${encodeURIComponent(rid)}/coordination-status`, { status, note }),
  escalateReferral: (rid, reason, note) => req('POST', `/county/referrals/${encodeURIComponent(rid)}/escalations`, { reason, note }),

  assignEscalation: (id, userId) => req('POST', `/county/escalations/${encodeURIComponent(id)}/assign`, { userId }),
  updateEscalation: (id, input) => req('POST', `/county/escalations/${encodeURIComponent(id)}/status`, input),

  listNotifications: () => req('GET', '/county/notifications'),
  markNotificationsRead: ids => req('POST', '/county/notifications/read', { ids }),

  listUsers: () => req('GET', '/county/users'),
  inviteUser: input => req('POST', '/county/users/invitations', input),
  updateUser: (id, patch, reason) => req('PATCH', `/county/users/${encodeURIComponent(id)}`, { ...patch, reason }),

  updateSettings: patch => req('PATCH', '/county/settings', patch),
  listAudit: (q = {}) => req('GET', `/county/audit${qs(q)}`),
}
