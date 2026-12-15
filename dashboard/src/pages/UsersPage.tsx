import { useMemo, useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Search, UserPlus } from 'lucide-react'
import { api } from '@/api'
import type { AccountStatus, Role, User } from '@/api/types'
import { useAuth, useSession } from '@/app/auth'
import { qk, useAction, useAudit, useSnapshot, useUsers } from '@/app/data'
import { useLookups } from '@/app/lookups'
import { Badge, Button, Card, Empty, ErrorState, Field, Loading, Modal, Notice, PageHeader, Select, Table, type Tone } from '@/components/ui'
import { ACCOUNT_STATUS_LABEL, COUNTY_ROLES, FACILITY_ROLES, ROLE_LABEL } from '@/domain/labels'
import { fmtAgo, fmtDateTime } from '@/lib/format'

const statusTone: Record<AccountStatus, Tone> = { invited: 'primary', active: 'success', suspended: 'critical', deactivated: 'neutral' }

export function UsersPage() {
  const q = useUsers()
  const snap = useSnapshot()
  const L = useLookups(snap.data)
  const s = useSession()
  const { can } = useAuth()
  const [search, setSearch] = useState('')
  const [role, setRole] = useState<Role | ''>('')
  const [invite, setInvite] = useState(false)
  const [edit, setEdit] = useState<User | null>(null)
  const [activity, setActivity] = useState<User | null>(null)
  const rows = useMemo(() => (q.data ?? []).filter(u => (!role || u.role === role) && (!search || `${u.fullName} ${u.email} ${L.facName(u.facilityId)}`.toLowerCase().includes(search.toLowerCase()))).sort((a, b) => a.fullName.localeCompare(b.fullName)), [q.data, role, search, L])
  if (q.isLoading) return <Loading />
  if (q.error || !q.data) return <ErrorState error={q.error} retry={() => q.refetch()} />
  const manage = can('users:manage')
  const manageCounty = can('users:manage_county_roles')
  const canEdit = (u: User) => manage && u.id !== s.user.id && (manageCounty || !COUNTY_ROLES.includes(u.role))

  return (
    <>
      <PageHeader title="User Management" subtitle="County and facility accounts. Facility personnel can only be authorised for approved, active facilities. Least privilege applies."
        actions={manage && <Button variant="primary" icon={UserPlus} onClick={() => setInvite(true)}>Invite user</Button>} />
      {!manageCounty && manage && <Notice tone="neutral" className="mb-4">You can invite and manage facility personnel. County-level roles are managed by system administrators.</Notice>}
      <Card bodyClass="p-0">
        <div className="flex flex-wrap items-center gap-2 border-b border-line p-3">
          <div className="relative w-72"><Search className="pointer-events-none absolute left-2.5 top-2 size-4 text-muted" /><input className="input py-1.5 pl-8" placeholder="Name, email or facility" value={search} onChange={e => setSearch(e.target.value)} aria-label="Search users" /></div>
          <Select value={role} onChange={setRole} placeholder="All roles" options={[...COUNTY_ROLES, ...FACILITY_ROLES].map(r => ({ value: r, label: ROLE_LABEL[r] }))} />
          <span className="ml-auto text-xs text-muted">{rows.length} users</span>
        </div>
        {rows.length === 0 ? <Empty title="No users match" /> : (
          <Table>
            <thead className="bg-bg/60"><tr>{['Name', 'Designation', 'Assigned facility', 'County', 'Role', 'Status', 'Last login', ''].map(h => <th key={h} className="th">{h}</th>)}</tr></thead>
            <tbody className="divide-y divide-line">
              {rows.map(u => (
                <tr key={u.id}>
                  <td className="td"><div className="font-medium">{u.fullName}{u.id === s.user.id && <span className="ml-1 text-xs text-muted">(you)</span>}</div><div className="text-xs text-muted">{u.email}</div></td>
                  <td className="td text-xs">{u.designation}</td>
                  <td className="td text-xs">{u.facilityId ? L.facName(u.facilityId) : <span className="text-muted">County office</span>}</td>
                  <td className="td text-xs">{s.county.name}</td>
                  <td className="td text-xs">{ROLE_LABEL[u.role]}</td>
                  <td className="td"><Badge tone={statusTone[u.status]}>{ACCOUNT_STATUS_LABEL[u.status]}</Badge></td>
                  <td className="td text-xs text-muted">{u.lastLoginAt ? fmtAgo(u.lastLoginAt) : '—'}</td>
                  <td className="td text-right"><div className="flex justify-end gap-1">
                    {can('audit:read') && <Button size="sm" variant="ghost" onClick={() => setActivity(u)}>Activity</Button>}
                    {canEdit(u) && <Button size="sm" onClick={() => setEdit(u)}>Manage</Button>}
                  </div></td>
                </tr>
              ))}
            </tbody>
          </Table>
        )}
      </Card>
      {invite && <InviteModal onClose={() => setInvite(false)} />}
      {edit && <EditUserModal user={edit} onClose={() => setEdit(null)} />}
      {activity && <ActivityModal user={activity} onClose={() => setActivity(null)} />}
    </>
  )
}

function useRoleOptions() {
  const { can } = useAuth()
  return (can('users:manage_county_roles') ? [...FACILITY_ROLES, ...COUNTY_ROLES] : FACILITY_ROLES).map(r => ({ value: r, label: ROLE_LABEL[r] }))
}

const inviteSchema = z.object({
  fullName: z.string().trim().min(3, 'Full name is required'),
  email: z.string().trim().email('Valid email required'),
  designation: z.string().trim().min(2, 'Designation is required'),
  role: z.string().min(1, 'Select a role'),
  facilityId: z.string(),
}).refine(v => COUNTY_ROLES.includes(v.role as Role) || !!v.facilityId, { path: ['facilityId'], message: 'Facility personnel must be linked to a facility' })

