from django.conf import settings
from django.db import models

from core.models import TimeStampedModel


class NotificationType(models.TextChoices):
    ESCALATION_CREATED = "escalation_created", "New escalated referral"
    MULTIPLE_DECLINES = "multiple_declines", "Multiple facilities declined"
    RESPONSE_OVERDUE = "response_overdue", "Referral awaiting response beyond threshold"
    READINESS_STALE = "readiness_stale", "Facility readiness stale"
    NO_ELIGIBLE_FACILITY = "no_eligible_facility", "No eligible receiving facility"
    ESCALATION_ASSIGNED = "escalation_assigned", "Escalation assigned"
    ESCALATION_RESOLVED = "escalation_resolved", "Escalation resolved"
    APPLICATION_SUBMITTED = "application_submitted", "New facility application"
    APPLICATION_REVIEW_NEEDED = "application_review_needed", "Application requires review"
    APPLICATION_DECIDED = "application_decided", "Facility approved or rejected"
    FACILITY_STATUS_CHANGED = "facility_status_changed", "Facility status changed"


class Severity(models.TextChoices):
    CRITICAL = "critical", "Critical"
    HIGH = "high", "High"
    ATTENTION = "attention", "Attention required"
    INFO = "info", "Info"


class Notification(TimeStampedModel):
    recipient = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="notifications")
    notification_type = models.CharField(max_length=40, choices=NotificationType.choices)
    description = models.CharField(max_length=300)
    severity = models.CharField(max_length=15, choices=Severity.choices, default=Severity.INFO)
    referral = models.ForeignKey(
        "referrals.Referral", null=True, blank=True, on_delete=models.CASCADE, related_name="+"
    )
    facility = models.ForeignKey(
        "facilities.Facility", null=True, blank=True, on_delete=models.CASCADE, related_name="+"
    )
    is_read = models.BooleanField(default=False)

    class Meta:
        ordering = ["-created_at"]
