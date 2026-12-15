# TibaReady API Contract & Build Tracker (v1)

Base URL: `/api/v1/` | Auth Header: `Authorization: Bearer <access_token>`

> **Implementation notes (sections 1–2):** enum inputs and filters are accepted case-insensitively (`APPROVED` or `approved`); responses use the stored lowercase values (e.g. `unknown`, `active`). Readiness staleness uses the staff-entered `last_updated` timestamp (not `updated_at`, which changes on any save) with a per-county `County.readiness_freshness_hours`, falling back to `READINESS_FRESHNESS_HOURS`.

> **Implementation notes (sections 3–4):**
> - `required_resources` (and `?required_capabilities=`) use capability codes (`blood_transfusion`, `operating_theatre`, `anaesthesia`, `obstetric_services`, `maternity`, `critical_care`, `neonatal_care`, ...). Capabilities that map to a live readiness resource must be fresh `AVAILABLE` (or `LIMITED` with `?allow_limited=true`); others (e.g. `bemonc`, `laboratory`) need verification only.
> - Referral clinical text is accepted as `original_notes`; `clinician_confirmed` marks the AI notes as clinician-confirmed.
> - Decision body: `{decision, reason, decline_reason?}`; `reason` is mandatory on DECLINED, `decline_reason` is an optional category (`blood_unavailable`, `theatre_unavailable`, `specialist_unavailable`, `maternity_capacity`, `service_unavailable`, `other`) used by analytics.
> - **Added (not in original contract):** `POST /api/v1/referrals/{id}/reroute/` `{receiving_facility}` lets the referring facility send a DECLINED/ESCALATED referral to another facility. Without it there is no workflow path from a decline to a second facility accepting.
> - `ACTIVE` referrals = everything except `completed`. `in_transit` KPI counts `transferred` + `in_transit`. Acceptance/decline rates use recorded decisions as denominator; completion rate = completed / referrals ever accepted.
> - `POST /referrals/draft-ai/` returns 503 `{code: "ai_unavailable"}` when `ANTHROPIC_API_KEY` is unset or the AI call fails; referrals never depend on it. Not yet exercised against the live Claude API (tests mock the client).
> - **CSV export (county roles only, audited):** `GET /api/v1/referrals/?export=csv` (honours the list filters; columns `referral_id, patient_reference, emergency_category, referring_facility, receiving_facility, status, created_at, updated_at`; no names or clinical text; formula-injection safe) and `GET /api/v1/analytics/?export=csv` (`section,metric,value` rows incl. rate denominators and decline reasons).
> - `draft-ai` uses `claude-sonnet-5-5` by default (`ANTHROPIC_MODEL` to change, e.g. `claude-haiku-5-5`); matching never calls Claude.
> - Check coverage any time: `python manage.py contract_checklist`.
> - Seed demo data: `python manage.py load_seed_data [path.json]` (idempotent, synthetic only).

## 1. Auth & Users (`accounts`)
- [x] `POST /api/v1/auth/login/` — Body: `{ "email": "...", "password": "..." }` → `{ "access": "...", "refresh": "...", "user": { "id", "email", "full_name", "role", "county", "facility" } }`
- [x] `POST /api/v1/auth/refresh/` — Body: `{ "refresh": "..." }` → `{ "access": "..." }`
- [x] `GET /api/v1/auth/me/` → Current user profile & permissions
- [x] `GET /api/v1/users/` — County-scoped user list (Admin only)

## 2. Facilities, Capabilities & Readiness (`facilities`)
- [x] `GET /api/v1/facilities/` — Filters: `?admin_status=`, `?sub_county=`, `?level=`, `?can_receive=`
- [x] `GET /api/v1/facilities/{id}/` — Full profile + separate `declared_capabilities`, `verified_capabilities`, and `readiness` (with computed `is_stale` and effective `UNKNOWN` status)
- [x] `PATCH /api/v1/facilities/{id}/` — Update profile/status (`ACTIVE`, `SUSPENDED`, `INACTIVE`), writes `AuditLog`
- [x] `POST /api/v1/facilities/applications/` — Register new facility / submit onboarding application (`SUBMITTED`)
- [x] `GET /api/v1/facilities/applications/` — List applications (`SUBMITTED`, `UNDER_REVIEW`, `INFO_REQUIRED`, `APPROVED`, `REJECTED`)
- [x] `POST /api/v1/facilities/applications/{id}/decision/` — Body: `{ "decision": "APPROVED|REJECTED|INFO_REQUIRED", "reason": "..." }` (reason mandatory for `REJECTED`, writes `AuditLog`)
- [x] `POST /api/v1/facilities/{id}/capabilities/{cap_id}/verify/` — Body: `{ "outcome": "VERIFIED|REJECTED", "notes": "..." }` (append-only `FacilityVerification` + `AuditLog`)
- [x] `GET /api/v1/facilities/readiness/` — County-wide readiness matrix (returns `UNKNOWN` if `updated_at` exceeds county freshness window)
- [x] `POST /api/v1/facilities/{id}/readiness/` — Facility staff updates resource status (`AVAILABLE`, `LIMITED`, `UNAVAILABLE`), appends to readiness history

