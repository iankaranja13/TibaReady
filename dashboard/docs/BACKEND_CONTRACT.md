# TibaReady backend contract: County Dashboard

This document is what the backend must provide for the County Administration Dashboard to run in
`VITE_DATA_MODE=http`. It is meant to be shared with the backend and Android developers.

- **Wire types.** `src/api/types.ts` is the canonical type definition. Enum values are snake_case strings
  and must be identical across the backend, the Android app and the dashboard.
- **Reference implementation.** The demo adapter, `src/api/demo/demoApi.ts`, implements every rule below
  in memory. Use it as an executable specification.
- **Not yet tested against a server.** The HTTP adapter, `src/api/http/httpApi.ts`, has not been run
  against a real backend, because none existed when this was written.

## 1. General conventions

- JSON over HTTPS. Timestamps are ISO-8601 UTC strings. IDs are opaque strings.
- `Authorization: Bearer <token>` on every request except `/auth/login` and `/health`. Cookies are not
  used (`credentials: 'omit'`).
- **Errors** return a non-2xx status with the body `{ "message": "human readable", "code": "optional_machine_code" }`.
  The dashboard shows `message` to the user as-is, so it must be safe to display.
  - `401` means the session is invalid or expired. The dashboard drops the token and shows "session expired".
  - `403` means the caller lacks permission or is outside their county.
  - `404` means not found, *or* the record belongs to another county. Return 404 rather than 403 so other
    counties' IDs are not revealed.
  - `409` means a conflict or an invalid state transition, for example a duplicate registration code or
    approving an application that is not under review.
  - `422` means a validation failure.
- `204` with no body is acceptable for mutations typed `void`.
- **Never return fabricated or default data when a dependency fails.** Return an error instead.

## 2. Authentication and session

| Method & path | Body | Returns |
|---|---|---|
| `POST /auth/login` | `{ email, password, client: "county_dashboard" }` | `Session` |
| `POST /auth/logout` | — | 204 |
| `GET /auth/session` | — | `Session` (refreshed) |
| `GET /health` | — | `{ serverTime }` (no auth). Used as the connection heartbeat about every 20 s |

`Session = { token, user, county, permissions[], expiresAt }`. Rules:

- `permissions` must be computed **server-side** from the role. The dashboard's
  `src/domain/permissions.ts` matrix is a reference only.
- Only users with a **county role** (`county_referral_coordinator`, `county_health_administrator`,
  `county_mnh_coordinator`, `system_administrator`) and status `active` may log in with
  `client: "county_dashboard"`. Facility staff get 403.
- The session token must be short-lived (the demo uses 8 h) and revocable. The dashboard stores it in
  `sessionStorage`.
- Every request is scoped to `session.county.id`. **A county user must never read or modify another
  county's data.**

## 3. Permission matrix (backend must enforce)

| Permission | Coordinator | Health admin | MNH coordinator | Sys admin |
|---|:-:|:-:|:-:|:-:|
| referrals:read | ✓ | ✓ | ✓ | ✓ |
| clinical:read | ✓ | | ✓ | |
| referrals:coordinate | ✓ | | | |
| escalations:manage | ✓ | | | |
| facilities:read | ✓ | ✓ | ✓ | ✓ |
| facilities:register / applications:review / facilities:edit / facilities:status | | ✓ | | ✓ |
| readiness:read, analytics:read | ✓ | ✓ | ✓ | ✓ |
| reports:export | ✓ | ✓ | ✓ | |
| users:read | ✓ | ✓ | | ✓ |
| users:manage | | ✓ | | ✓ |
| users:manage_county_roles, settings:manage | | | | ✓ |
| audit:read | | ✓ | | ✓ |

**Clinical redaction.** If the caller lacks `clinical:read`, every `Referral.clinical` must be `null`
in *every* response: snapshot, referral detail, search and exports. Hiding it in the UI is not enough.

## 4. Read endpoints

| Method & path | Returns | Notes |
|---|---|---|
| `GET /county/snapshot` | `Snapshot` | Facilities, latest readiness per facility and resource, referrals (recent window, e.g. 90 days), decisions, escalations, users (public fields), settings, `serverTime`. All county-scoped |
| `GET /county/referrals/:id` | `ReferralDetail` | `{ referral, events, decisions, notes, escalations }` |
| `GET /county/facilities/:id` | `{ facility, readinessHistory, audit }` | `audit` only if `audit:read`, otherwise `[]` |
| `GET /county/readiness/history?facilityId&resource&from` | `ReadinessRecord[]` | Newest first |
| `GET /county/facility-applications` | `FacilityApplication[]` | |
| `GET /county/facility-applications/:id` | `FacilityApplication` | Includes `history` |
| `GET /county/facilities/registration-code-availability?code&excludeApplicationId` | `{ available, conflict? }` | Checks both facilities and open applications |
| `GET /county/notifications` | `AppNotification[]` | Only notifications relevant to the caller's role (see §9) |
| `GET /county/users` | `User[]` | Requires `users:read` |
| `GET /county/audit?entityType&entityId&limit` | `AuditEntry[]` | Requires `audit:read` |

