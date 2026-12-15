import { config } from '@/config'
import type { AndroidSimulator, TibaApi } from './client'
import { demoApi, demoSimulator } from './demo/demoApi'
import { httpApi } from './http/httpApi'

export const api: TibaApi = config.dataMode === 'http' ? httpApi : demoApi
/** Only available with synthetic demo data; null when connected to a real backend. */
export const simulator: AndroidSimulator | null = config.dataMode === 'demo' ? demoSimulator : null

export * from './client'
export type * from './types'
