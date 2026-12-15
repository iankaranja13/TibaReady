import { useMutation, useQuery, useQueryClient, type QueryKey } from '@tanstack/react-query'
import { api } from '@/api'
import { config } from '@/config'
import type { ResourceKey } from '@/api/types'
import { useToast } from '@/components/Toast'

export const qk = {
  snapshot: ['snapshot'] as const,
  referral: (id: string) => ['referral', id] as const,
  facility: (id: string) => ['facility', id] as const,
  applications: ['applications'] as const,
  application: (id: string) => ['application', id] as const,
  notifications: ['notifications'] as const,
  users: ['users'] as const,
  audit: (q: object) => ['audit', q] as const,
  readinessHistory: (q: object) => ['readinessHistory', q] as const,
}

const live = { refetchInterval: config.pollIntervalMs, refetchIntervalInBackground: false }

export const useSnapshot = () => useQuery({ queryKey: qk.snapshot, queryFn: api.getSnapshot, ...live })
export const useOverview = () => useQuery({ queryKey: ['overview'], queryFn: () => api.getOverview!(), enabled: !!api.getOverview, ...live })
export const useReferral = (id: string) => useQuery({ queryKey: qk.referral(id), queryFn: () => api.getReferral(id), enabled: !!id, ...live })
export const useFacilityDetail = (id: string) => useQuery({ queryKey: qk.facility(id), queryFn: () => api.getFacility(id) })
export const useApplications = () => useQuery({ queryKey: qk.applications, queryFn: api.listApplications, ...live })
export const useApplication = (id: string) => useQuery({ queryKey: qk.application(id), queryFn: () => api.getApplication(id), enabled: !!id })
export const useNotifications = (enabled = true) => useQuery({ queryKey: qk.notifications, queryFn: api.listNotifications, enabled, ...live })
export const useUsers = (enabled = true) => useQuery({ queryKey: qk.users, queryFn: api.listUsers, enabled })
export const useAudit = (q: Parameters<typeof api.listAudit>[0], enabled = true) => useQuery({ queryKey: qk.audit(q ?? {}), queryFn: () => api.listAudit(q), enabled })
export const useReadinessHistory = (q: { facilityId?: string; resource?: ResourceKey; from?: string }) =>
  useQuery({ queryKey: qk.readinessHistory(q), queryFn: () => api.listReadinessHistory(q) })

/**
 * Mutation wrapper: shows success/error toasts and re-reads affected data from the server
 * (no optimistic updates — the UI only reflects what the backend confirmed).
 */
export function useAction<TArgs, TRes>(fn: (a: TArgs) => Promise<TRes>, opts: { success?: string | ((r: TRes) => string); invalidate?: QueryKey[] } = {}) {
  const qc = useQueryClient()
  const toast = useToast()
  return useMutation({
    mutationFn: fn,
    onSuccess: r => {
      if (opts.success) toast.success(typeof opts.success === 'function' ? opts.success(r) : opts.success)
      const keys = opts.invalidate ?? [[]]
      keys.forEach(k => qc.invalidateQueries({ queryKey: k }))
    },
    onError: (e: Error) => toast.error(e.message),
  })
}