The snapshot model is chosen for simplicity at county scale, roughly hundreds of referrals per month. If
volumes grow, paginated `/county/referrals` endpoints can replace parts of it without changing the UI
contract.

## 5. Mutations and the rules the server must enforce

Every mutation must check permission and county scope and write an `AuditEntry`. The audit entry records
the user, timestamp, entity, action, previous and new values, and the reason when one is given.

### Facility applications
| Endpoint | Body | Rules |
|---|---|---|
| `POST /county/facility-applications` | `{ payload, submit }` | `facilities:register`. Registration code must be unique (409). The server **forces every capability to `verification: "unverified"`**, whatever the client sends. On `submit`, it creates a facility with `adminStatus: "pending_verification"` and notifies reviewers |
| `PUT /county/facility-applications/:id` | `{ payload, submit }` | Only in `draft` or `info_required` |
| `POST /county/facility-applications/:id/review` | `{ action, reason? }` | `applications:review`. `action` is one of `start_review`, `request_info`, `approve`, `reject`, `note`. Valid transitions: `start_review` submitted→under_review. `request_info` submitted or under_review→info_required. `approve` submitted or under_review→approved. `reject` submitted, under_review or info_required→rejected. A resubmitted edit moves info_required→submitted. `request_info` and `reject` require a reason (at least 10 characters). On **approve**, the facility becomes `active`, and the server removes any receivable emergency category with no verified capability behind it (see §7) |
| `POST /county/facility-applications/:id/capabilities/:key/verification` | `{ outcome, notes? }` | `outcome` is `verified`, `not_confirmed` or `reverification_requested`. Records who verified and when |

### Facilities
| Endpoint | Body | Rules |
|---|---|---|
| `PATCH /county/facilities/:id` | `{ basics?, contacts?, participation?, reason? }` | `facilities:edit`. Participation may only list categories backed by verified capabilities |
| `POST /county/facilities/:id/status` | `{ status, reason }` | `facilities:status`. A reason is required. Suspending or deactivating removes the facility from matching immediately. It **does not** alter existing referrals or decisions |
| `POST /county/facilities/:id/capabilities/:key/verification` | `{ outcome, notes?, declared? }` | Re-verify or decline a capability |

### Referral coordination (county side)
| Endpoint | Body | Rules |
|---|---|---|
| `POST /county/referrals/:id/coordinator` | `{ userId }` | `referrals:coordinate`. Target must be an active coordinator in the same county |
| `POST /county/referrals/:id/coordination-notes` | `{ kind, text, channel?, targetFacilityId?, escalationId? }` | `kind` is `note`, `action` or `contact`. Notes are internal and are **not** clinical records |
| `POST /county/referrals/:id/coordination-status` | `{ status, note? }` | `under_coordination` or `closed` |
| `POST /county/referrals/:id/escalations` | `{ reason, note }` | Creates an `open` escalation with `raisedBy: "county"`. Rejects if one is already open |

**The county can never** accept or decline on a facility's behalf, change a referral's clinical content,
or record transfer, arrival or completion. Those come only from authenticated facility users on Android.
The server must reject such writes from county sessions.

### Escalations
| Endpoint | Body | Rules |
|---|---|---|
| `POST /county/escalations/:id/assign` | `{ userId }` | `escalations:manage`. Status becomes `assigned` |
| `POST /county/escalations/:id/status` | `{ status, resolution?, note? }` | `in_progress` requires an assigned coordinator. `resolved` and `closed` require a `resolution` and a resolution note. Closed escalations are immutable. **`receiving_facility_confirmed` is valid only if a real `accepted` decision exists** for the referral (409 otherwise) |

### Notifications, users, settings
| Endpoint | Body | Rules |
|---|---|---|
| `POST /county/notifications/read` | `{ ids }` | Marks read for the caller only |
| `POST /county/users/invitations` | `{ fullName, email, designation, role, facilityId? }` | `users:manage`. County roles need `users:manage_county_roles`. Facility roles need an **active** facility in the county. Creates the user as `invited`; the user becomes `active` only after accepting the invitation |
| `PATCH /county/users/:id` | `{ role?, facilityId?, status?, designation?, reason? }` | Same role rules apply. Users cannot change their own role or status. Suspending a user revokes their sessions |
| `PATCH /county/settings` | partial `AdminSettings` | `settings:manage`. Validate ranges. These are administrative coordination targets, **not clinical triage rules** |

## 6. Referral lifecycle (written by Android, read by the dashboard)

Statuses: `submitted → awaiting_response → accepted | declined → transferred → in_transit → arrived → completed`,
plus `escalated`, which can occur at any open stage. The backend must:

