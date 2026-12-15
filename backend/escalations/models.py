from django.conf import settings
from django.db import models
from django.utils import timezone

from core.models import AppendOnlyModel, TimeStampedModel


class EscalationReason(models.TextChoices):
    NO_ELIGIBLE_FACILITY = "no_eligible_facility", "No eligible receiving facility"
    MULTIPLE_DECLINES = "multiple_declines", "Multiple facilities declined"
    NO_RESPONSE = "no_response", "No response within configured timeframe"
    RESOURCES_UNAVAILABLE = "resources_unavailable", "Required resources unavailable"
    READINESS_UNKNOWN = "readiness_unknown", "Facility readiness unknown"
    OTHER = "other", "Other coordination issue"


class EscalationStatus(models.TextChoices):
    OPEN = "open", "Open"
    ASSIGNED = "assigned", "Assigned"
    UNDER_COORDINATION = "under_coordination", "Under coordination"
    RESOLVED = "resolved", "Resolved"
    CLOSED = "closed", "Closed"


class Resolution(models.TextChoices):
    FACILITY_CONFIRMED = "facility_confirmed", "Receiving facility confirmed"
    ALTERNATIVE_IDENTIFIED = "alternative_identified", "Alternative facility identified"
    COORDINATION_COMPLETED = "coordination_completed", "Referral coordination completed"
    ESCALATED_TO_COUNTY = "escalated_to_county", "Escalated to county management"
    UNRESOLVED = "unresolved", "Unresolved"
    OTHER = "other", "Other"


class Escalation(TimeStampedModel):
    referral = models.ForeignKey("referrals.Referral", on_delete=models.PROTECT, related_name="escalations")
    reason = models.CharField(max_length=30, choices=EscalationReason.choices)
    reason_notes = models.TextField(blank=True)
    raised_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.PROTECT, related_name="+",
        help_text="Null when raised automatically by the system.",
    )
    assigned_coordinator = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.PROTECT, related_name="escalations"
    )
    status = models.CharField(max_length=20, choices=EscalationStatus.choices, default=EscalationStatus.OPEN)
    resolution = models.CharField(max_length=30, choices=Resolution.choices, blank=True)
    resolution_notes = models.TextField(blank=True)
    resolved_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        ordering = ["-created_at"]


class CoordinationNote(AppendOnlyModel):
    referral = models.ForeignKey("referrals.Referral", on_delete=models.PROTECT, related_name="coordination_notes")
    escalation = models.ForeignKey(
        Escalation, null=True, blank=True, on_delete=models.PROTECT, related_name="notes"
    )
    coordinator = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT, related_name="+")
    note = models.TextField()
    action_taken = models.CharField(max_length=200, blank=True)

    class Meta:
        ordering = ["created_at"]
