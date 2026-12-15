import { useEffect, useState } from 'react'
import { useLocation } from 'react-router-dom'
import { Info, ScrollText, SlidersHorizontal, UserRound } from 'lucide-react'
import { api } from '@/api'
import type { AuditEntry } from '@/api/types'
import { useAuth, useSession } from '@/app/auth'
import { qk, useAction, useAudit, useSnapshot } from '@/app/data'
import { useLookups } from '@/app/lookups'
import { config } from '@/config'
import { Badge, Button, Card, DL, Empty, Field, Loading, Notice, PageHeader, Select, Table } from '@/components/ui'
import { ROLE_LABEL } from '@/domain/labels'
import { fmtDateTime } from '@/lib/format'

export function SettingsPage() {
  const s = useSession()
  const { can } = useAuth()
  const loc = useLocation()
  useEffect(() => { if (loc.hash) document.querySelector(loc.hash)?.scrollIntoView() }, [loc.hash])
  return (
    <>
      <PageHeader title="Settings" />
      <div className="space-y-5">
        <Card title="Profile" icon={UserRound}>
          <div id="profile" />
          <DL cols={3} items={[
            ['Name', s.user.fullName], ['Email', s.user.email], ['Designation', s.user.designation], ['Role', ROLE_LABEL[s.user.role]], ['County', s.county.name],
            ['Session expires', fmtDateTime(s.expiresAt)], ['Permissions', <div className="flex flex-wrap gap-1">{s.permissions.map(p => <Badge key={p}>{p}</Badge>)}</div>],
          ]} />
          <p className="mt-3 text-xs text-muted">Profile details and passwords are managed by your TibaReady account administrator.</p>
        </Card>
        <ThresholdsCard editable={can('settings:manage')} />
        {can('audit:read') && <AuditCard />}
        <Card title="About this deployment" icon={Info}>
          <DL cols={3} items={[['Data source', config.dataMode === 'demo' ? <Badge tone="warning">Demo: synthetic in-browser store</Badge> : <Badge tone="success">TibaReady backend</Badge>], ['API base URL', config.dataMode === 'http' ? config.apiBaseUrl : '—'], ['Live refresh interval', `${config.pollIntervalMs / 1000}s + push events`]]} />
          <Notice tone="warning" className="mt-3">Prototype. Requires clinical, privacy, security and regulatory validation before use with real patient data.</Notice>
        </Card>
      </div>
    </>
  )
}

function ThresholdsCard({ editable }: { editable: boolean }) {
  const snap = useSnapshot()
  const L = useLookups(snap.data)
  const st = snap.data?.settings
  const [v, setV] = useState(st)
  useEffect(() => setV(st), [st])
  const save = useAction(() => api.updateSettings({ responseThresholdMinutes: v!.responseThresholdMinutes, criticalResponseThresholdMinutes: v!.criticalResponseThresholdMinutes, readinessFreshnessHours: v!.readinessFreshnessHours, multipleDeclineThreshold: v!.multipleDeclineThreshold }), { success: 'Thresholds updated', invalidate: [qk.snapshot] })
  if (!st || !v) return <Card title="Administrative thresholds"><Loading /></Card>
  const num = (k: keyof typeof v, label: string, hint: string, unit: string) => (
    <Field label={label} hint={hint}>
      <div className="flex items-center gap-2"><input type="number" min={1} className="input w-28" disabled={!editable} value={v[k] as number} onChange={e => setV({ ...v, [k]: Number(e.target.value) })} /><span className="text-xs text-muted">{unit}</span></div>
    </Field>
  )
  return (
    <Card title="Administrative thresholds" icon={SlidersHorizontal} subtitle={`Last changed ${fmtDateTime(st.updatedAt)}${st.updatedBy ? ` by ${L.userName(st.updatedBy)}` : ''}`}>
      <Notice tone="primary" className="mb-4">These are county coordination thresholds that decide when a case is flagged for administrative attention. They are <strong>not clinical triage or urgency rules</strong>, which belong to the approved clinical referral protocol.</Notice>
      <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-4">
        {num('responseThresholdMinutes', 'Awaiting-response threshold', 'Flag as High after this long without a facility decision', 'minutes')}
        {num('criticalResponseThresholdMinutes', 'Critical response threshold', 'Flag as Critical after this long', 'minutes')}
        {num('readinessFreshnessHours', 'Readiness freshness period', 'Older readiness is shown as UNKNOWN', 'hours')}
        {num('multipleDeclineThreshold', 'Multiple-decline threshold', 'Declines before automatic escalation', 'declines')}
      </div>
      {editable ? <Button variant="primary" className="mt-4" loading={save.isPending} disabled={JSON.stringify(v) === JSON.stringify(st)} onClick={() => save.mutate(undefined)}>Save thresholds</Button>
        : <p className="mt-3 text-xs text-muted">Only system administrators can change thresholds.</p>}
    </Card>
  )
}

function AuditCard() {
  const [type, setType] = useState<AuditEntry['entityType'] | ''>('')
  const q = useAudit({ entityType: type || undefined, limit: 300 })
  const snap = useSnapshot()
  const L = useLookups(snap.data)
  const fmtVal = (x: unknown) => x == null ? '' : typeof x === 'string' ? x : JSON.stringify(x).slice(0, 140)
  return (
    <Card title="Audit log" icon={ScrollText} subtitle="Every administrative action and clinical-record access, with actor and time. Append-only." bodyClass="p-0"
      actions={<Select value={type} onChange={setType} placeholder="All entities" options={(['facility', 'application', 'referral', 'escalation', 'user', 'settings', 'readiness', 'session'] as const).map(x => ({ value: x, label: x }))} />}>
      {q.isLoading ? <Loading /> : !q.data?.length ? <Empty title="No audit entries yet">Entries appear as actions are taken in this environment.</Empty> : (
        <Table className="max-h-[480px]">
          <thead className="sticky top-0 bg-white"><tr>{['Time', 'User', 'Entity', 'Action', 'Previous → New', 'Reason'].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
          <tbody className="divide-y divide-line">
            {q.data.map(a => (
              <tr key={a.id}>
                <td className="td whitespace-nowrap text-xs">{fmtDateTime(a.at)}</td>
                <td className="td text-xs">{L.userName(a.userId)}</td>
                <td className="td text-xs">{a.entityType}<div className="font-mono text-[10px] text-muted">{a.entityId.slice(0, 18)}</div></td>
                <td className="td text-xs">{a.action.replace(/_/g, ' ')}</td>
                <td className="td max-w-80 text-[11px] text-muted">{fmtVal(a.previousValue)}{(a.previousValue != null || a.newValue != null) && ' → '}{fmtVal(a.newValue)}</td>
                <td className="td max-w-56 text-xs">{a.reason}</td>
              </tr>
            ))}
          </tbody>
        </Table>
      )}
    </Card>
  )
}
