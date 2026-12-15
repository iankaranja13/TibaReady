from django.conf import settings
from django.db import models
from django.utils import timezone

from core.models import AppendOnlyModel, TimeStampedModel


class ReferralStatus(models.TextChoices):
    SUBMITTED = "submitted", "Submitted"
    AWAITING_RESPONSE = "awaiting_response", "Awaiting response"
    ACCEPTED = "accepted", "Accepted"
    DECLINED = "declined", "Declined"
    TRANSFERRED = "transferred", "Transferred"
    IN_TRANSIT = "in_transit", "In transit"
    ARRIVED = "arrived", "Arrived"
    COMPLETED = "completed", "Completed"
    ESCALATED = "escalated", "Escalated"


class EmergencyCategory(models.TextChoices):
    PPH = "postpartum_haemorrhage", "Postpartum haemorrhage"
    ANTEPARTUM_HAEMORRHAGE = "antepartum_haemorrhage", "Antepartum haemorrhage"
    PRE_ECLAMPSIA = "pre_eclampsia_eclampsia", "Pre-eclampsia / eclampsia"
    OBSTRUCTED_LABOUR = "obstructed_labour", "Obstructed labour"
    SEPSIS = "maternal_sepsis", "Maternal sepsis"
    RUPTURED_ECTOPIC = "ruptured_ectopic", "Ruptured ectopic pregnancy"
    NEONATAL = "neonatal_emergency", "Neonatal emergency"
    OTHER = "other", "Other"


class Referral(TimeStampedModel):
    reference = models.CharField(max_length=30, unique=True, editable=False)
    patient_reference = models.CharField(max_length=50, help_text="Pseudonymous reference; never a patient name.")
    referring_facility = models.ForeignKey(
        "facilities.Facility", on_delete=models.PROTECT, related_name="outgoing_referrals"
    )
    receiving_facility = models.ForeignKey(
        "facilities.Facility", null=True, blank=True, on_delete=models.PROTECT, related_name="incoming_referrals"
    )
    created_by = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT, related_name="+")
    emergency_category = models.CharField(max_length=40, choices=EmergencyCategory.choices)

    # Clinical content: access permission-gated at the API layer.
    presenting_complaint = models.TextField(blank=True)
    relevant_history = models.TextField(blank=True)
    original_clinical_notes = models.TextField(blank=True)
    clinical_observations = models.JSONField(default=dict, blank=True)
    interventions_documented = models.TextField(blank=True)
    required_resources = models.JSONField(default=list, blank=True)

    # AI content kept separate from clinician-entered content.
    ai_structured_notes = models.JSONField(null=True, blank=True)
    ai_notes_confirmed_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.PROTECT, related_name="+"
    )
    ai_notes_confirmed_at = models.DateTimeField(null=True, blank=True)

    status = models.CharField(max_length=20, choices=ReferralStatus.choices, default=ReferralStatus.SUBMITTED)
    submitted_at = models.DateTimeField(default=timezone.now)
    assigned_coordinator = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.PROTECT, related_name="coordinated_referrals"
    )

    class Meta:
        ordering = ["-submitted_at"]
        indexes = [models.Index(fields=["status", "-submitted_at"])]

    def save(self, *args, **kwargs):
        if not self.reference:
            self.reference = f"REF-{timezone.now():%Y%m%d}-{str(self.id)[:6].upper()}"
        super().save(*args, **kwargs)

    def __str__(self):
        return self.reference


class EventType(models.TextChoices):
    CREATED = "created", "Referral created"
    SUBMITTED = "submitted", "Referral submitted"
    FACILITY_NOTIFIED = "facility_notified", "Receiving facility notified"
    REVIEWED = "reviewed", "Referral reviewed"
    ACCEPTED = "accepted", "Referral accepted"
    DECLINED = "declined", "Referral declined"
    TRANSFERRED = "transferred", "Patient transferred"
    IN_TRANSIT = "in_transit", "Patient in transit"
    ARRIVED = "arrived", "Patient arrived"
    COMPLETED = "completed", "Referral completed"
    ESCALATED = "escalated", "Escalated"
    COORDINATION = "coordination", "Coordination action"


class ReferralEvent(AppendOnlyModel):
    referral = models.ForeignKey(Referral, on_delete=models.PROTECT, related_name="events")
    event_type = models.CharField(max_length=30, choices=EventType.choices)
    responsible_user = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.PROTECT, related_name="+"
    )
    facility = models.ForeignKey(
        "facilities.Facility", null=True, blank=True, on_delete=models.PROTECT, related_name="+"
    )
    notes = models.TextField(blank=True)

    class Meta:
        ordering = ["created_at"]


class Decision(models.TextChoices):
    ACCEPTED = "accepted", "Accepted"
    DECLINED = "declined", "Declined"


class DeclineReason(models.TextChoices):
    BLOOD_UNAVAILABLE = "blood_unavailable", "Blood unavailable"
    THEATRE_UNAVAILABLE = "theatre_unavailable", "Operating theatre unavailable"
    SPECIALIST_UNAVAILABLE = "specialist_unavailable", "Specialist unavailable"
    MATERNITY_CAPACITY = "maternity_capacity", "Maternity capacity limitations"
    SERVICE_UNAVAILABLE = "service_unavailable", "Required service unavailable"
    OTHER = "other", "Other"


class ReferralDecision(AppendOnlyModel):
    """Clinical accept/decline by the receiving facility. County admins can never create these."""

    referral = models.ForeignKey(Referral, on_delete=models.PROTECT, related_name="decisions")
    receiving_facility = models.ForeignKey("facilities.Facility", on_delete=models.PROTECT, related_name="+")
    decision = models.CharField(max_length=10, choices=Decision.choices)
    decline_reason = models.CharField(max_length=30, choices=DeclineReason.choices, blank=True)
    reason_notes = models.TextField(blank=True)
    responsible_user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT, related_name="+")
    readiness_snapshot = models.JSONField(
        default=dict, blank=True, help_text="Readiness of the facility at decision time."
    )

    class Meta:
        ordering = ["created_at"]
