import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Lock, ShieldCheck } from 'lucide-react'
import { useAuth } from '@/app/auth'
import { api } from '@/api'
import { DEMO_PASSWORD } from '@/api/demo/demoApi'
import { Button, Field, Notice } from '@/components/ui'
import { SyntheticBanner } from '@/components/domain'

const schema = z.object({ email: z.string().email('Enter a valid email'), password: z.string().min(1, 'Password is required') })
type Form = z.infer<typeof schema>

const DEMO_ACCOUNTS = [
  { email: 'amina@demo.tibaready.ke', name: 'Amina Wanjiru', role: 'County Referral Coordinator' },
  { email: 'peter@demo.tibaready.ke', name: 'Dr. Peter Otieno', role: 'County Health Administrator' },
  { email: 'grace@demo.tibaready.ke', name: 'Grace Chebet', role: 'County MNH Coordinator' },
  { email: 'james@demo.tibaready.ke', name: 'James Mwangi', role: 'System Administrator' },
]

export function LoginPage() {
  const { login } = useAuth()
  const [error, setError] = useState<string | null>(null)
  const { register, handleSubmit, setValue, formState: { errors, isSubmitting } } = useForm<Form>({ resolver: zodResolver(schema) })
  const submit = handleSubmit(async v => {
    setError(null)
    try { await login(v.email, v.password) } catch (e) { setError((e as Error).message) }
  })

  return (
    <div className="flex min-h-full flex-col">
      {api.mode === 'demo' && <SyntheticBanner />}
      <div className="grid flex-1 lg:grid-cols-[1fr_520px]">
        <div className="hidden flex-col justify-between bg-primary p-12 text-white lg:flex">
          <div className="flex items-center gap-3">
            <img src="/tibaready-mark.svg" alt="" className="size-10 rounded-xl ring-2 ring-white/20" />
            <div><div className="text-xl font-semibold">TibaReady</div><div className="text-sm text-white/70">Maternal emergency referral coordination</div></div>
          </div>
          <div className="max-w-lg">
            <h2 className="text-3xl font-semibold leading-tight">County Administration Dashboard</h2>
            <p className="mt-3 text-white/80">Register and verify facilities, monitor maternal emergency referrals, oversee facility readiness and coordinate escalations across your county, on the same records used by facility teams on the TibaReady Android app.</p>
          </div>
          <div className="flex items-center gap-2 text-xs text-white/60"><ShieldCheck className="size-4" />Access is restricted to authorised county personnel. All actions are audited.</div>
        </div>
        <div className="flex items-center justify-center p-6">
          <div className="w-full max-w-sm">
            <div className="mb-6 flex items-center gap-2 lg:hidden"><img src="/tibaready-mark.svg" alt="" className="size-8" /><span className="text-lg font-semibold text-primary">TibaReady</span></div>
            <h1 className="text-xl font-semibold">Sign in</h1>
            <p className="mt-1 text-sm text-muted">Use your TibaReady county account.</p>
            <form onSubmit={submit} className="mt-6 space-y-4" noValidate>
              <Field label="Email" error={errors.email?.message}><input className="input" type="email" autoComplete="username" {...register('email')} /></Field>
              <Field label="Password" error={errors.password?.message}><input className="input" type="password" autoComplete="current-password" {...register('password')} /></Field>
              {error && <Notice tone="critical">{error}</Notice>}
              <Button variant="primary" className="w-full" loading={isSubmitting} icon={Lock} type="submit">Sign in</Button>
            </form>
            {api.mode === 'demo' && (
              <div className="mt-8">
                <div className="mb-2 text-xs font-medium text-muted">Demo accounts (synthetic) · password <code className="rounded bg-bg px-1">{DEMO_PASSWORD}</code></div>
                <div className="space-y-1.5">
                  {DEMO_ACCOUNTS.map(a => (
                    <button key={a.email} type="button" onClick={() => { setValue('email', a.email); setValue('password', DEMO_PASSWORD) }}
                      className="card flex w-full items-center justify-between px-3 py-2 text-left hover:border-primary/40">
                      <span><span className="block text-sm font-medium">{a.name}</span><span className="block text-xs text-muted">{a.role}</span></span>
                      <span className="text-xs text-primary">Use</span>
                    </button>
                  ))}
                </div>
              </div>
            )}
          </div>
        </div>
      </div>
    </div>
  )
}
