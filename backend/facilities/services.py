"""Business logic for facilities. Views stay thin; every admin decision is audited here."""
from django.db import transaction
from django.utils import timezone
from rest_framework.exceptions import PermissionDenied, ValidationError

from audit.services import log_action
from core.permissions import FACILITY_STAFF_ROLES

from .models import (
    AdminStatus, ApplicationDecision, ApplicationStatus, Facility, FacilityApplication, FacilityCapability,
    FacilityContact, FacilityReadiness, FacilityReadinessHistory, FacilityVerification, ReadinessStatus,
    Resource, VerificationStatus, effective_readiness_status,
)

# Review transitions: status -> reachable statuses
APPLICATION_TRANSITIONS = {
    ApplicationStatus.SUBMITTED: {"under_review", "approved", "rejected", "additional_info_required"},
    ApplicationStatus.UNDER_REVIEW: {"approved", "rejected", "additional_info_required"},
    ApplicationStatus.ADDITIONAL_INFO_REQUIRED: {"under_review", "rejected"},
}

# Administrative status changes allowed through PATCH. Activation of a new facility only happens via
# application approval, never directly.
STATUS_TRANSITIONS = {
    AdminStatus.ACTIVE: {"suspended", "inactive"},
    AdminStatus.SUSPENDED: {"active", "inactive"},
    AdminStatus.INACTIVE: {"active"},
}

PROFILE_AUDIT_FIELDS = [
    "name", "level", "facility_type", "sub_county", "ward", "physical_address", "latitude", "longitude",
    "phone", "email", "can_initiate_referrals", "can_receive_referrals", "can_receive_maternal_emergencies",
    "accepted_emergency_categories",
]


def _jsonable(v):
    return str(v) if hasattr(v, "quantize") else v


@transaction.atomic
def submit_application(user, facility_data, requested_services=None, supporting_information=""):
    """Register a facility and submit its onboarding application. The facility is never active here."""
    contacts = facility_data.pop("contacts", [])
    capabilities = facility_data.pop("capabilities", [])
    facility = Facility.objects.create(admin_status=AdminStatus.PENDING_VERIFICATION, **facility_data)
    FacilityContact.objects.bulk_create([FacilityContact(facility=facility, **c) for c in contacts])
    FacilityCapability.objects.bulk_create([FacilityCapability(facility=facility, **c) for c in capabilities])
    application = FacilityApplication.objects.create(
        facility=facility, submitted_by=user, status=ApplicationStatus.SUBMITTED, submitted_at=timezone.now(),
        requested_services=requested_services or [], supporting_information=supporting_information,
    )
    ApplicationDecision.objects.create(
        application=application, administrator=user, decision="submit",
        previous_status=ApplicationStatus.DRAFT, new_status=ApplicationStatus.SUBMITTED,
    )
    log_action(user, "facility_application", application.id, "application_submitted", None,
               {"status": application.status, "facility": str(facility.id), "facility_status": facility.admin_status})
    return application


@transaction.atomic
def review_application(user, application, new_status, reason=""):
    previous = application.status
    if new_status in ("rejected", "additional_info_required") and not reason.strip():
        raise ValidationError({"reason": "A reason is required for this decision."})
    if new_status not in APPLICATION_TRANSITIONS.get(previous, set()):
        raise ValidationError(f"Cannot move an application from '{previous}' to '{new_status}'.")

    facility = application.facility
    if new_status == ApplicationStatus.APPROVED:
        declared = facility.capabilities.filter(declared=True)
        if not declared.exists() or declared.exclude(verification_status=VerificationStatus.VERIFIED).exists():
            raise ValidationError("All declared capabilities must be verified before approval.")

    ApplicationDecision.objects.create(
        application=application, administrator=user, decision=new_status,
        previous_status=previous, new_status=new_status, reason=reason,
    )
    application.status = new_status
    application.reviewed_by = user
    application.reviewed_at = timezone.now()
    if reason:
        application.review_notes = reason
    application.save()

    prev_facility_status = facility.admin_status
    if new_status == ApplicationStatus.APPROVED:
        facility.admin_status = AdminStatus.ACTIVE
        facility.save()
    elif new_status == ApplicationStatus.REJECTED:
        facility.admin_status = AdminStatus.REJECTED
        facility.save()
    log_action(
        user, "facility_application", application.id, f"application_{new_status}",
        {"status": previous, "facility_status": prev_facility_status},
        {"status": new_status, "facility_status": facility.admin_status, "reason": reason},
    )
    return application


