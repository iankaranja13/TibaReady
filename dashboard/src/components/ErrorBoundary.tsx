import { Component, type ReactNode } from 'react'
import { AlertTriangle } from 'lucide-react'

/** Catches render errors so one broken view never blanks the whole dashboard. */
export class ErrorBoundary extends Component<{ children: ReactNode; resetKey?: string }, { error: Error | null }> {
  state = { error: null as Error | null }
  static getDerivedStateFromError(error: Error) { return { error } }
  componentDidUpdate(prev: { resetKey?: string }) { if (prev.resetKey !== this.props.resetKey && this.state.error) this.setState({ error: null }) }
  componentDidCatch(error: Error) { console.error('View crashed:', error.message) }
  render() {
    if (!this.state.error) return this.props.children
    return (
      <div className="card flex flex-col items-center gap-2 p-8 text-center" data-testid="view-error">
        <AlertTriangle className="size-6 text-critical" />
        <div className="font-medium">This view failed to load</div>
        <p className="max-w-md text-sm text-muted">{this.state.error.message}</p>
        <button className="link text-sm" onClick={() => this.setState({ error: null })}>Try again</button>
      </div>
    )
  }
}
