const mode = (import.meta.env.VITE_DATA_MODE ?? 'demo') as 'demo' | 'http'

export const config = {
  dataMode: mode === 'http' ? 'http' : 'demo',
  apiBaseUrl: (import.meta.env.VITE_API_BASE_URL ?? (mode === 'http' ? 'http://127.0.0.1:8000/api/v1' : '')).replace(/\/$/, ''),
  pollIntervalMs: Number(import.meta.env.VITE_POLL_INTERVAL_MS ?? 15000) || 15000,
} as const

if (config.dataMode === 'http' && !config.apiBaseUrl) {
  console.error('VITE_DATA_MODE=http but VITE_API_BASE_URL is not set.')
}
if (config.dataMode === 'http' && config.apiBaseUrl.startsWith('http://') && !/localhost|127\.0\.0\.1/.test(config.apiBaseUrl)) {
  console.error('VITE_API_BASE_URL must use HTTPS outside local development.')
}
