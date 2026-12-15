# TibaReady — County Administration Dashboard

Web dashboard that county health teams use to oversee emergency maternal and newborn referrals, facility
onboarding and verification, facility readiness, escalations and network performance. The Android app
(the facility side) is developed separately. Both clients share the backend described in
[`docs/api-contract.md`](../docs/api-contract.md) (the older `docs/BACKEND_CONTRACT.md` is superseded).

> **Prototype.** All data in demo mode is synthetic. This system requires clinical, privacy, security and
> regulatory validation before it is used with real patient data. It does not make clinical decisions:
> it does not diagnose, triage, accept or reject patients, and it does not override facility decisions.

## Stack

React 19 · TypeScript · Vite 7 · Tailwind CSS v4 · React Router 7 · TanStack Query 5 · React Hook Form + Zod ·
Recharts · lucide-react.

## Setup

Requirements: Node 20+ and npm.

```bash
cd dashboard
npm install
cp .env.example .env.local     # optional; demo mode is the default
npm run dev                    # http://localhost:5173
```

| Variable | Meaning |
|---|---|
| `VITE_DATA_MODE` | `demo` (default): an in-browser synthetic store that enforces backend rules. `http`: the real REST backend. |
| `VITE_API_BASE_URL` | Backend base URL, used in `http` mode only. It must be HTTPS outside localhost; the app warns otherwise. |
| `VITE_POLL_INTERVAL_MS` | Background refresh interval (default 15000). Used in addition to push events. |

**Never put secrets in `VITE_*` variables.** They are compiled into public JavaScript. The dashboard needs
no service-role key, AI API key or database credential. All of those belong on the backend.

Other scripts:

| Command | What it does |
|---|---|
| `npm run build` | Type-check, then produce a production bundle in `dist/` |
| `npm run typecheck` | Type-check only |
| `npm run preview` | Serve the built bundle |
| `npm run verify` | Headless run of demo scenarios A–D plus rule checks against the demo backend |
| `node scripts/ui-smoke.mjs http://localhost:5173 "<path to Edge/Chrome>" <outDir>` | Headless browser smoke test: logs in, visits every route, and checks for crashes, error cards, page overflow and console errors. Saves screenshots. Set `DEMO_USER=peter` (or `grace`, `james`) to run as another role. |

## Demo accounts

The password for every demo account is `TibaDemo!2026`. The login screen also has one-click buttons.

| Account | Role | What it can do |
|---|---|---|
| amina@demo.tibaready.ke | County Referral Coordinator | Live referrals with clinical summary, coordination, escalations |
| peter@demo.tibaready.ke | County Health Administrator | Facility registration, application review, verification, facility status, users. **No** clinical detail |
| grace@demo.tibaready.ke | County MNH Coordinator | Read-only oversight, analytics, clinical summary |
| james@demo.tibaready.ke | System Administrator | Users and roles, thresholds, audit. **No** clinical detail |
| baringo@demo.tibaready.ke | Coordinator, Baringo County | Used to demonstrate county isolation |

The **Android Simulator** page appears in demo mode only. It performs the actions that, in production,
come from facility staff on Android: creating and routing referrals, accepting or declining them,
recording transfer, arrival and completion, updating readiness, submitting onboarding applications and
accepting invitations. It can also simulate going offline. **Reset demo data** restores the seed.

## Demo walkthrough

**A — Register, verify and approve a facility** (sign in as peter)
1. Go to Facility Management → Register Facility and complete the five steps. The registration code must be unique.
2. On submission, the facility appears under Pending Verification with every capability *unverified*.
3. Open the application, then verify or decline each capability and approve it. If a receiving category
   has no verified capability behind it, approval removes that category.
4. The facility is now Active in the Facility Network. In the Simulator, set its readiness. It can then
   appear as eligible for matching.

