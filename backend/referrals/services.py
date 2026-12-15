"""Referral workflow rules. Clinical accept/decline and arrival/completion belong to facility clinicians;
county roles can coordinate and escalate but never override or fabricate these events."""
from django.conf import settings
from django.db import transaction
from django.db.models import Q
from django.utils import timezone
from rest_framework.exceptions import PermissionDenied, ValidationError

from audit.services import log_action
from core.permissions import FACILITY_STAFF_ROLES
from escalations.models import EscalationReason
from escalations.services import create_escalation
from facilities.models import AdminStatus, Capability, FacilityReadiness, Resource, effective_readiness_status

from .matching import find_eligible_facilities
from .models import (
    Decision, DeclineReason, EmergencyCategory, EventType, Referral, ReferralDecision, ReferralEvent, ReferralStatus,
)

DECISION_ROLES = {"doctor", "on_call_obstetrician", "maternity_in_charge", "facility_referral_coordinator"}
COUNTY_ESCALATE_ROLES = {"county_referral_coordinator", "county_health_admin"}


def visible_referrals(user):
    qs = Referral.objects.select_related("referring_facility", "receiving_facility", "assigned_coordinator")
    if user.role in FACILITY_STAFF_ROLES:
        if not user.facility_id:
            return qs.none()
        return qs.filter(Q(referring_facility_id=user.facility_id) | Q(receiving_facility_id=user.facility_id))
    if user.role == "system_admin" and user.county_id is None:
        return qs
    if user.county_id is None:
        return qs.none()
    return qs.filter(Q(referring_facility__county_id=user.county_id) | Q(receiving_facility__county_id=user.county_id))


def _event(referral, event_type, user, facility=None, notes=""):
    return ReferralEvent.objects.create(referral=referral, event_type=event_type, responsible_user=user,
                                        facility=facility, notes=notes)


def _check_receiving_target(referring, target):
    if target.id == referring.id:
        raise ValidationError({"receiving_facility": "Cannot refer to the referring facility itself."})
    if target.county_id != referring.county_id:
        raise ValidationError({"receiving_facility": "Receiving facility must be in the same county."})
    if not target.is_matchable:
        raise ValidationError({"receiving_facility": "Facility is not an active facility approved to receive referrals."})


@transaction.atomic
def create_referral(user, data):
    referring = data["referring_facility"]
    if user.role not in FACILITY_STAFF_ROLES or user.facility_id != referring.id:
        raise PermissionDenied("You can only create referrals from your own facility.")
    if referring.admin_status != AdminStatus.ACTIVE or not referring.can_initiate_referrals:
        raise ValidationError({"referring_facility": "Facility is not approved to initiate referrals."})
    receiving = data.get("receiving_facility")
    if receiving:
        _check_receiving_target(referring, receiving)

    confirmed = data.pop("clinician_confirmed", False)
    referral = Referral(created_by=user, status=ReferralStatus.SUBMITTED, **data)
    if confirmed and referral.ai_structured_notes:
        referral.ai_notes_confirmed_by = user
        referral.ai_notes_confirmed_at = timezone.now()
    referral.save()
    _event(referral, EventType.CREATED, user, referring)
    _event(referral, EventType.SUBMITTED, user, referring)
    if receiving:
        referral.status = ReferralStatus.AWAITING_RESPONSE
        referral.save(update_fields=["status", "updated_at"])
        _event(referral, EventType.FACILITY_NOTIFIED, user, receiving, f"Sent to {receiving.name}")
    return referral


def _readiness_snapshot(facility):
    rows = {r.resource: r for r in FacilityReadiness.objects.filter(facility=facility).select_related("facility__county")}
    return {res.value: (effective_readiness_status(rows[res.value].status, rows[res.value].last_updated, facility.county)
                        if res.value in rows else "unknown") for res in Resource}


@transaction.atomic
def record_decision(user, referral, decision, reason="", decline_reason=""):
    facility = referral.receiving_facility
    if (user.role not in DECISION_ROLES or facility is None or user.facility_id != facility.id):
        raise PermissionDenied("Only authorised clinicians at the receiving facility can accept or decline.")
    if referral.status != ReferralStatus.AWAITING_RESPONSE:
        raise ValidationError(f"Referral is '{referral.status}', not awaiting a response.")
    reason = (reason or "").strip()
    if decision == Decision.DECLINED:
        if not reason:
            raise ValidationError({"reason": "A reason is required when declining."})
        if not decline_reason:
            decline_reason = reason.lower() if reason.lower() in {c.value for c in DeclineReason} else DeclineReason.OTHER

    ReferralDecision.objects.create(
        referral=referral, receiving_facility=facility, decision=decision,
        decline_reason=decline_reason if decision == Decision.DECLINED else "", reason_notes=reason,
        responsible_user=user, readiness_snapshot=_readiness_snapshot(facility),
    )
    previous = referral.status
    referral.status = ReferralStatus.ACCEPTED if decision == Decision.ACCEPTED else ReferralStatus.DECLINED
    referral.save(update_fields=["status", "updated_at"])
    _event(referral, EventType.ACCEPTED if decision == Decision.ACCEPTED else EventType.DECLINED, user, facility,
           reason)
    log_action(user, "referral", referral.id, f"referral_{decision}", {"status": previous},
               {"status": referral.status, "facility": str(facility.id)})
    if decision == Decision.DECLINED:
        _auto_escalate_after_decline(referral)
    return referral


