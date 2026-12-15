import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { api, ApiError } from '@/api'
import type { Permission, Session } from '@/api/types'

interface AuthState {
  session: Session | null
  loading: boolean
  login(email: string, password: string): Promise<void>
  logout(): Promise<void>
  can(p: Permission): boolean
  expire(): void
}

const AuthCtx = createContext<AuthState | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(null)
  const [loading, setLoading] = useState(true)
  const qc = useQueryClient()

  useEffect(() => {
    api.restoreSession().then(setSession).catch(() => setSession(null)).finally(() => setLoading(false))
  }, [])

  const login = useCallback(async (email: string, password: string) => {
    const s = await api.login(email, password)
    qc.clear()
    setSession(s)
  }, [qc])

  const logout = useCallback(async () => {
    try { await api.logout() } finally { qc.clear(); setSession(null) }
  }, [qc])

  const expire = useCallback(() => { qc.clear(); setSession(null) }, [qc])
  const can = useCallback((p: Permission) => !!session?.permissions.includes(p), [session])

  return <AuthCtx.Provider value={{ session, loading, login, logout, can, expire }}>{children}</AuthCtx.Provider>
}

export function useAuth() {
  const v = useContext(AuthCtx)
  if (!v) throw new Error('useAuth outside AuthProvider')
  return v
}

export function useSession(): Session {
  const { session } = useAuth()
  if (!session) throw new ApiError(401, 'Not signed in')
  return session
}
