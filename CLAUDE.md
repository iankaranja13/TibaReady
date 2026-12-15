# TibaReady

AI-assisted maternal emergency referral coordination platform for Kenyan healthcare facilities.
One shared backend and database serve three interfaces:

1. **Referring facility** – Android app (create referrals, track progress).
2. **Receiving facility** – Android app (review, accept/decline, maintain readiness).
3. **County administration** – React + TypeScript dashboard (register/verify facilities, monitor referrals, readiness, escalations, analytics).

This repo's current focus: the **Django backend** (`backend/`), branch `backend/django-setup`.

## Stack
- Django + Django REST Framework, SimpleJWT auth, PostgreSQL, django-filter, django-cors-headers.
- Config via environment variables (`backend/.env.example`); never commit secrets.
- Apps: `core`, `accounts`, `facilities`, `referrals`, `escalations`, `audit`, `notifications`.

## Where to read more
- `docs/backend-design-rules.md` – binding design rules for the backend (read before changing models).
- `docs/master-prompt.md` – (TODO: paste the full county dashboard master prompt here; entities in its section 17 drive the schema).

## Non-negotiables (summary)
- Keep separate: administrative status vs verified capability vs current readiness vs case-specific acceptance.
- Stale readiness is UNKNOWN, never AVAILABLE.
- History is never deleted: referral events, decisions, verifications, audit logs are append-only; FKs use PROTECT.
- Permissions and county isolation are enforced server-side.
- Patient references only (no names); synthetic data only; clinical notes permission-gated.
- No destructive migrations or production config changes without explicit approval.
