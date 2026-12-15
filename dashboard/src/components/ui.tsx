import { clsx } from 'clsx'
import { AlertTriangle, Inbox, Loader2, X, type LucideIcon } from 'lucide-react'
import { useEffect, type ButtonHTMLAttributes, type ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { ApiError } from '@/api/client'

export { clsx }

// ---------------------------------------------------------------- Button

type Variant = 'primary' | 'secondary' | 'ghost' | 'danger' | 'teal'
const variants: Record<Variant, string> = {
  primary: 'bg-primary text-white hover:bg-primary-700 border-primary',
  teal: 'bg-teal text-white hover:brightness-95 border-teal',
  secondary: 'bg-white text-ink border-line hover:bg-bg',
  ghost: 'bg-transparent text-ink border-transparent hover:bg-bg',
  danger: 'bg-white text-critical border-critical/40 hover:bg-critical-50',
}
export function Button({ variant = 'secondary', size = 'md', loading, icon: Icon, className, children, disabled, ...rest }:
  ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant; size?: 'sm' | 'md'; loading?: boolean; icon?: LucideIcon }) {
  return (
    <button
      {...rest}
      disabled={disabled || loading}
      className={clsx('inline-flex items-center justify-center gap-1.5 rounded-lg border font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-50',
        size === 'sm' ? 'px-2.5 py-1 text-xs' : 'px-3.5 py-2 text-sm', variants[variant], className)}
    >
      {loading ? <Loader2 className="size-4 animate-spin" /> : Icon ? <Icon className={size === 'sm' ? 'size-3.5' : 'size-4'} /> : null}
      {children}
    </button>
  )
}

// ---------------------------------------------------------------- Badges

export type Tone = 'primary' | 'teal' | 'success' | 'warning' | 'critical' | 'unknown' | 'neutral'
const tones: Record<Tone, string> = {
  primary: 'bg-primary-50 text-primary border-primary-100',
  teal: 'bg-teal-50 text-teal border-teal/20',
  success: 'bg-success-50 text-success border-success/20',
  warning: 'bg-warning-50 text-warning-700 border-warning/30',
  critical: 'bg-critical-50 text-critical border-critical/20',
  unknown: 'bg-unknown-50 text-[#5B6672] border-unknown/30',
  neutral: 'bg-bg text-muted border-line',
}
export function Badge({ tone = 'neutral', children, dot, title, className }: { tone?: Tone; children: ReactNode; dot?: boolean; title?: string; className?: string }) {
  return (
    <span title={title} className={clsx('inline-flex items-center gap-1.5 whitespace-nowrap rounded-full border px-2 py-0.5 text-xs font-medium', tones[tone], className)}>
      {dot && <span className="size-1.5 rounded-full bg-current" />}
      {children}
    </span>
  )
}

// ---------------------------------------------------------------- Layout pieces

export function PageHeader({ title, subtitle, actions, children }: { title: string; subtitle?: ReactNode; actions?: ReactNode; children?: ReactNode }) {
  return (
    <div className="mb-5 flex flex-wrap items-end justify-between gap-3">
      <div>
        <h1 className="text-xl font-semibold text-ink">{title}</h1>
        {subtitle && <p className="mt-1 max-w-3xl text-sm text-muted">{subtitle}</p>}
        {children}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2 no-print">{actions}</div>}
    </div>
  )
}

export function Card({ title, subtitle, actions, children, className, bodyClass, icon: Icon }: { title?: ReactNode; subtitle?: ReactNode; actions?: ReactNode; children: ReactNode; className?: string; bodyClass?: string; icon?: LucideIcon }) {
  return (
    <section className={clsx('card', className)}>
      {(title || actions) && (
        <header className="flex items-start justify-between gap-3 border-b border-line px-4 py-3">
          <div className="flex items-start gap-2">
            {Icon && <Icon className="mt-0.5 size-4 text-secondary" />}
            <div>
              {title && <h2 className="text-sm font-semibold text-ink">{title}</h2>}
              {subtitle && <p className="mt-0.5 text-xs text-muted">{subtitle}</p>}
            </div>
          </div>
          {actions && <div className="flex shrink-0 items-center gap-2 no-print">{actions}</div>}
        </header>
      )}
      <div className={clsx(bodyClass ?? 'p-4')}>{children}</div>
    </section>
  )
}

export function Stat({ label, value, hint, icon: Icon, tone = 'primary', to }: { label: string; value: ReactNode; hint?: string; icon?: LucideIcon; tone?: Tone; to?: string }) {
  const iconTone: Record<Tone, string> = { primary: 'bg-primary-50 text-primary', teal: 'bg-teal-50 text-teal', success: 'bg-success-50 text-success', warning: 'bg-warning-50 text-warning-700', critical: 'bg-critical-50 text-critical', unknown: 'bg-unknown-50 text-unknown', neutral: 'bg-bg text-muted' }
  const body = (
    <div className={clsx('card flex h-full items-start gap-3 p-4', to && 'transition-colors hover:border-primary/40')}>
      {Icon && <span className={clsx('grid size-9 shrink-0 place-items-center rounded-lg', iconTone[tone])}><Icon className="size-[18px]" /></span>}
      <div className="min-w-0">
        <div className="text-xs font-medium text-muted">{label}</div>
        <div className="mt-0.5 text-2xl font-semibold tabular-nums text-ink">{value}</div>
        {hint && <div className="mt-0.5 text-xs leading-snug text-muted">{hint}</div>}
      </div>
    </div>
  )
  return to ? <Link to={to} className="block">{body}</Link> : body
}

export function Loading({ label = 'Loading…' }: { label?: string }) {
  return <div className="flex items-center justify-center gap-2 p-10 text-sm text-muted"><Loader2 className="size-4 animate-spin" />{label}</div>
}

