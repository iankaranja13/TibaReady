# TibaReady Backend Design Rules

## 1. Concepts that must never be conflated
| Concept | Meaning | Where it lives |
|---|---|---|
| Administrative status | Pending Verification / Active / Suspended / Inactive / Rejected | `Facility.admin_status` |
| Registered capability | What the facility declares it offers | `FacilityCapability.declared` |
| Verified capability | Declared AND confirmed by county process | `FacilityCapability.verification_status`, `FacilityVerification` |
| Current readiness | Live resource state entered by facility staff | `FacilityReadiness` (+ history) |
| Referral decision | Case-specific accept/decline | `ReferralDecision` |

Approval does not mean ready. Ready does not mean accepted. Accepted does not mean arrived.

## 2. Matching eligibility (all must hold)
1. `admin_status == ACTIVE`
2. Required capabilities verified
3. Facility configured to receive the referral category
4. Readiness satisfies deterministic rules
5. Readiness is fresh; stale => `UNKNOWN` (computed at read time from `updated_at` and configurable freshness window; stored value is never silently treated as AVAILABLE)

Suspended/inactive facilities are excluded from new recommendations but all history is preserved.

## 3. Referral statuses (keep distinct)
`SUBMITTED, AWAITING_RESPONSE, ACCEPTED, DECLINED, TRANSFERRED, IN_TRANSIT, ARRIVED, COMPLETED, ESCALATED`
- Transitions validated in a service layer, not in views.
- County admins cannot override accept/decline, nor create arrival/completion events.
- Accepted != completed in all analytics.

## 4. Append-only / immutable
`ReferralEvent`, `ReferralDecision`, `FacilityVerification`, `AuditLog`, readiness history. No update/delete via API. Use `on_delete=PROTECT` for facility, referral, user FKs.

## 5. Auth & permissions
- JWT (SimpleJWT), email login, custom `User` with `role`, `county`, optional `facility`.
- Roles: nurse, clinical_officer, doctor, on_call_obstetrician, maternity_in_charge, facility_referral_coordinator, county_referral_coordinator, county_health_admin, county_mnh_coordinator, system_admin.
- Enforce in DRF permission classes + queryset scoping by county (and facility for facility roles). Never rely on frontend hiding.
- Users cannot grant themselves system_admin; facility users only authorised for receiving once facility is ACTIVE.

## 6. Data protection
- Patient reference only; no patient names in general tables or logs.
- Clinical fields (`original_notes`, observations, AI notes) exposed only to roles with clinical permission; county roles read-only.
- AI-generated notes stored separately (`ai_structured_notes`) with a clinician-confirmed flag; never merged into original notes.
- Synthetic data only; prototype requires clinical/privacy/security validation before real use.

## 7. Audit
Every admin decision (application review, status change, capability verification, assignment, escalation resolution) writes an `AuditLog` with entity type/id, action, previous value, new value, user, timestamp. Application decisions also record previous/new status and reason; rejection requires a reason.

## 8. Conventions
- UUID primary keys, `created_at`/`updated_at` on all models via `core.TimeStampedModel`.
- Enums as `TextChoices` in each app's `choices.py` (or `core`).
- Registration code unique per facility; GPS nullable (never invent coordinates).
- Analytics computed by deterministic queries only.
- Reuse shared IDs across Android and dashboard; one record set, no duplicates.
- Missing endpoints are documented, never faked.