def _auto_escalate_after_decline(referral):
    declined = set(referral.decisions.filter(decision=Decision.DECLINED).values_list("receiving_facility_id", flat=True))
    if len(declined) >= settings.MULTI_DECLINE_THRESHOLD:
        create_escalation(referral, EscalationReason.MULTIPLE_DECLINES, None,
                          f"{len(declined)} facilities have declined.")
        return
    caps = [c for c in referral.required_resources if c in {x.value for x in Capability}]
    remaining = find_eligible_facilities(
        referral.referring_facility.county_id, caps, referral.emergency_category, allow_limited=True,
        exclude_ids=declined | {referral.referring_facility_id},
    )
    if not remaining:
        create_escalation(referral, EscalationReason.NO_ELIGIBLE_FACILITY, None,
                          "No other eligible receiving facility.")


@transaction.atomic
def reroute_referral(user, referral, target):
    """Referring facility sends a declined/escalated referral to another receiving facility."""
    if user.role not in FACILITY_STAFF_ROLES or user.facility_id != referral.referring_facility_id:
        raise PermissionDenied("Only the referring facility can choose another receiving facility.")
    if referral.status not in (ReferralStatus.DECLINED, ReferralStatus.ESCALATED):
        raise ValidationError(f"A '{referral.status}' referral cannot be re-routed.")
    _check_receiving_target(referral.referring_facility, target)
    previous = referral.receiving_facility_id
    referral.receiving_facility = target
    referral.status = ReferralStatus.AWAITING_RESPONSE
    referral.save(update_fields=["receiving_facility", "status", "updated_at"])
    _event(referral, EventType.FACILITY_NOTIFIED, user, target, f"Re-sent to {target.name}")
    log_action(user, "referral", referral.id, "rerouted", {"receiving_facility": str(previous)},
               {"receiving_facility": str(target.id)})
    return referral


# new status -> (allowed from, who acts)
TRANSITIONS = {
    ReferralStatus.TRANSFERRED: ({ReferralStatus.ACCEPTED}, "referring", EventType.TRANSFERRED),
    ReferralStatus.IN_TRANSIT: ({ReferralStatus.TRANSFERRED}, "referring", EventType.IN_TRANSIT),
    ReferralStatus.ARRIVED: ({ReferralStatus.TRANSFERRED, ReferralStatus.IN_TRANSIT}, "receiving", EventType.ARRIVED),
    ReferralStatus.COMPLETED: ({ReferralStatus.ARRIVED}, "receiving", EventType.COMPLETED),
    ReferralStatus.ESCALATED: (
        {ReferralStatus.SUBMITTED, ReferralStatus.AWAITING_RESPONSE, ReferralStatus.DECLINED}, "escalator",
        EventType.ESCALATED),
}


@transaction.atomic
def change_status(user, referral, new_status, notes="", escalation_reason=EscalationReason.OTHER):
    if new_status not in TRANSITIONS:
        raise ValidationError({"status": "Allowed: transferred, in_transit, arrived, completed, escalated. "
                                         "Accept/decline use the decision endpoint."})
    allowed_from, actor, event_type = TRANSITIONS[new_status]
    is_staff = user.role in FACILITY_STAFF_ROLES and user.facility_id is not None
    permitted = (
        (actor == "referring" and is_staff and user.facility_id == referral.referring_facility_id)
        or (actor == "receiving" and is_staff and user.facility_id == referral.receiving_facility_id)
        or (actor == "escalator" and (
            (is_staff and user.facility_id == referral.referring_facility_id) or user.role in COUNTY_ESCALATE_ROLES))
    )
    if not permitted:
        raise PermissionDenied("You are not authorised to record this status for this referral.")
    if referral.status not in allowed_from:
        raise ValidationError(f"Cannot move a '{referral.status}' referral to '{new_status}'.")

    if new_status == ReferralStatus.ESCALATED:
        create_escalation(referral, escalation_reason, user, notes)  # sets status, event, audit
        return referral

    previous = referral.status
    referral.status = new_status
    referral.save(update_fields=["status", "updated_at"])
    _event(referral, event_type, user, user.facility, notes)
    log_action(user, "referral", referral.id, f"status_{new_status}", {"status": previous}, {"status": new_status})
    return referral
