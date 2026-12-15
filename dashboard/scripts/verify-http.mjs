// Live smoke test of the Django-backed adapter. Requires a running, seeded backend (see dashboard/README.md).
// Run: VITE_DATA_MODE=http VITE_API_BASE_URL=http://127.0.0.1:8000/api/v1 node scripts/verify-http.mjs
import { createServer } from 'vite'

class MemStorage { m = new Map(); getItem(k) { return this.m.has(k) ? this.m.get(k) : null } setItem(k, v) { this.m.set(k, String(v)) } removeItem(k) { this.m.delete(k) } clear() { this.m.clear() } }
globalThis.localStorage = new MemStorage()
globalThis.sessionStorage = new MemStorage()
process.env.VITE_DATA_MODE = 'http'
process.env.VITE_API_BASE_URL ??= 'http://127.0.0.1:8000/api/v1'

const vite = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
const { httpApi: api } = await vite.ssrLoadModule('/src/api/http/httpApi.ts')
const { effectiveReadiness } = await vite.ssrLoadModule('/src/domain/rules.ts')
const PW = process.env.DEMO_PASSWORD ?? 'TibaReady2026!'

let pass = 0, fail = 0
const ok = (c, m) => { if (c) { pass++; console.log('  ✓', m) } else { fail++; console.log('  ✗', m) } }
const rejects = async (p, status, m) => { try { await p; ok(false, `${m} (succeeded)`) } catch (e) { ok(e.status === status, `${m} → ${e.status} ${String(e.message).slice(0, 80)}`) } }

console.log('\nAuth')
await rejects(api.login('admin@tibaready.demo', 'wrong'), 401, 'wrong password rejected')
await rejects(api.login('nurse@kasarani.demo', PW), 403, 'facility account refused by dashboard')
const s = await api.login('admin@tibaready.demo', PW)
ok(s.user.role === 'county_health_administrator' && s.county.name, `login as ${s.user.fullName} (${s.county.name})`)
ok(!s.permissions.includes('clinical:read') && s.permissions.includes('applications:review'), 'permissions trimmed to what the API enforces')
ok((await api.restoreSession())?.user.id === s.user.id, 'session restores from stored tokens')

console.log('\nSnapshot')
const snap = await api.getSnapshot()
ok(snap.facilities.length > 0 && snap.facilities.every(f => f.capabilities.length === 10), `${snap.facilities.length} facilities, 10 capabilities each`)
ok(snap.referrals.length > 0, `${snap.referrals.length} referrals`)
ok(snap.referrals.every(r => r.clinical === null), 'no clinical data visible to county roles')
ok(snap.settings.readinessFreshnessHours > 0, 'settings from overview')
const cur = await api.restoreSession()
ok(snap.users.length > 0 && cur.county.subCounties.length > 0, `users and sub-counties derived (${cur.county.subCounties.join(', ')})`)
const now = new Date(snap.serverTime).getTime()
const rec = snap.readiness[0]
if (rec) {
  const fresh = effectiveReadiness(rec.facilityId, snap.readiness, snap.settings, new Date(rec.updatedAt).getTime() + 60e3)[rec.resource]
  const stale = effectiveReadiness(rec.facilityId, snap.readiness, snap.settings, new Date(rec.updatedAt).getTime() + (snap.settings.readinessFreshnessHours + 1) * 3600e3)[rec.resource]
  ok(fresh.status === rec.status && stale.status === 'unknown' && stale.stale, `fresh ${rec.status} → stale unknown (never "available")`)
}

console.log('\nOverview, detail, history')
const ov = await api.getOverview()
ok(typeof ov.kpi.active === 'number' && Array.isArray(ov.attention), `overview KPIs active=${ov.kpi.active} escalated=${ov.kpi.escalated}`)
const ref = snap.referrals[0]
const rd = await api.getReferral(ref.id)
ok(rd.referral.id === ref.id && rd.events.length > 0, `referral ${rd.referral.reference}: ${rd.events.length} events, ${rd.decisions.length} decisions`)
const fd = await api.getFacility(snap.facilities[0].id)
ok(fd.facility.id === snap.facilities[0].id, 'facility detail')
ok((await api.listReadinessHistory({ facilityId: fd.facility.id })).every(h => h.facilityId === fd.facility.id), 'readiness history filtered by facility')
ok((await api.listApplications()).length >= 0, 'applications list')
ok((await api.listNotifications()).length >= 0, 'notifications list')
ok((await api.listAudit({ limit: 5 })).length >= 0, 'audit list')
ok((await api.checkRegistrationCode(snap.facilities[0].registrationCode)).available === false, 'registration code conflict detected')

console.log('\nEscalations')
const esc = snap.escalations[0]
if (esc) {
  const c = snap.users.find(u => u.role === 'county_referral_coordinator')
  if (c) ok((await api.assignEscalation(esc.id, c.id)).assignedCoordinatorId === c.id, 'assign escalation')
}

console.log('\nUnsupported operations fail explicitly')
await rejects(api.updateSettings({}), 501, 'settings edit')
await rejects(api.inviteUser({}), 501, 'user invite')

await api.logout()
await rejects(api.getSnapshot(), 401, 'no token → 401')
console.log(`\n${pass} passed, ${fail} failed`)
await vite.close()
process.exit(fail ? 1 : 0)
