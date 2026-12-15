import type { Permission, Role } from '@/api/types'

/**
 * Role → permission matrix. The backend is the source of truth and MUST enforce these;
 * the dashboard only uses them to hide navigation and disable actions.
 */
export const ROLE_PERMISSIONS: Partial<Record<Role, Permission[]>> = {
  county_referral_coordinator: [
    'referrals:read', 'clinical:read', 'referrals:coordinate', 'escalations:manage',
    'facilities:read', 'readiness:read', 'analytics:read', 'reports:export', 'users:read',
  ],
  county_health_administrator: [
    'referrals:read', 'facilities:read', 'facilities:register', 'applications:review', 'facilities:edit',
    'facilities:status', 'readiness:read', 'analytics:read', 'reports:export', 'users:read', 'users:manage', 'audit:read',
  ],
  county_mnh_coordinator: [
    'referrals:read', 'clinical:read', 'facilities:read', 'readiness:read', 'analytics:read', 'reports:export',
  ],
  system_administrator: [
    'referrals:read', 'facilities:read', 'facilities:register', 'applications:review', 'facilities:edit',
    'facilities:status', 'readiness:read', 'analytics:read', 'users:read', 'users:manage',
    'users:manage_county_roles', 'settings:manage', 'audit:read',
  ],
}

export function permissionsFor(role: Role): Permission[] {
  return ROLE_PERMISSIONS[role] ?? []
}
