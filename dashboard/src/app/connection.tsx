import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { api, ApiError } from '@/api'
import { useAuth } from './auth'

export type ConnState = 'connected' | 'synchronising' | 'offline'
interface Conn { state: ConnState; lastSync: Date | null; error?: string }
const Ctx = createContext<Conn>({ state: 'synchronising', lastSync: null })

/**
 * Connection status is derived from REAL request outcomes only: "Connected" is shown
 * only after the backend has actually answered; any network failure flips to "Offline".
 */
export function ConnectionProvider({ children }: { children: ReactNode }) {
  const qc = useQueryClient()
  const { session, expire } = useAuth()
  const [conn, setConn] = useState<Conn>({ state: 'synchronising', lastSync: null })

  useEffect(() => {
    const cache = qc.getQueryCache()
    return cache.subscribe(ev => {
      if (ev.type !== 'updated') return
      const { action } = ev
      if (action.type === 'fetch') setConn(c => (c.state === 'offline' ? c : { ...c, state: 'synchronising' }))
      if (action.type === 'success') setConn({ state: 'connected', lastSync: new Date() })
      if (action.type === 'error') {
        const err = action.error
        if (err instanceof ApiError && err.isAuth) expire()
        else if (err instanceof ApiError && err.isNetwork) setConn(c => ({ ...c, state: 'offline', error: err.message }))
        else setConn(c => ({ ...c, state: c.lastSync ? 'connected' : 'synchronising' }))
      }
    })
  }, [qc, expire])

  // Heartbeat + realtime subscription
  useEffect(() => {
    if (!session) return
    let alive = true
    const beat = async () => {
      try { await api.ping(); if (alive) setConn(c => ({ state: 'connected', lastSync: c.state === 'offline' ? new Date() : c.lastSync ?? new Date() })) }
      catch (e) { if (alive && e instanceof ApiError && e.isNetwork) setConn(c => ({ ...c, state: 'offline', error: e.message })) }
    }
    beat()
    const t = setInterval(beat, 20_000)
    const unsub = api.subscribe(topic => {
      if (topic === 'connection') { beat(); return }
      qc.invalidateQueries()
    })
    return () => { alive = false; clearInterval(t); unsub() }
  }, [session, qc])

  // When coming back online, refetch everything.
  useEffect(() => { if (conn.state === 'connected') qc.invalidateQueries({ predicate: q => q.state.status === 'error' }) }, [conn.state, qc])

  return <Ctx.Provider value={conn}>{children}</Ctx.Provider>
}

export const useConnection = () => useContext(Ctx)