export function ErrorState({ error, retry }: { error: unknown; retry?: () => void }) {
  const e = error as Error
  const offline = e instanceof ApiError && e.isNetwork
  const forbidden = e instanceof ApiError && e.isForbidden
  return (
    <div className="card flex flex-col items-center gap-2 p-8 text-center">
      <AlertTriangle className="size-6 text-critical" />
      <div className="font-medium">{offline ? 'Cannot reach the TibaReady server' : forbidden ? 'Access denied' : 'Something went wrong'}</div>
      <p className="max-w-md text-sm text-muted">{e?.message}{offline && ' Data shown elsewhere may be out of date. No changes can be saved until the connection returns.'}</p>
      {retry && !forbidden && <Button size="sm" onClick={retry}>Try again</Button>}
    </div>
  )
}

export function Empty({ title, children, icon: Icon = Inbox }: { title: string; children?: ReactNode; icon?: LucideIcon }) {
  return (
    <div className="flex flex-col items-center gap-1.5 p-8 text-center">
      <Icon className="size-6 text-muted/70" />
      <div className="text-sm font-medium">{title}</div>
      {children && <div className="max-w-md text-xs text-muted">{children}</div>}
    </div>
  )
}

export function Notice({ tone = 'primary', icon: Icon, children, className }: { tone?: Tone; icon?: LucideIcon; children: ReactNode; className?: string }) {
  return (
    <div className={clsx('flex items-start gap-2 rounded-lg border px-3 py-2 text-xs leading-relaxed', tones[tone], className)}>
      {Icon && <Icon className="mt-0.5 size-3.5 shrink-0" />}
      <div>{children}</div>
    </div>
  )
}

export function Modal({ open, onClose, title, children, footer, wide }: { open: boolean; onClose(): void; title: string; children: ReactNode; footer?: ReactNode; wide?: boolean }) {
  useEffect(() => {
    if (!open) return
    const h = (e: KeyboardEvent) => e.key === 'Escape' && onClose()
    window.addEventListener('keydown', h)
    return () => window.removeEventListener('keydown', h)
  }, [open, onClose])
  if (!open) return null
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-ink/40 p-4" onMouseDown={onClose}>
      <div role="dialog" aria-modal="true" aria-label={title} className={clsx('card max-h-[90vh] w-full overflow-auto', wide ? 'max-w-2xl' : 'max-w-lg')} onMouseDown={e => e.stopPropagation()}>
        <div className="flex items-center justify-between border-b border-line px-5 py-3">
          <h3 className="font-semibold">{title}</h3>
          <button onClick={onClose} className="text-muted hover:text-ink" aria-label="Close"><X className="size-4" /></button>
        </div>
        <div className="space-y-3 p-5">{children}</div>
        {footer && <div className="flex justify-end gap-2 border-t border-line bg-bg/50 px-5 py-3">{footer}</div>}
      </div>
    </div>
  )
}

export function Field({ label, error, hint, children, required }: { label: string; error?: string; hint?: string; children: ReactNode; required?: boolean }) {
  return (
    <label className="block">
      <span className="label">{label}{required && <span className="text-critical"> *</span>}</span>
      {children}
      {error ? <span className="mt-1 block text-xs text-critical">{error}</span> : hint ? <span className="mt-1 block text-xs text-muted">{hint}</span> : null}
    </label>
  )
}

export function Tabs<T extends string>({ value, onChange, tabs }: { value: T; onChange(v: NoInfer<T>): void; tabs: { value: NoInfer<T>; label: string; count?: number }[] }) {
  return (
    <div className="mb-4 flex gap-1 overflow-x-auto overflow-y-hidden border-b border-line no-print" role="tablist">
      {tabs.map(t => (
        <button key={t.value} role="tab" aria-selected={value === t.value} onClick={() => onChange(t.value)}
          className={clsx('-mb-px whitespace-nowrap border-b-2 px-3 py-2 text-sm font-medium', value === t.value ? 'border-primary text-primary' : 'border-transparent text-muted hover:text-ink')}>
          {t.label}{t.count != null && <span className="ml-1.5 rounded-full bg-bg px-1.5 text-xs text-muted">{t.count}</span>}
        </button>
      ))}
    </div>
  )
}

export function Table({ children, className }: { children: ReactNode; className?: string }) {
  return <div className={clsx('overflow-x-auto', className)}><table className="w-full border-collapse">{children}</table></div>
}

export function DL({ items, cols = 2 }: { items: [string, ReactNode][]; cols?: 1 | 2 | 3 }) {
  return (
    <dl className={clsx('grid gap-x-6 gap-y-3', cols === 3 ? 'sm:grid-cols-3' : cols === 2 ? 'sm:grid-cols-2' : '')}>
      {items.map(([k, v]) => (
        <div key={k}>
          <dt className="text-xs text-muted">{k}</dt>
          <dd className="mt-0.5 text-sm text-ink">{v ?? '—'}</dd>
        </div>
      ))}
    </dl>
  )
}

export function Select<T extends string>({ value, onChange, options, placeholder, className, ariaLabel }: { value: T | ''; onChange(v: NoInfer<T> | ''): void; options: { value: NoInfer<T>; label: string }[]; placeholder?: string; className?: string; ariaLabel?: string }) {
  return (
    <select aria-label={ariaLabel ?? placeholder} className={clsx('input w-auto py-1.5', className)} value={value} onChange={e => onChange(e.target.value as T | '')}>
      {placeholder !== undefined && <option value="">{placeholder}</option>}
      {options.map(o => <option key={o.value} value={o.value}>{o.label}</option>)}
    </select>
  )
}
