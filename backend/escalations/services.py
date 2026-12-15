from django.db import transaction
from django.utils import timezone
from rest_framework.exceptions import ValidationError

from accounts.models import AccountStatus, User
from audit.services import log_action
from notifications.models import NotificationType, Severity
from notifications.services import notify_county, notify_user
from referrals.models import EventType, ReferralEvent, ReferralStatus

from .models import CoordinationNote, Escalation, EscalationReason, EscalationStatus

OPEN_STATUSES = (EscalationStatus.OPEN, EscalationStatus.ASSIGNED, EscalationStatus.UNDER_COORDINATION)
ASSIGNABLE_ROLES = ("county_referral_coordinator", "county_health_admin")

REASON_NOTIFICATION = {
    EscalationReason.MULTIPLE_DECLINES: (NotificationType.MULTIPLE_DECLINES, Severity.CRITICAL),
    EscalationReason.NO_ELIGIBLE_FACILITY: (NotificationType.NO_ELIGIBLE_FACILITY, Severity.CRITICAL),
}


@transaction.atomic
def create_escalation(referral, reason, user=None, notes=""):
    """Escalate a referral to county coordination. Raised by a person or automatically (user=None)."""
    if referral.escalations.filter(status__in=OPEN_STATUSES).exists():
        raise ValidationError("This referral already has an open escalation.")
    previous = referral.status
    escalation = Escalation.objects.create(referral=referral, reason=reason, reason_notes=notes, raised_by=user)
    referral.status = ReferralStatus.ESCALATED
    referral.save(update_fields=["status", "updated_at"])
    ReferralEvent.objects.create(
        referral=referral, event_type=EventType.ESCALATED, responsible_user=user,
        facility=referral.referring_facility, notes=f"Escalated: {EscalationReason(reason).label}. {notes}".strip(),
    )
    log_action(user, "escalation", escalation.id, "created", {"referral_status": previous},
               {"referral": str(referral.id), "reason": reason, "automatic": user is None},
               county_id=referral.referring_facility.county_id)
    ntype, severity = REASON_NOTIFICATION.get(reason, (NotificationType.ESCALATION_CREATED, Severity.HIGH))
    notify_county(referral.referring_facility.county_id, ntype,
                  f"{referral.reference} escalated: {EscalationReason(reason).label}", severity, referral=referral)
    return escalation


def _check_open(escalation):
    if escalation.status not in OPEN_STATUSES:
        raise ValidationError("This escalation is already resolved.")


@transaction.atomic
def assign_escalation(user, escalation, coordinator=None):
    _check_open(escalation)
    coordinator = coordinator or user
    county_id = escalation.referral.referring_facility.county_id
    if coordinator.role not in ASSIGNABLE_ROLES or coordinator.status != AccountStatus.ACTIVE or (
        coordinator.county_id != county_id and not (coordinator.role == "system_admin")
    ):
        raise ValidationError({"coordinator": "Must be an active county coordinator or administrator in this county."})
    previous = {"assigned_coordinator": str(escalation.assigned_coordinator_id), "status": escalation.status}
    escalation.assigned_coordinator = coordinator
    escalation.status = EscalationStatus.ASSIGNED
    escalation.save()
    referral = escalation.referral
    referral.assigned_coordinator = coordinator
    referral.save(update_fields=["assigned_coordinator", "updated_at"])
    ReferralEvent.objects.create(referral=referral, event_type=EventType.COORDINATION, responsible_user=user,
                                 notes=f"Escalation assigned to {coordinator.full_name}")
    log_action(user, "escalation", escalation.id, "assigned", previous,
               {"assigned_coordinator": str(coordinator.id), "status": escalation.status})
    if coordinator.id != user.id:
        notify_user(coordinator, NotificationType.ESCALATION_ASSIGNED,
                    f"You were assigned escalation for {referral.reference}", Severity.HIGH, referral=referral)
    return escalation


@transaction.atomic
def add_note(user, escalation, note, action_taken=""):
    _check_open(escalation)
    row = CoordinationNote.objects.create(referral=escalation.referral, escalation=escalation, coordinator=user,
                                          note=note, action_taken=action_taken)
    log_action(user, "escalation", escalation.id, "note_added", None, {"note": str(row.id), "action": action_taken})
    return row


@transaction.atomic
def resolve_escalation(user, escalation, resolution, notes):
    """Explicit only: opening or assigning never resolves."""
    _check_open(escalation)
    if not notes.strip():
        raise ValidationError({"notes": "Resolution notes are required."})
    previous = {"status": escalation.status, "resolution": escalation.resolution}
    escalation.status = EscalationStatus.RESOLVED
    escalation.resolution = resolution
    escalation.resolution_notes = notes
    escalation.resolved_at = timezone.now()
    escalation.save()
    ReferralEvent.objects.create(referral=escalation.referral, event_type=EventType.COORDINATION,
                                 responsible_user=user, notes=f"Escalation resolved: {resolution}")
    log_action(user, "escalation", escalation.id, "resolved", previous,
               {"status": escalation.status, "resolution": resolution})
    notify_county(escalation.referral.referring_facility.county_id, NotificationType.ESCALATION_RESOLVED,
                  f"Escalation for {escalation.referral.reference} resolved", Severity.INFO,
                  referral=escalation.referral)
    return escalation
