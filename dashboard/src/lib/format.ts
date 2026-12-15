export function fmtDateTime(iso?: string) {
  if (!iso) return '—'
  return new Date(iso).toLocaleString('en-KE', { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit', hour12: false })
}
export function fmtDate(iso?: string) {
  if (!iso) return '—'
  return new Date(iso).toLocaleDateString('en-KE', { day: '2-digit', month: 'short', year: 'numeric' })
}
export function fmtTime(iso?: string) {
  if (!iso) return '—'
  return new Date(iso).toLocaleTimeString('en-KE', { hour: '2-digit', minute: '2-digit', hour12: false })
}
export function fmtDuration(minutes: number | null | undefined) {
  if (minutes == null || Number.isNaN(minutes)) return '—'
  if (minutes < 1) return '<1 min'
  if (minutes < 60) return `${Math.round(minutes)} min`
  const h = Math.floor(minutes / 60)
  const m = Math.round(minutes % 60)
  if (h < 48) return m ? `${h} h ${m} min` : `${h} h`
  return `${Math.floor(h / 24)} d ${h % 24} h`
}
export function fmtAgo(iso?: string, now = Date.now()) {
  if (!iso) return '—'
  const m = (now - new Date(iso).getTime()) / 60000
  if (m < 1) return 'just now'
  return `${fmtDuration(m)} ago`
}
export function fmtPct(x: number | null | undefined) {
  return x == null ? '—' : `${(x * 100).toFixed(1)}%`
}

/** CSV export with formula-injection protection. */
export function downloadCsv(filename: string, rows: (string | number | null | undefined)[][]) {
  const esc = (v: string | number | null | undefined) => {
    let s = v == null ? '' : String(v)
    if (/^[=+\-@\t\r]/.test(s)) s = `'${s}`
    return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s
  }
  const csv = rows.map(r => r.map(esc).join(',')).join('\r\n')
  const blob = new Blob(['﻿' + csv], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url; a.download = filename; a.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
