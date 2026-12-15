import type { ReactNode } from 'react'

/**
 * Chart series colours (validated with the dataviz palette validator, light mode, adjacent pairs).
 * Order matters: submitted, declined, accepted, completed. Orange is < 3:1 on white, so every
 * chart using it ships a legend AND a table view.
 */
export const SERIES = {
  submitted: '#257de0',
  declined: '#f47230',
  accepted: '#159A9C',
  completed: '#6a4ce2',
} as const
export const SINGLE = '#257de0'

export const axisProps = {
  tick: { fill: '#718096', fontSize: 11 },
  axisLine: { stroke: '#E2E8F0' },
  tickLine: false,
} as const
export const gridProps = { stroke: '#EEF1F4', vertical: false } as const

export function ChartTooltip({ active, payload, label, labelFormatter }: { active?: boolean; payload?: { name: string; value: number; color: string }[]; label?: string; labelFormatter?: (l: string) => ReactNode }) {
  if (!active || !payload?.length) return null
  return (
    <div className="card px-3 py-2 text-xs">
      <div className="mb-1 font-medium text-ink">{labelFormatter ? labelFormatter(String(label)) : label}</div>
      {payload.map(p => (
        <div key={p.name} className="flex items-center gap-2 text-ink">
          <span className="size-2 rounded-full" style={{ background: p.color }} />
          <span className="text-muted">{p.name}</span>
          <span className="ml-auto pl-4 font-medium tabular-nums">{p.value}</span>
        </div>
      ))}
    </div>
  )
}

export function Legend({ items }: { items: { label: string; color: string }[] }) {
  return (
    <div className="flex flex-wrap gap-x-4 gap-y-1 text-xs text-ink">
      {items.map(i => <span key={i.label} className="flex items-center gap-1.5"><span className="h-0.5 w-3 rounded" style={{ background: i.color, height: 3 }} />{i.label}</span>)}
    </div>
  )
}