function InviteModal({ onClose }: { onClose(): void }) {
  const snap = useSnapshot()
  const roles = useRoleOptions()
  const { register, handleSubmit, watch, formState: { errors } } = useForm<z.infer<typeof inviteSchema>>({ resolver: zodResolver(inviteSchema), defaultValues: { role: 'nurse', facilityId: '', fullName: '', email: '', designation: '' } })
  const act = useAction((v: z.infer<typeof inviteSchema>) => api.inviteUser({ ...v, role: v.role as Role, facilityId: v.facilityId || undefined }), { success: u => `Invitation created for ${u.fullName}`, invalidate: [qk.users, qk.snapshot] })
  const isCounty = COUNTY_ROLES.includes(watch('role') as Role)
  const active = (snap.data?.facilities ?? []).filter(f => f.adminStatus === 'active')
  return (
    <Modal open onClose={onClose} title="Invite user"
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" loading={act.isPending} onClick={handleSubmit(v => act.mutateAsync(v).then(onClose).catch(() => {}))}>Send invitation</Button></>}>
      <div className="grid gap-3 sm:grid-cols-2">
        <Field label="Full name" required error={errors.fullName?.message}><input className="input" {...register('fullName')} /></Field>
        <Field label="Email" required error={errors.email?.message}><input className="input" {...register('email')} /></Field>
        <Field label="Professional designation" required error={errors.designation?.message}><input className="input" {...register('designation')} /></Field>
        <Field label="Role" required><select className="input" {...register('role')}>{roles.map(r => <option key={r.value} value={r.value}>{r.label}</option>)}</select></Field>
      </div>
      {!isCounty && (
        <Field label="Facility" required error={errors.facilityId?.message} hint="Only approved, active facilities are listed.">
          <select className="input" {...register('facilityId')}><option value="">Select facility…</option>{active.map(f => <option key={f.id} value={f.id}>{f.name}</option>)}</select>
        </Field>
      )}
    </Modal>
  )
}

function EditUserModal({ user, onClose }: { user: User; onClose(): void }) {
  const snap = useSnapshot()
  const roles = useRoleOptions()
  const [role, setRole] = useState<Role>(user.role)
  const [facilityId, setFacilityId] = useState(user.facilityId ?? '')
  const [status, setStatus] = useState<AccountStatus>(user.status)
  const [reason, setReason] = useState('')
  const act = useAction(() => api.updateUser(user.id, { role, facilityId: COUNTY_ROLES.includes(role) ? null : facilityId, status }, reason || undefined), { success: 'User updated', invalidate: [qk.users, qk.snapshot] })
  const active = (snap.data?.facilities ?? []).filter(f => f.adminStatus === 'active' || f.id === user.facilityId)
  return (
    <Modal open onClose={onClose} title={`Manage ${user.fullName}`}
      footer={<><Button onClick={onClose}>Cancel</Button><Button variant="primary" loading={act.isPending} disabled={!reason.trim()} onClick={() => act.mutateAsync(undefined).then(onClose).catch(() => {})}>Save</Button></>}>
      <Field label="Role"><select className="input" value={role} onChange={e => setRole(e.target.value as Role)}>{roles.map(r => <option key={r.value} value={r.value}>{r.label}</option>)}</select></Field>
      {!COUNTY_ROLES.includes(role) && <Field label="Facility"><select className="input" value={facilityId} onChange={e => setFacilityId(e.target.value)}><option value="">Select…</option>{active.map(f => <option key={f.id} value={f.id}>{f.name}{f.adminStatus !== 'active' ? ` (${f.adminStatus})` : ''}</option>)}</select></Field>}
      <Field label="Account status"><select className="input" value={status} onChange={e => setStatus(e.target.value as AccountStatus)}>{(Object.keys(ACCOUNT_STATUS_LABEL) as AccountStatus[]).map(x => <option key={x} value={x}>{ACCOUNT_STATUS_LABEL[x]}</option>)}</select></Field>
      <Field label="Reason" required hint="Recorded in the audit trail"><input className="input" value={reason} onChange={e => setReason(e.target.value)} /></Field>
    </Modal>
  )
}

function ActivityModal({ user, onClose }: { user: User; onClose(): void }) {
  const q = useAudit({ entityType: 'user', entityId: user.id })
  const all = useAudit({ limit: 500 })
  const byUser = (all.data ?? []).filter(a => a.userId === user.id).slice(0, 30)
  return (
    <Modal open onClose={onClose} title={`Account activity: ${user.fullName}`} wide>
      {q.isLoading || all.isLoading ? <Loading /> : (
        <>
          <div className="text-xs font-medium text-muted">Changes to this account</div>
          {(q.data ?? []).length === 0 ? <p className="text-xs text-muted">None recorded.</p> : <ul className="space-y-1">{q.data!.map(a => <li key={a.id} className="text-xs">{fmtDateTime(a.at)}: {a.action.replace(/_/g, ' ')}{a.reason && ` · ${a.reason}`}</li>)}</ul>}
          <div className="mt-3 text-xs font-medium text-muted">Recent actions by this user (dashboard)</div>
          {byUser.length === 0 ? <p className="text-xs text-muted">None recorded.</p> : <ul className="space-y-1">{byUser.map(a => <li key={a.id} className="text-xs">{fmtDateTime(a.at)}: {a.action.replace(/_/g, ' ')} <span className="text-muted">({a.entityType})</span></li>)}</ul>}
        </>
      )}
    </Modal>
  )
}
