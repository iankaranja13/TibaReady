import { useEffect, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { useFieldArray, useForm, type FieldPath } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Check, ChevronLeft, ChevronRight, Info, Plus, Save, Send, Trash2, X } from 'lucide-react'
import { api } from '@/api'
import type { ApplicationPayload, CapabilityKey, ContactRole, EmergencyCategory, FacilityLevel, FacilityOwnership } from '@/api/types'
import { useSession } from '@/app/auth'
import { useAction, useApplication } from '@/app/data'
import { useToast } from '@/components/Toast'
import { Badge, Button, Card, DL, ErrorState, Field, Loading, Notice, PageHeader, clsx } from '@/components/ui'
import { CAPABILITIES, CAPABILITY_LABEL, CATEGORIES, CATEGORY_LABEL, CATEGORY_PROTOCOL, CONTACT_ROLE_LABEL, OWNERSHIP_LABEL } from '@/domain/labels'

const phone = z.string().trim().regex(/^(\+254|0)[\d\s]{9,13}$/, 'Use a Kenyan number, e.g. +254 712 345 678')
const optNum = (min: number, max: number, label: string) => z.string().trim().refine(v => v === '' || (!Number.isNaN(Number(v)) && Number(v) >= min && Number(v) <= max), `${label} must be between ${min} and ${max}`)

const schema = z.object({
  name: z.string().trim().min(3, 'Official name is required'),
  registrationCode: z.string().trim().regex(/^[A-Za-z0-9-]{4,20}$/, '4–20 letters, digits or hyphens'),
  level: z.enum(['2', '3', '4', '5', '6']),
  ownership: z.enum(['public', 'private', 'faith_based', 'other']),
  subCounty: z.string().min(1, 'Select a sub-county'),
  ward: z.string().trim().min(2, 'Ward is required'),
  address: z.string().trim().min(5, 'Physical address is required'),
  gpsLat: optNum(-5, 5.5, 'Latitude'),
  gpsLng: optNum(33.5, 42, 'Longitude'),
  phone,
  email: z.string().trim().email('Enter a valid email'),
  contacts: z.array(z.object({
    id: z.string(),
    role: z.enum(['medical_superintendent', 'maternity_in_charge', 'referral_coordinator', 'other']),
    name: z.string().trim().min(3, 'Name is required'),
    phone,
    email: z.string().trim().email('Invalid email').or(z.literal('')),
  })).min(1).refine(cs => cs.some(c => c.role === 'medical_superintendent'), 'A medical superintendent / facility in-charge contact is required')
    .refine(cs => cs.some(c => c.role === 'maternity_in_charge'), 'A maternity unit in-charge contact is required'),
  capabilities: z.array(z.object({ key: z.string(), declared: z.boolean(), notes: z.string() })),
  canInitiate: z.boolean(),
  canReceive: z.boolean(),
  canReceiveMaternal: z.boolean(),
  receivableCategories: z.array(z.string()),
  supportingInfo: z.string(),
}).refine(v => !v.canReceive || v.receivableCategories.length > 0, { path: ['receivableCategories'], message: 'Select at least one category, or turn off receiving' })
  .refine(v => (v.gpsLat === '') === (v.gpsLng === ''), { path: ['gpsLng'], message: 'Provide both latitude and longitude, or neither' })

type Form = z.infer<typeof schema>

const STEPS = ['Basic information', 'Management contacts', 'Clinical capabilities', 'Referral participation', 'Review & submit']
const STEP_FIELDS: FieldPath<Form>[][] = [
  ['name', 'registrationCode', 'level', 'ownership', 'subCounty', 'ward', 'address', 'gpsLat', 'gpsLng', 'phone', 'email'],
  ['contacts'], ['capabilities'], ['canInitiate', 'canReceive', 'canReceiveMaternal', 'receivableCategories'], [],
]
const newContact = (role: ContactRole) => ({ id: `c_${Math.random().toString(36).slice(2, 9)}`, role, name: '', phone: '', email: '' })

