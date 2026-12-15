import { createContext, useCallback, useContext, useState, type ReactNode } from 'react'
import { CheckCircle2, AlertTriangle, X } from 'lucide-react'

interface Toast { id: number; kind: 'success' | 'error'; text: string }
const Ctx = createContext<{ success(t: string): void; error(t: string): void } | null>(null)

export function ToastProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<Toast[]>([])
  const push = useCallback((kind: Toast['kind'], text: string) => {
    const id = Date.now() + Math.random()
    setItems(xs => [...xs, { id, kind, text }])
    setTimeout(() => setItems(xs => xs.filter(x => x.id !== id)), kind === 'error' ? 8000 : 4000)
  }, [])
  const api = { success: (t: string) => push('success', t), error: (t: string) => push('error', t) }
  return (
    <Ctx.Provider value={api}>
      {children}
      <div className="fixed bottom-4 right-4 z-[100] flex w-96 flex-col gap-2 no-print" role="status" aria-live="polite">
        {items.map(t => (
          <div key={t.id} className={`card flex items-start gap-2 p-3 text-sm ${t.kind === 'error' ? 'border-critical/40' : 'border-success/40'}`}>
            {t.kind === 'error' ? <AlertTriangle className="mt-0.5 size-4 shrink-0 text-critical" /> : <CheckCircle2 className="mt-0.5 size-4 shrink-0 text-success" />}
            <span className="flex-1">{t.text}</span>
            <button onClick={() => setItems(xs => xs.filter(x => x.id !== t.id))} aria-label="Dismiss" className="text-muted hover:text-ink"><X className="size-4" /></button>
          </div>
        ))}
      </div>
    </Ctx.Provider>
  )
}

export function useToast() {
  const v = useContext(Ctx)
  if (!v) throw new Error('useToast outside provider')
  return v
}