**B — PPH referral** (sign in as amina, with the Simulator in a second tab)
1. In the Simulator, create a postpartum haemorrhage referral and send it to an eligible facility. Only
   eligible facilities can be chosen.
2. Decline with a reason such as *blood unavailable*, then send to another facility and accept.
3. Record transferred → in transit → arrived → completed. The referral detail page updates live, showing
   decisions with a readiness snapshot taken at decision time, plus the timeline and response times.

**C — Stale readiness** (any role)
- Gilgil Sub-County Hospital last reported readiness about 31 hours ago. Under Facility Readiness and on
  its profile, every resource shows **Unknown**, and the stale value appears only in a tooltip. It is
  excluded from matching, and referrals involving it are flagged.

**D — Multiple declines → escalation** (sign in as amina)
1. In the Simulator, decline a referral at two facilities. At the threshold, the backend opens a
   *multiple declines* escalation and sends notifications.
2. In Escalations, assign it to yourself, start it, log contacts and notes, then resolve it. *Receiving
   facility confirmed* is accepted only if a facility has actually recorded acceptance. The county cannot
   record acceptance on a facility's behalf.

The seed data also includes an overdue PPH referral, a referral in transit, an APH accepted at a facility
with stale readiness, and four applications in different states (submitted, under review, info required
and rejected).

## Architecture

```
src/
  api/
    types.ts          shared domain model (wire contract)
    client.ts         TibaApi interface, ApiError, AndroidSimulator interface
    index.ts          picks the demo or http adapter from VITE_DATA_MODE
    demo/             synthetic store: enforces auth, county scope, permissions, transitions, redaction,
                      audit and notifications; BroadcastChannel stands in for realtime
    http/httpApi.ts   REST adapter for the real backend (bearer token; SSE via a single-use ticket)
  domain/             labels, role→permission matrix, pure rules (eligibility, freshness, metrics)
  app/                auth, connection status, query hooks, navigation, layout, routes
  components/         UI kit, domain badges, toasts, error boundary
  pages/              one folder or file per section
scripts/              verify-demo.mjs, ui-smoke.mjs
```

Design rules the code follows:
- **The backend is authoritative.** Permissions in the UI only hide or disable controls. The server must
  enforce every rule (see the contract). The demo store enforces them too, so the UI is tested against
  realistic rejections.
- **No optimistic updates and no fabricated success.** Each mutation waits for the server and then
  re-fetches. Errors are shown as they are.
- **The connection indicator reflects real request outcomes.** It shows connected, reconnecting, offline
  or session expired, and in demo mode it reads "Connected (demo store)".
- **Concepts stay separate.** Administrative status, registered capability, verified capability,
  operational readiness and case-specific acceptance are never merged into a single "available" flag.
- **Readiness older than the freshness threshold is Unknown** wherever it appears.
- **Thresholds are administrative coordination targets, not clinical triage rules.** They are editable
  only by the system administrator, and every change is audited.
- **AI content is labelled** as AI-generated, for information only, and requiring clinical judgement.
  The dashboard never calls an AI provider directly.

## Connecting to the Django API

```bash
# backend (from /backend)
python manage.py migrate && python manage.py load_seed_data && python manage.py runserver

# dashboard (from /dashboard)
cp .env.example .env.local      # VITE_DATA_MODE=http, VITE_API_BASE_URL=http://127.0.0.1:8000/api/v1
npm run dev
```

Sign in with a seeded county account, e.g. `admin@tibaready.demo` / `TibaReady2026!` (synthetic). Facility accounts are refused by the dashboard.

- `src/api/http/httpClient.ts` — JWT login, refresh and `Authorization: Bearer` on every request (tokens in `sessionStorage`).
- `src/api/http/maps.ts` — thin adapters from Django snake_case/enums to dashboard types.
- `src/api/http/httpApi.ts` — the `TibaApi` implementation. Unsupported operations reject with a clear 501-style error.
- Live smoke test (backend running and seeded): `node scripts/verify-http.mjs`.