const defaults: Form = {
  name: '', registrationCode: '', level: '3', ownership: 'public', subCounty: '', ward: '', address: '', gpsLat: '', gpsLng: '', phone: '', email: '',
  contacts: [newContact('medical_superintendent'), newContact('maternity_in_charge'), newContact('referral_coordinator')],
  capabilities: CAPABILITIES.map(key => ({ key, declared: false, notes: '' })),
  canInitiate: true, canReceive: false, canReceiveMaternal: false, receivableCategories: [], supportingInfo: '',
}

export function RegisterFacilityPage() {
  const { appId } = useParams()
  const existing = useApplication(appId ?? '')
  if (appId && existing.isLoading) return <Loading />
  if (appId && (existing.error || !existing.data)) return <ErrorState error={existing.error} />
  if (existing.data && !['draft', 'info_required'].includes(existing.data.status)) return <ErrorState error={new Error('Only draft applications or those awaiting additional information can be edited.')} />
  return <Wizard key={appId ?? 'new'} appId={appId} initial={existing.data ? fromPayload(existing.data.payload) : defaults} />
}

function fromPayload(p: ApplicationPayload): Form {
  return {
    name: p.basics.name, registrationCode: p.basics.registrationCode, level: String(p.basics.level) as Form['level'], ownership: p.basics.ownership,
    subCounty: p.basics.subCounty, ward: p.basics.ward, address: p.basics.address, gpsLat: p.basics.gps ? String(p.basics.gps.lat) : '', gpsLng: p.basics.gps ? String(p.basics.gps.lng) : '',
    phone: p.basics.phone, email: p.basics.email,
    contacts: p.contacts.map(c => ({ ...c, email: c.email ?? '' })),
    capabilities: CAPABILITIES.map(key => { const c = p.capabilities.find(x => x.key === key); return { key, declared: !!c?.declared, notes: c?.notes ?? '' } }),
    canInitiate: p.participation.canInitiate, canReceive: p.participation.canReceive, canReceiveMaternal: p.participation.canReceiveMaternal,
    receivableCategories: p.participation.receivableCategories, supportingInfo: p.supportingInfo ?? '',
  }
}