@transaction.atomic
def verify_capability(user, capability, outcome, notes=""):
    """Append an immutable verification record and update the capability's current state."""
    facility = capability.facility
    if outcome not in (VerificationStatus.VERIFIED, VerificationStatus.REJECTED):
        raise ValidationError({"outcome": "Must be VERIFIED or REJECTED."})
    if not capability.declared:
        raise ValidationError("Only declared capabilities can be verified.")
    if facility.admin_status == AdminStatus.REJECTED:
        raise ValidationError("Cannot verify capabilities of a rejected facility.")
    if outcome == VerificationStatus.REJECTED and not notes.strip():
        raise ValidationError({"notes": "Notes are required when rejecting a capability."})

    previous = capability.verification_status
    verification = FacilityVerification.objects.create(
        facility=facility, capability=capability.capability, verification_type="capability",
        outcome=outcome, verified_by=user, notes=notes,
    )
    capability.verification_status = outcome
    capability.verified_at = verification.verified_at
    capability.verified_by = user
    if notes:
        capability.notes = notes
    capability.save()
    log_action(user, "facility_capability", capability.id, f"capability_{outcome}",
               {"verification_status": previous},
               {"verification_status": outcome, "capability": capability.capability, "facility": str(facility.id)})
    return verification


@transaction.atomic
def update_facility(user, facility, data, new_status=None, status_reason=""):
    """Patch administrative details and/or administrative status, auditing the diff. Contacts are replaced
    with history preserved. Capability changes are ignored here: they require the verification workflow."""
    contacts = data.pop("contacts", None)
    data.pop("capabilities", None)
    before = {f: _jsonable(getattr(facility, f)) for f in PROFILE_AUDIT_FIELDS}
    for k, v in data.items():
        setattr(facility, k, v)

    if (facility.latitude is None) != (facility.longitude is None):
        raise ValidationError("Provide both latitude and longitude, or neither.")

    if new_status and new_status != facility.admin_status:
        if new_status not in STATUS_TRANSITIONS.get(facility.admin_status, set()):
            raise ValidationError(
                {"admin_status": f"Cannot change status from '{facility.admin_status}' to '{new_status}'."}
            )
        previous_status = facility.admin_status
        facility.admin_status = new_status
        log_action(user, "facility", facility.id, "status_changed", {"admin_status": previous_status},
                   {"admin_status": new_status, "reason": status_reason})
    facility.save()

    if contacts is not None:
        facility.contacts.update(is_active=False)  # preserve history, never delete
        FacilityContact.objects.bulk_create([FacilityContact(facility=facility, **c) for c in contacts])

    after = {f: _jsonable(getattr(facility, f)) for f in PROFILE_AUDIT_FIELDS}
    changed = {k for k in after if after[k] != before[k]}
    if changed or contacts is not None:
        log_action(user, "facility", facility.id, "profile_updated",
                   {k: before[k] for k in changed}, {k: after[k] for k in changed} | ({"contacts": "replaced"} if contacts is not None else {}))
    return facility


@transaction.atomic
def update_readiness(user, facility, resource, status):
    """Facility staff record current readiness. County admins can never write live readiness."""
    if user.role not in FACILITY_STAFF_ROLES or user.facility_id != facility.id:
        raise PermissionDenied("Only authorised staff of this facility can update its readiness.")
    if facility.admin_status != AdminStatus.ACTIVE:
        raise ValidationError("Readiness can only be updated for active facilities.")
    if status not in (ReadinessStatus.AVAILABLE, ReadinessStatus.LIMITED, ReadinessStatus.UNAVAILABLE):
        raise ValidationError({"status": "Must be AVAILABLE, LIMITED or UNAVAILABLE."})
    now = timezone.now()
    obj, _ = FacilityReadiness.objects.update_or_create(
        facility=facility, resource=resource,
        defaults={"status": status, "updated_by": user, "last_updated": now},
    )
    FacilityReadinessHistory.objects.create(
        facility=facility, resource=resource, status=status, updated_by=user, recorded_at=now
    )
    return obj


def readiness_cell(row, county):
    """One matrix cell. Missing or stale data is UNKNOWN."""
    if row is None:
        return {"status": ReadinessStatus.UNKNOWN, "effective_status": ReadinessStatus.UNKNOWN,
                "is_stale": False, "last_updated": None, "updated_by": None, "updated_by_id": None}
    effective = effective_readiness_status(row.status, row.last_updated, county)
    return {
        "status": row.status, "effective_status": effective,
        "is_stale": effective == ReadinessStatus.UNKNOWN and row.status != ReadinessStatus.UNKNOWN,
        "last_updated": row.last_updated,
        "updated_by": row.updated_by.full_name if row.updated_by_id else None,
        "updated_by_id": row.updated_by_id,
    }


def readiness_matrix(facilities):
    """facilities: queryset prefetching readiness__updated_by and county."""
    matrix = []
    for f in facilities:
        by_resource = {r.resource: r for r in f.readiness.all()}
        matrix.append({
            "facility": f.id, "facility_name": f.name, "level": f.level, "sub_county": f.sub_county,
            "resources": {res.value: readiness_cell(by_resource.get(res.value), f.county) for res in Resource},
        })
    return matrix
