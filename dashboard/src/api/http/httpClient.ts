/**
 * Authenticated fetch client for the Django REST API (SimpleJWT).
 *
 *  - login/refresh/me live under `${VITE_API_BASE_URL}/auth/`
 *  - every request carries `Authorization: Bearer <access token>`
 *  - a 401 triggers exactly one refresh (single-flight, shared by concurrent requests) and a retry;
 *    if the refresh token is rejected the session is dropped and the caller sees an auth ApiError
 *  - DRF error bodies ({detail}, {field: [msg]}) are flattened into one readable message
 *  - nothing is ever fabricated: failures surface as ApiError
 */
import { ApiError } from '@/api/client'
import { config } from '@/config'

const STORE = 'tibaready.http.tokens'

export interface Tokens { access: string; refresh: string }

export const tokenStore = {
  get(): Tokens | null {
    try { return JSON.parse(sessionStorage.getItem(STORE) ?? 'null') as Tokens | null } catch { return null }
  },
  set(t: Tokens) { sessionStorage.setItem(STORE, JSON.stringify(t)) },
  clear() { sessionStorage.removeItem(STORE) },
}

/** Decode the `exp` claim (seconds) of a JWT without verifying it; used only to show session expiry. */
export function jwtExpiry(token: string): string {
  try {
    const payload = JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))) as { exp?: number }
    if (payload.exp) return new Date(payload.exp * 1000).toISOString()
  } catch { /* fall through */ }
  return new Date(Date.now() + 30 * 60_000).toISOString()
}

type Query = Record<string, string | number | boolean | undefined | null>
const qs = (q?: Query) => {
  const p = new URLSearchParams()
  for (const [k, v] of Object.entries(q ?? {})) if (v !== undefined && v !== null && v !== '') p.set(k, String(v))
  const s = p.toString()
  return s ? `?${s}` : ''
}

/** Turn a DRF error body into a single message the UI can show as-is. */
export function describeError(body: unknown, status: number): { message: string; code?: string } {
  const flat = (v: unknown, path: string[] = []): string[] => {
    if (typeof v === 'string') return [path.length ? `${path.join(' ')}: ${v}` : v]
    if (Array.isArray(v)) return v.flatMap(x => flat(x, path))
    if (v && typeof v === 'object') {
      return Object.entries(v as Record<string, unknown>).flatMap(([k, x]) =>
        flat(x, ['detail', 'non_field_errors', 'code'].includes(k) ? path : [...path, k.replace(/_/g, ' ')]))
    }
    return []
  }
  const o = body as { detail?: unknown; code?: unknown } | null
  const code = typeof o?.code === 'string' ? o.code : undefined
  const parts = flat(body)
  const message = (typeof o?.detail === 'string' ? o.detail : parts.slice(0, 3).join(' · ')) || `Request failed (${status}).`
  return { message, code }
}

let refreshing: Promise<boolean> | null = null

async function refreshAccess(): Promise<boolean> {
  const t = tokenStore.get()
  if (!t) return false
  refreshing ??= (async () => {
    try {
      const res = await fetch(`${config.apiBaseUrl}/auth/refresh/`, {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ refresh: t.refresh }), credentials: 'omit',
      })
      if (!res.ok) { tokenStore.clear(); return false }
      const j = await res.json() as { access: string; refresh?: string }
      tokenStore.set({ access: j.access, refresh: j.refresh ?? t.refresh })
      return true
    } catch {
      throw new ApiError(0, 'Unable to reach the TibaReady server.')
    } finally {
      refreshing = null
    }
  })()
  return refreshing
}

interface Opts { body?: unknown; query?: Query; auth?: boolean }

async function send(method: string, url: string, opts: Opts, retried = false): Promise<Response> {
  const t = opts.auth === false ? null : tokenStore.get()
  let res: Response
  try {
    res = await fetch(url, {
      method,
      headers: {
        Accept: 'application/json',
        ...(opts.body !== undefined ? { 'Content-Type': 'application/json' } : {}),
        ...(t ? { Authorization: `Bearer ${t.access}` } : {}),
      },
      body: opts.body === undefined ? undefined : JSON.stringify(opts.body),
      credentials: 'omit',
    })
  } catch {
    throw new ApiError(0, 'Unable to reach the TibaReady server.')
  }
  if (res.status === 401 && t && !retried) {
    if (await refreshAccess()) return send(method, url, opts, true)
    throw new ApiError(401, 'Your session has expired. Please sign in again.')
  }
  if (!res.ok) {
    let body: unknown = null
    try { body = await res.json() } catch { /* non-JSON error page */ }
    const { message, code } = describeError(body, res.status)
    if (res.status === 401) tokenStore.clear()
    throw new ApiError(res.status, message, code)
  }
  return res
}

export async function request<T>(method: string, path: string, opts: Opts = {}): Promise<T> {
  const res = await send(method, `${config.apiBaseUrl}${path}${qs(opts.query)}`, opts)
  if (res.status === 204) return undefined as T
  return res.json() as Promise<T>
}

export const get = <T>(path: string, query?: Query) => request<T>('GET', path, { query })
export const post = <T>(path: string, body?: unknown, auth = true) => request<T>('POST', path, { body: body ?? {}, auth })
export const patch = <T>(path: string, body: unknown) => request<T>('PATCH', path, { body })

interface Page<T> { results: T[]; next: string | null }

/** Fetch every page of a DRF list endpoint (500 per page, hard cap of 10 pages = 5,000 rows). */
export async function getAll<T>(path: string, query: Query = {}): Promise<T[]> {
  const out: T[] = []
  let search = qs({ page_size: 500, ...query })
  for (let i = 0; i < 10; i++) {
    const res = await send('GET', `${config.apiBaseUrl}${path}${search}`, {})
    const page = await res.json() as Page<T> | T[]
    if (Array.isArray(page)) return page
    out.push(...page.results)
    if (!page.next) break
    search = new URL(page.next).search
  }
  return out
}

/** Download an authenticated file (the server generates CSV exports and audits each one). */
export async function download(path: string, query: Query, fallbackName: string): Promise<void> {
  const res = await send('GET', `${config.apiBaseUrl}${path}${qs(query)}`, {})
  const blob = await res.blob()
  const name = /filename="?([^";]+)"?/.exec(res.headers.get('Content-Disposition') ?? '')?.[1] ?? fallbackName
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url; a.download = name; a.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