function Wizard({ appId, initial }: { appId?: string; initial: Form }) {
  const s = useSession()
  const nav = useNavigate()
  const toast = useToast()
  const [step, setStep] = useState(0)
  const [codeError, setCodeError] = useState<string | null>(null)
  const form = useForm<Form>({ resolver: zodResolver(schema), defaultValues: initial, mode: 'onTouched' })
  const { register, watch, trigger, getValues, setValue, control, formState: { errors } } = form
  const contacts = useFieldArray({ control, name: 'contacts' })
  const v = watch()

  const toPayload = (f: Form): ApplicationPayload => ({
    basics: {
      name: f.name.trim(), registrationCode: f.registrationCode.trim().toUpperCase(), level: Number(f.level) as FacilityLevel, ownership: f.ownership as FacilityOwnership,
      countyId: s.county.id, subCounty: f.subCounty, ward: f.ward.trim(), address: f.address.trim(),
      gps: f.gpsLat && f.gpsLng ? { lat: Number(f.gpsLat), lng: Number(f.gpsLng) } : undefined, phone: f.phone.trim(), email: f.email.trim(),
    },
    contacts: f.contacts.map(c => ({ ...c, email: c.email || undefined })),
    capabilities: f.capabilities.map(c => ({ key: c.key as CapabilityKey, declared: c.declared, verification: 'unverified', notes: c.notes || undefined })),
    participation: { canInitiate: f.canInitiate, canReceive: f.canReceive, canReceiveMaternal: f.canReceive && f.canReceiveMaternal, receivableCategories: f.canReceive ? f.receivableCategories as EmergencyCategory[] : [] },
    supportingInfo: f.supportingInfo || undefined,
  })

  const save = useAction((submit: boolean) => api.saveApplication({ id: appId, payload: toPayload(getValues()), submit }), {
    success: a => a.status === 'draft' ? `Draft ${a.reference} saved` : `Application ${a.reference} submitted for verification`,
  })

  const next = async () => {
    const ok = await trigger(STEP_FIELDS[step])
    if (!ok) return
    if (step === 0) {
      try {
        const r = await api.checkRegistrationCode(getValues('registrationCode').trim(), appId)
        if (!r.available) { setCodeError(`Registration code is not unique: ${r.conflict}`); return }
        setCodeError(null)
      } catch (e) { toast.error((e as Error).message); return }
    }
    setStep(x => Math.min(x + 1, STEPS.length - 1))
  }
  const finish = async (submit: boolean) => {
    if (submit) {
      const ok = await trigger()
      if (!ok) { toast.error('Some fields need attention. Check each step.'); return }
    } else if (!getValues('name').trim() || !getValues('registrationCode').trim()) {
      toast.error('A draft needs at least a facility name and registration code.'); setStep(0); return
    }
    const app = await save.mutateAsync(submit).catch(() => null)
    if (app) nav(submit ? `/facilities/applications/${app.id}` : `/facilities/register/${app.id}`, { replace: true })
  }

  useEffect(() => { if (!v.canReceive && v.receivableCategories.length) setValue('receivableCategories', []) }, [v.canReceive, v.receivableCategories.length, setValue])

  const declared = new Set(v.capabilities.filter(c => c.declared).map(c => c.key))

  return (
    <>
      <PageHeader title={appId ? 'Edit facility application' : 'Register a new facility'} subtitle="New facilities are never activated automatically. Submission places the facility in the county verification queue; it can only receive referrals after approval and capability verification." />
      <ol className="mb-5 flex flex-wrap gap-2" aria-label="Progress">
        {STEPS.map((label, i) => (
          <li key={label}>
            <button type="button" onClick={() => i < step && setStep(i)} disabled={i > step}
              className={clsx('flex items-center gap-2 rounded-full border px-3 py-1.5 text-xs font-medium', i === step ? 'border-primary bg-primary text-white' : i < step ? 'border-teal/40 bg-teal-50 text-teal' : 'border-line bg-white text-muted')}>
              <span className={clsx('grid size-5 place-items-center rounded-full text-[11px]', i === step ? 'bg-white/20' : i < step ? 'bg-teal text-white' : 'bg-bg')}>{i < step ? <Check className="size-3" /> : i + 1}</span>
              {label}
            </button>
          </li>
        ))}
      </ol>

      <form onSubmit={e => e.preventDefault()} noValidate>
        {step === 0 && (
          <Card title="Step 1 · Basic facility information">
            <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
              <div className="md:col-span-2"><Field label="Official facility name" required error={errors.name?.message}><input className="input" {...register('name')} /></Field></div>
              <Field label="Registration / facility code" required error={errors.registrationCode?.message ?? codeError ?? undefined} hint="Must be unique (e.g. KMHFL code)"><input className="input font-mono uppercase" {...register('registrationCode', { onChange: () => setCodeError(null) })} /></Field>
              <Field label="Facility level" required><select className="input" {...register('level')}>{['2', '3', '4', '5', '6'].map(l => <option key={l} value={l}>Level {l}</option>)}</select></Field>
              <Field label="Facility type" required><select className="input" {...register('ownership')}>{Object.entries(OWNERSHIP_LABEL).map(([k, l]) => <option key={k} value={k}>{l}</option>)}</select></Field>
              <Field label="County"><input className="input" value={`${s.county.name} County`} disabled /></Field>
              <Field label="Sub-county" required error={errors.subCounty?.message}><select className="input" {...register('subCounty')}><option value="">Select…</option>{s.county.subCounties.map(x => <option key={x}>{x}</option>)}</select></Field>
              <Field label="Ward" required error={errors.ward?.message}><input className="input" {...register('ward')} /></Field>
              <Field label="Physical address" required error={errors.address?.message}><input className="input" {...register('address')} /></Field>
              <Field label="GPS latitude" error={errors.gpsLat?.message} hint="Optional. Only enter verified coordinates."><input className="input" inputMode="decimal" placeholder="-0.2836" {...register('gpsLat')} /></Field>
              <Field label="GPS longitude" error={errors.gpsLng?.message}><input className="input" inputMode="decimal" placeholder="36.0702" {...register('gpsLng')} /></Field>
              <Field label="Official telephone" required error={errors.phone?.message}><input className="input" {...register('phone')} /></Field>
              <Field label="Official email" required error={errors.email?.message}><input className="input" type="email" {...register('email')} /></Field>
            </div>
          </Card>
        )}

        {step === 1 && (
          <Card title="Step 2 · Facility management contacts" subtitle="Designated, authorised contacts. Used by county coordinators through approved channels."
            actions={<Button size="sm" icon={Plus} onClick={() => contacts.append(newContact('other'))}>Add contact</Button>}>
            {errors.contacts?.root?.message && <Notice tone="critical" className="mb-3">{errors.contacts.root.message}</Notice>}
            {errors.contacts?.message && <Notice tone="critical" className="mb-3">{errors.contacts.message}</Notice>}
            <div className="space-y-3">
              {contacts.fields.map((c, i) => (
                <div key={c.id} className="grid items-start gap-3 rounded-lg border border-line p-3 md:grid-cols-[220px_1fr_1fr_1fr_auto]">
                  <Field label="Role"><select className="input" {...register(`contacts.${i}.role`)}>{Object.entries(CONTACT_ROLE_LABEL).map(([k, l]) => <option key={k} value={k}>{l}</option>)}</select></Field>
                  <Field label="Full name" required error={errors.contacts?.[i]?.name?.message}><input className="input" {...register(`contacts.${i}.name`)} /></Field>
                  <Field label="Phone" required error={errors.contacts?.[i]?.phone?.message}><input className="input" {...register(`contacts.${i}.phone`)} /></Field>
                  <Field label="Email" error={errors.contacts?.[i]?.email?.message}><input className="input" {...register(`contacts.${i}.email`)} /></Field>
                  <button type="button" className="mt-6 rounded p-2 text-muted hover:bg-critical-50 hover:text-critical disabled:opacity-30" disabled={contacts.fields.length <= 1} onClick={() => contacts.remove(i)} aria-label="Remove contact"><Trash2 className="size-4" /></button>
                </div>
              ))}
            </div>
          </Card>
        )}

        {step === 2 && (
          <Card title="Step 3 · Registered clinical capabilities" subtitle="Declare the services this facility is registered to provide.">
            <Notice tone="warning" icon={Info} className="mb-4">
              <strong>Declared ≠ verified ≠ currently available.</strong> Capabilities declared here are recorded as <em>Unverified</em>. They are verified one by one during application review, and only verified capabilities are used by the matching engine. Current availability (e.g. blood in stock today) is reported separately by facility staff as operational readiness.
            </Notice>
            <div className="divide-y divide-line rounded-lg border border-line">
              {v.capabilities.map((c, i) => (
                <div key={c.key} className="grid items-center gap-3 px-3 py-2.5 md:grid-cols-[280px_140px_1fr]">
                  <label className="flex items-center gap-2.5 text-sm"><input type="checkbox" className="size-4 accent-primary" {...register(`capabilities.${i}.declared`)} />{CAPABILITY_LABEL[c.key as CapabilityKey]}</label>
                  <div>{c.declared ? <Badge>Unverified</Badge> : <span className="text-xs text-muted">Not declared</span>}</div>
                  <input className="input py-1.5 text-xs" placeholder="Supporting notes (optional)" disabled={!c.declared} {...register(`capabilities.${i}.notes`)} />
                </div>
              ))}
            </div>
          </Card>
        )}

        {step === 3 && (
          <Card title="Step 4 · Referral participation settings" subtitle="Must follow verified capabilities and approved county referral protocols.">
            <div className="space-y-2">
              <label className="flex items-center gap-2.5 text-sm"><input type="checkbox" className="size-4 accent-primary" {...register('canInitiate')} />Can initiate referrals</label>
              <label className="flex items-center gap-2.5 text-sm"><input type="checkbox" className="size-4 accent-primary" {...register('canReceive')} />Can receive referrals</label>
              <label className={clsx('flex items-center gap-2.5 text-sm', !v.canReceive && 'opacity-50')}><input type="checkbox" className="size-4 accent-primary" disabled={!v.canReceive} {...register('canReceiveMaternal')} />Can receive maternal emergency referrals</label>
            </div>
            {v.canReceive && (
              <div className="mt-4">
                <div className="mb-2 text-xs font-medium">Emergency categories this facility may receive</div>
                {errors.receivableCategories?.message && <Notice tone="critical" className="mb-2">{errors.receivableCategories.message}</Notice>}
                <div className="grid gap-2 md:grid-cols-2">
                  {CATEGORIES.map(cat => {
                    const req = CATEGORY_PROTOCOL[cat].capabilities
                    const missing = req.filter(k => !declared.has(k))
                    const checked = v.receivableCategories.includes(cat)
                    return (
                      <label key={cat} className={clsx('flex items-start gap-2.5 rounded-lg border p-2.5 text-sm', missing.length ? 'border-line bg-bg/50 text-muted' : 'border-line')}>
                        <input type="checkbox" className="mt-0.5 size-4 accent-primary" disabled={!!missing.length || !v.canReceiveMaternal} checked={checked}
                          onChange={e => setValue('receivableCategories', e.target.checked ? [...v.receivableCategories, cat] : v.receivableCategories.filter(x => x !== cat), { shouldValidate: true })} />
                        <span>
                          {CATEGORY_LABEL[cat]}
                          <span className="block text-[11px] text-muted">Requires: {req.map(k => CAPABILITY_LABEL[k]).join(', ')}{missing.length > 0 && ' · missing declared capability'}</span>
                        </span>
                      </label>
                    )
                  })}
                </div>
                <p className="mt-2 text-[11px] text-muted">Category requirements come from the county referral protocol configuration (demo values pending clinical validation). On approval, categories are automatically limited to those whose required capabilities were verified.</p>
              </div>
            )}
            <div className="mt-4"><Field label="Supporting information" hint="Licence numbers, assessment reports, staffing notes. Do not include patient data."><textarea className="input min-h-20" {...register('supportingInfo')} /></Field></div>
          </Card>
        )}

        {step === 4 && (
          <div className="space-y-4">
            <Card title="Step 5 · Review registration summary">
              <DL cols={3} items={[
                ['Facility name', v.name], ['Registration code', <span className="font-mono">{v.registrationCode.toUpperCase()}</span>], ['Level / type', `Level ${v.level} · ${OWNERSHIP_LABEL[v.ownership as FacilityOwnership]}`],
                ['Location', `${v.ward}, ${v.subCounty}, ${s.county.name}`], ['Address', v.address], ['GPS', v.gpsLat ? `${v.gpsLat}, ${v.gpsLng}` : 'Not provided'],
                ['Phone', v.phone], ['Email', v.email], ['Contacts', v.contacts.map(c => `${c.name} (${CONTACT_ROLE_LABEL[c.role as ContactRole]})`).join('; ')],
                ['Declared capabilities', v.capabilities.filter(c => c.declared).map(c => CAPABILITY_LABEL[c.key as CapabilityKey]).join(', ') || 'None'],
                ['Participation', [v.canInitiate && 'Initiates', v.canReceive && 'Receives'].filter(Boolean).join(' & ') || 'None'],
                ['Receivable categories', v.canReceive ? v.receivableCategories.map(c => CATEGORY_LABEL[c as EmergencyCategory]).join(', ') : '—'],
              ]} />
            </Card>
            <Notice tone="primary" icon={Info}>Submitting creates a facility record with status <strong>Pending Verification</strong>. It will not be visible to the matching engine until a reviewer verifies its capabilities and approves the application.</Notice>
          </div>
        )}

        <div className="mt-5 flex flex-wrap items-center justify-between gap-2">
          <Button icon={X} variant="ghost" onClick={() => nav('/facilities/applications')}>Cancel</Button>
          <div className="flex gap-2">
            {step > 0 && <Button icon={ChevronLeft} onClick={() => setStep(step - 1)}>Back</Button>}
            <Button icon={Save} loading={save.isPending && save.variables === false} onClick={() => finish(false)}>Save as draft</Button>
            {step < STEPS.length - 1 ? <Button variant="primary" onClick={next}>Continue<ChevronRight className="size-4" /></Button>
              : <Button variant="primary" icon={Send} loading={save.isPending && save.variables === true} onClick={() => finish(true)}>Submit for verification</Button>}
          </div>
        </div>
      </form>
    </>
  )
}