## 3. Referrals, AI Structuring & Matching (`referrals`)
- [x] `POST /api/v1/referrals/draft-ai/` — Body: `{ "raw_notes": "...", "language": "en|sw" }` → `{ "ai_structured_notes": { "situation", "background", "observations" }, "missing_fields": [], "bilingual_summary": { "en", "sw" } }`
- [x] `GET /api/v1/referrals/match/` — Query: `?required_capabilities=blood_transfusion,operating_theatre` → Deterministic eligible facilities (`admin_status=ACTIVE` + verified capability + fresh `AVAILABLE` readiness)
- [x] `GET /api/v1/referrals/` — Filters: `?status=`, `?emergency_category=`, `?referring_facility=`, `?receiving_facility=` (clinical notes hidden from unauthorized roles)
- [x] `POST /api/v1/referrals/` — Nurse creates referral (`patient_reference`, `original_notes`, `ai_structured_notes`, `clinician_confirmed`, `required_resources`, `receiving_facility`) → `SUBMITTED` / `AWAITING_RESPONSE`
- [x] `GET /api/v1/referrals/{id}/` — Detail + append-only `events` timeline + `decisions`
- [x] `POST /api/v1/referrals/{id}/decision/` — Receiving facility clinician only (`ACCEPTED|DECLINED`, `reason` required on decline)
- [x] `POST /api/v1/referrals/{id}/status/` — Service-validated transitions (`TRANSFERRED`, `IN_TRANSIT`, `ARRIVED`, `COMPLETED`, `ESCALATED`)

## 4. Escalations, Overview & Audit (`escalations`, `audit`, `notifications`)
- [x] `GET /api/v1/escalations/` — Queue (`OPEN`, `ASSIGNED`, `RESOLVED`)
- [x] `POST /api/v1/escalations/{id}/assign/` — Assign coordinator + `AuditLog`
- [x] `POST /api/v1/escalations/{id}/notes/` — Append `CoordinationNote`
- [x] `POST /api/v1/escalations/{id}/resolve/` — Body: `{ "resolution_category": "...", "notes": "..." }` + `AuditLog`
- [x] `GET /api/v1/dashboard/overview/` — KPIs (`active`, `awaiting_acceptance`, `accepted`, `in_transit`, `escalated`, `active_facilities`), `immediate_attention` alerts, readiness counts, and recent referrals
- [x] `GET /api/v1/analytics/` — Deterministic rates (keeping `ACCEPTED != COMPLETED`) & decline reason breakdown
- [x] `GET /api/v1/notifications/` & `POST /api/v1/notifications/{id}/read/`
- [x] `GET /api/v1/audit-logs/` — Read-only `AuditLog` feed

---

## Dashboard extensions (additive)

Added for the React county dashboard; existing endpoints and field names are unchanged.

- **Pagination:** every list accepts `?page_size=` (default 25, max 500).
- `GET /facilities/?expand=full` — list rows use the full detail shape (contacts, capabilities, readiness cells with `updated_by_id`).
- `GET /facilities/readiness/history/` — county roles; filters `facility`, `resource`, `from`; newest first.
- `GET /referrals/` rows now include `first_response_at`, `accepted_at`, `transferred_at`, `arrived_at`, `completed_at`, `required_resources`, `created_by`, `created_at`, `is_escalated`. Clinical fields stay hidden from county roles.
- `GET /referrals/decisions/` — county roles; filters `referral`, `receiving_facility`; includes `responsible_user_name` and `readiness_snapshot`.
- `GET /escalations/?referral=<uuid>` filter; escalation rows include `raised_by_role`.
- `GET /audit-logs/?entity_id=` filter.
- `GET /users/?assignable=1` — any county user; active coordinators and admins only. The plain list remains admin-only.
- `GET /dashboard/overview/` includes a `settings` block (`response_threshold_minutes`, `critical_response_threshold_minutes`, `readiness_freshness_hours`, `multiple_decline_threshold`).
- `ruptured_ectopic` is an accepted `emergency_category`.

Not implemented by the API (the dashboard reports these as unsupported rather than faking them): saving or editing draft applications, application notes, referral-level coordination status, escalation "in progress", user invite/edit, county settings edit, `reverification_requested`.