- Record a `ReferralEvent` for every change. Set `firstResponseAt` on the first explicit decision, and
  `acceptedAt`, `transferredAt`, `arrivedAt` and `completedAt` at their transitions.
- Reject out-of-order transitions (409). For example, there can be no arrival before transfer, and no
  transfer without an acceptance.
- Store each `ReferralDecision` with `decidedBy` and a **`readinessSnapshot`**: the facility's effective
  readiness when it decided. Declines require a `DeclineReason`.
- Only allow routing to an eligible facility (§7).
- Auto-open a `multiple_declines` escalation (`raisedBy: "system"`) when the number of declines reaches
  `settings.multipleDeclineThreshold` and no escalation is open.

## 7. Readiness freshness and deterministic eligibility

- **Freshness.** A readiness record older than `settings.readinessFreshnessHours` must be treated as
  `unknown`. The dashboard does this when displaying data. The backend must do the same for matching.
- **Eligibility.** A facility is eligible for a referral of category *C* only if **all** of the following
  hold. This is in `src/domain/rules.ts → checkEligibility`:
  1. `adminStatus === "active"`.
  2. Every capability required for *C* has `declared && verification === "verified"`.
  3. `participation.canReceive`, and *C* is in `participation.receivableCategories` (and
     `canReceiveMaternal` for maternal categories).
  4. Readiness has been updated within the freshness window.
  5. No resource required for *C* is `unavailable` (effective status).
- The category → capability and resource mapping in `src/domain/labels.ts` (`CATEGORY_PROTOCOL`) is a
  **demo placeholder**. The real mapping must come from the county's approved referral protocol and be
  signed off clinically. It should be served by the backend, not hard-coded.
- Eligibility is decision support for routing. It never means acceptance. Only the receiving facility
  accepts.

## 8. Realtime

The dashboard polls every `VITE_POLL_INTERVAL_MS` (default 15 s) and also subscribes to push events, if
the backend provides them:

1. `POST /county/events/ticket` returns `{ ticket }`. The ticket is single-use, valid for about 60 s, and
   bound to the session.
2. `GET /county/events/stream?ticket=…` is a Server-Sent Events stream. Each message's `data` is a topic
   string (`referrals`, `facilities`, `readiness`, `escalations`, `applications`, `notifications`,
   `users`, `settings`). The dashboard simply re-fetches; no payload is needed.

The bearer token is never put in a URL. If the ticket endpoint is missing, the dashboard falls back to
polling alone.

## 9. Notifications (generated server-side)

| Type | Trigger | Severity | Audience |
|---|---|---|---|
| `response_overdue` | No decision within the response threshold (critical threshold for critical categories) | high / critical | Coordinators |
| `multiple_declines` | Declines ≥ threshold | critical | Coordinators |
| `escalation_created` / `_assigned` / `_resolved` | Escalation lifecycle | high / info | Coordinators |
| `no_eligible_facility` | No eligible facility for an open referral | critical | Coordinators |
| `readiness_stale` | Active receiving facility has had no update within the freshness window | attention | Coordinators, administrators |
| `application_submitted` / `application_needs_review` | Onboarding | attention | Health admin, sys admin |
| `facility_approved` / `_rejected` / `_status_changed` | Facility admin actions | info | Health admin, sys admin |

Use a deduplication key, for example type + entity, so repeated sweeps don't spam users. Notifications
for a referral must not include clinical detail.

## 10. Security requirements

- No service-role keys, AI provider keys or database credentials may be sent to the browser. AI
  summarisation, if used, runs server-side. Its output is stored with an "AI-generated, informational,
  requires clinical judgement" marker (`ClinicalSummary.aiStructuredNotes`, kept alongside the clinician's `originalNotes`).
- Row-level county scoping on every query.
- Rate-limit `/auth/login`. Lock or alert after repeated failures.
- The audit log is append-only. Nothing in the API deletes audit entries, referrals, decisions or events.
- CORS: allow only the dashboard origin. CSV exports are generated client-side from data the user is
  already allowed to see, and are escaped against formula injection.

## 11. Required backend work (summary for the team)

1. Auth with a county-dashboard client type, the role → permission matrix, and county scoping.
2. All endpoints in §2, §4 and §5, with the transition, uniqueness and verification rules.
3. Server-side clinical redaction.
4. A readiness freshness rule and deterministic eligibility for routing, using a clinically approved
   category protocol served from the backend.
5. Decision `readinessSnapshot` capture, response-time timestamps and multiple-decline auto-escalation.
6. Server-generated notifications with deduplication; an SSE ticket and stream (optional but recommended).
7. An append-only audit log for every mutation.
8. Invitation acceptance flow, so invited users become active.
9. A user record for the Android app: `facilityId` must be set and the facility must be active before
   facility staff can act.
