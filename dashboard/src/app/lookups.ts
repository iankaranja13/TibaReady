import { useMemo } from 'react'
import type { Facility, Snapshot, User } from '@/api/types'

export function useLookups(snap?: Snapshot) {
  return useMemo(() => {
    const facilities = new Map<string, Facility>((snap?.facilities ?? []).map(f => [f.id, f]))
    const users = new Map<string, User>((snap?.users ?? []).map(u => [u.id, u]))
    return {
      facilities,
      users,
      facName: (id?: string) => (id ? facilities.get(id)?.name ?? 'Unknown facility' : '—'),
      userName: (id?: string) => {
        if (!id) return '—'
        if (id.startsWith('external:')) return 'Facility onboarding portal'
        return users.get(id)?.fullName ?? 'System'
      },
      coordinators: (snap?.users ?? []).filter(u => u.role === 'county_referral_coordinator' && u.status === 'active'),
    }
  }, [snap])
}
