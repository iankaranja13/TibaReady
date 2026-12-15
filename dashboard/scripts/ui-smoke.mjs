// UI smoke test: drives a headless Edge/Chrome over the DevTools protocol against the
// running dev server, logs in with a demo account, visits every route, and reports
// console errors, crashed views and screenshots. Usage:
//   npm run dev   (in another terminal)
//   node scripts/ui-smoke.mjs [baseUrl] [browserPath] [outDir]
import { spawn } from 'node:child_process'
import { mkdirSync, writeFileSync, mkdtempSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

const BASE = process.argv[2] ?? 'http://localhost:5173'
const BROWSER = process.argv[3] ?? 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe'
const OUT = process.argv[4] ?? join(tmpdir(), 'tibaready-shots')
mkdirSync(OUT, { recursive: true })
const PORT = 9333
const profile = mkdtempSync(join(tmpdir(), 'tr-edge-'))
const proc = spawn(BROWSER, ['--headless=new', `--remote-debugging-port=${PORT}`, `--user-data-dir=${profile}`, '--window-size=1440,900', '--no-first-run', '--disable-gpu', 'about:blank'], { stdio: 'ignore' })
const sleep = ms => new Promise(r => setTimeout(r, ms))

let target
for (let i = 0; i < 40 && !target; i++) { try { target = (await (await fetch(`http://127.0.0.1:${PORT}/json/list`)).json()).find(t => t.type === 'page') } catch { await sleep(250) } }
if (!target) { console.error('Browser did not start'); proc.kill(); process.exit(1) }
const ws = new WebSocket(target.webSocketDebuggerUrl)
await new Promise(r => ws.addEventListener('open', r, { once: true }))
let id = 0; const pending = new Map(); const errors = []
ws.addEventListener('message', ev => {
  const m = JSON.parse(ev.data)
  if (m.id && pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id) }
  if (m.method === 'Runtime.exceptionThrown') errors.push(m.params.exceptionDetails.exception?.description?.split('\n')[0] ?? m.params.exceptionDetails.text)
  if (m.method === 'Runtime.consoleAPICalled' && ['error', 'warning'].includes(m.params.type)) errors.push(`console.${m.params.type}: ${m.params.args.map(a => a.value ?? a.description ?? '').join(' ').slice(0, 200)}`)
})
const send = (method, params = {}) => new Promise(r => { const i = ++id; pending.set(i, r); ws.send(JSON.stringify({ id: i, method, params })) })
const evalJs = async expr => (await send('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true })).result?.result?.value
await send('Runtime.enable'); await send('Page.enable')
const go = async (url, wait = 1800) => { await send('Page.navigate', { url }); await sleep(wait) }
const shot = async name => { const r = await send('Page.captureScreenshot', { format: 'png' }); writeFileSync(join(OUT, `${name}.png`), Buffer.from(r.result.data, 'base64')) }

await go(BASE, 1000)
for (let i = 0; i < 120 && !(await evalJs(`!!document.querySelector('input[type=password]')`)); i++) await sleep(500) // first load: Vite pre-bundles deps
await shot('00-login')
if (!(await evalJs(`!!document.querySelector('input[type=password]')`))) { console.error('Login form never rendered. Errors:\n' + errors.join('\n')); ws.close(); proc.kill(); process.exit(1) }
await evalJs(`(() => { const set = (sel, v) => { const el = document.querySelector(sel); const d = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value'); d.set.call(el, v); el.dispatchEvent(new Event('input', { bubbles: true })) };
  set('input[type=email]', '${process.env.DEMO_USER ?? 'amina'}@demo.tibaready.ke'); set('input[type=password]', 'TibaDemo!2026'); document.querySelector('form button[type=submit]').click() })()`)
await sleep(2000)
const ids = await evalJs(`(() => { const db = JSON.parse(localStorage.getItem('tibaready.demo.db')); return {
  ref: db.referrals.find(r => r.status === 'escalated' && r.referringFacilityId === 'fac_rongai')?.id,
  esc: db.escalations.find(e => e.status === 'open')?.id,
  app: db.applications.find(a => a.status === 'under_review')?.id } })()`)
const routes = [
  ['01-dashboard', '/'], ['02-referrals', '/referrals'], ['03-referral-detail', `/referrals/${ids.ref}`],
  ['04-facilities', '/facilities'], ['05-register', '/facilities/register'], ['06-applications', '/facilities/applications'],
  ['07-pending', '/facilities/pending'], ['08-app-review', `/facilities/applications/${ids.app}`], ['09-network', '/network'],
  ['10-facility-profile', '/network/fac_gilgil'], ['11-readiness', '/readiness'], ['11b-readiness-fresh', '/readiness?tab=freshness'],
  ['11c-readiness-insights', '/readiness?tab=insights'], ['11d-readiness-history', '/readiness?tab=history'], ['12-escalations', '/escalations'],
  ['13-escalation-detail', `/escalations/${ids.esc}`], ['14-analytics', '/analytics'], ['15-notifications', '/notifications'],
  ['16-users', '/users'], ['17-settings', '/settings'], ['18-simulator', '/simulator'],
]
const results = []
for (const [name, path] of routes) {
  const before = errors.length
  await go(BASE + path, 2200)
  const info = await evalJs(`({ crashed: !!document.querySelector('[data-testid=view-error]'), errorCard: /Something went wrong|Access denied|Cannot reach/.test(document.querySelector('main')?.innerText ?? ''), h1: document.querySelector('main h1')?.innerText ?? '', login: !!document.querySelector('input[type=password]'), overflowX: document.documentElement.scrollWidth > window.innerWidth + 2 })`)
  await shot(name)
  results.push({ name, path, ...info, newErrors: errors.slice(before) })
}
ws.close(); proc.kill()
let bad = 0
for (const r of results) {
  const problem = r.crashed || r.errorCard || r.login || r.newErrors.length || r.overflowX
  if (problem) bad++
  console.log(`${problem ? '✗' : '✓'} ${r.name.padEnd(24)} ${r.h1.slice(0, 40).padEnd(40)} ${r.crashed ? 'CRASHED ' : ''}${r.errorCard ? 'ERROR-CARD ' : ''}${r.login ? 'LOGGED-OUT ' : ''}${r.overflowX ? 'H-OVERFLOW ' : ''}${r.newErrors.join(' | ').slice(0, 300)}`)
}
console.log(`\n${results.length - bad}/${results.length} routes clean · screenshots in ${OUT}`)
process.exit(bad ? 1 : 0)
