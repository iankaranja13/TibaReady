from django.conf import settings
from django.db import models
from django.utils import timezone

from core.models import AppendOnlyModel, TimeStampedModel


class FacilityLevel(models.IntegerChoices):
    LEVEL_2 = 2, "Level 2"
    LEVEL_3 = 3, "Level 3"
    LEVEL_4 = 4, "Level 4"
    LEVEL_5 = 5, "Level 5"
    LEVEL_6 = 6, "Level 6"


class FacilityType(models.TextChoices):
    PUBLIC = "public", "Public"
    PRIVATE = "private", "Private"
    FAITH_BASED = "faith_based", "Faith-based"
    OTHER = "other", "Other"


class AdminStatus(models.TextChoices):
    """Administrative status. Distinct from verified capability and operational readiness."""

    DRAFT = "draft", "Draft"
    PENDING_VERIFICATION = "pending_verification", "Pending verification"
    ACTIVE = "active", "Active"
    SUSPENDED = "suspended", "Suspended"
    INACTIVE = "inactive", "Inactive"
    REJECTED = "rejected", "Rejected"


class Facility(TimeStampedModel):
    name = models.CharField(max_length=200)
    registration_code = models.CharField(max_length=50, unique=True)
    level = models.PositiveSmallIntegerField(choices=FacilityLevel.choices)
    facility_type = models.CharField(max_length=20, choices=FacilityType.choices)
    county = models.ForeignKey("accounts.County", on_delete=models.PROTECT, related_name="facilities")
    sub_county = models.CharField(max_length=100)
    ward = models.CharField(max_length=100, blank=True)
    physical_address = models.CharField(max_length=255, blank=True)
    latitude = models.DecimalField(max_digits=9, decimal_places=6, null=True, blank=True)
    longitude = models.DecimalField(max_digits=9, decimal_places=6, null=True, blank=True)
    phone = models.CharField(max_length=30, blank=True)
    email = models.EmailField(blank=True)

    admin_status = models.CharField(max_length=25, choices=AdminStatus.choices, default=AdminStatus.DRAFT)

    # Referral participation settings (must follow verified capabilities and county protocols)
    can_initiate_referrals = models.BooleanField(default=False)
    can_receive_referrals = models.BooleanField(default=False)
    can_receive_maternal_emergencies = models.BooleanField(default=False)
    accepted_emergency_categories = models.JSONField(default=list, blank=True)

    class Meta:
        verbose_name_plural = "facilities"
        ordering = ["name"]
        indexes = [models.Index(fields=["county", "admin_status"])]

    def __str__(self):
        return f"{self.name} ({self.registration_code})"

    @property
    def is_matchable(self):
        """Administrative gate only; capability verification and readiness are checked separately."""
        return (
            self.admin_status == AdminStatus.ACTIVE
            and self.can_receive_referrals
            and self.can_receive_maternal_emergencies
        )


class ContactRole(models.TextChoices):
    SUPERINTENDENT = "superintendent", "Medical superintendent / facility in-charge"
    MATERNITY_IN_CHARGE = "maternity_in_charge", "Maternity unit in-charge"
    REFERRAL_COORDINATOR = "referral_coordinator", "Referral coordinator"
    OTHER = "other", "Other"


class FacilityContact(TimeStampedModel):
    facility = models.ForeignKey(Facility, on_delete=models.PROTECT, related_name="contacts")
    contact_role = models.CharField(max_length=30, choices=ContactRole.choices)
    full_name = models.CharField(max_length=150)
    phone = models.CharField(max_length=30, blank=True)
    email = models.EmailField(blank=True)
    is_active = models.BooleanField(default=True)


class Capability(models.TextChoices):
    BEMONC = "bemonc", "Basic emergency obstetric and newborn care"
    CEMONC = "cemonc", "Comprehensive emergency obstetric and newborn care"
    BLOOD_TRANSFUSION = "blood_transfusion", "Blood transfusion services"
    OPERATING_THEATRE = "operating_theatre", "Operating theatre"
    ANAESTHESIA = "anaesthesia", "Anaesthesia services"
    OBSTETRIC_SERVICES = "obstetric_services", "Obstetric services"
    CRITICAL_CARE = "critical_care", "Critical care / ICU"
    NEONATAL_CARE = "neonatal_care", "Neonatal care"
    LABORATORY = "laboratory", "Laboratory services"
    MATERNITY = "maternity", "Maternity services"


class VerificationStatus(models.TextChoices):
    UNVERIFIED = "unverified", "Unverified"
    VERIFIED = "verified", "Verified"
    REJECTED = "rejected", "Rejected"
    REVERIFICATION_REQUESTED = "reverification_requested", "Re-verification requested"


class FacilityCapability(TimeStampedModel):
    """Registered (declared) capability plus its verification state. Not current availability."""

    facility = models.ForeignKey(Facility, on_delete=models.PROTECT, related_name="capabilities")
    capability = models.CharField(max_length=30, choices=Capability.choices)
    declared = models.BooleanField(default=True)
    verification_status = models.CharField(
        max_length=30, choices=VerificationStatus.choices, default=VerificationStatus.UNVERIFIED
    )
    verified_at = models.DateTimeField(null=True, blank=True)
    verified_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.PROTECT, related_name="+"
    )
    notes = models.TextField(blank=True)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["facility", "capability"], name="uniq_facility_capability")]
        verbose_name_plural = "facility capabilities"


class FacilityVerification(AppendOnlyModel):
    """Immutable verification record. Changing a capability's status must create one of these."""

    facility = models.ForeignKey(Facility, on_delete=models.PROTECT, related_name="verifications")
    capability = models.CharField(max_length=30, choices=Capability.choices, blank=True)
    verification_type = models.CharField(max_length=50)  # e.g. registration, capability, reverification
    outcome = models.CharField(max_length=30, choices=VerificationStatus.choices)
    verified_by = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT, related_name="+")
    verified_at = models.DateTimeField(default=timezone.now)
    notes = models.TextField(blank=True)


class ApplicationStatus(models.TextChoices):
    DRAFT = "draft", "Draft"
    SUBMITTED = "submitted", "Submitted"
    UNDER_REVIEW = "under_review", "Under review"
    ADDITIONAL_INFO_REQUIRED = "additional_info_required", "Additional information required"
    APPROVED = "approved", "Approved"
    REJECTED = "rejected", "Rejected"


class FacilityApplication(TimeStampedModel):
    reference = models.CharField(max_length=30, unique=True, editable=False)
    facility = models.OneToOneField(Facility, on_delete=models.PROTECT, related_name="application")
    submitted_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.PROTECT, related_name="+"
    )
    status = models.CharField(max_length=30, choices=ApplicationStatus.choices, default=ApplicationStatus.DRAFT)
    requested_services = models.JSONField(default=list, blank=True)
    supporting_information = models.TextField(blank=True)
    review_notes = models.TextField(blank=True)
    reviewed_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.PROTECT, related_name="+"
    )
    reviewed_at = models.DateTimeField(null=True, blank=True)
    submitted_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        ordering = ["-created_at"]

    def save(self, *args, **kwargs):
        if not self.reference:
            self.reference = f"APP-{timezone.now():%Y%m%d}-{str(self.id)[:6].upper()}"
        super().save(*args, **kwargs)


class ApplicationDecision(AppendOnlyModel):
    """Every application status change: admin, decision, timestamp, reason, previous and new status."""

    application = models.ForeignKey(FacilityApplication, on_delete=models.PROTECT, related_name="history")
    administrator = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT, related_name="+")
    decision = models.CharField(max_length=30)
    previous_status = models.CharField(max_length=30, choices=ApplicationStatus.choices)
    new_status = models.CharField(max_length=30, choices=ApplicationStatus.choices)
    reason = models.TextField(blank=True)


class Resource(models.TextChoices):
    BLOOD_TRANSFUSION = "blood_transfusion", "Blood transfusion"
    OPERATING_THEATRE = "operating_theatre", "Operating theatre"
    ANAESTHESIA = "anaesthesia", "Anaesthesia"
    OBSTETRIC_STAFF = "obstetric_staff", "Obstetric staff"
    MATERNITY_BEDS = "maternity_beds", "Maternity beds"
    CRITICAL_CARE = "critical_care", "Critical care"
    NEONATAL_SUPPORT = "neonatal_support", "Neonatal support"


class ReadinessStatus(models.TextChoices):
    AVAILABLE = "available", "Available"
    LIMITED = "limited", "Limited"
    UNAVAILABLE = "unavailable", "Unavailable"
    UNKNOWN = "unknown", "Unknown"


def freshness_window(county):
    """County-configurable freshness window, falling back to the global default."""
    from datetime import timedelta

    from django.conf import settings as dj_settings

    hours = county.readiness_freshness_hours if county and county.readiness_freshness_hours else None
    return timedelta(hours=hours or dj_settings.READINESS_FRESHNESS_HOURS)


def effective_readiness_status(status, last_updated, county):
    if last_updated is None or timezone.now() - last_updated > freshness_window(county):
        return ReadinessStatus.UNKNOWN
    return status


class FacilityReadiness(TimeStampedModel):
    """Current operational readiness, entered by facility staff (never overwritten by county admins)."""

    facility = models.ForeignKey(Facility, on_delete=models.PROTECT, related_name="readiness")
    resource = models.CharField(max_length=30, choices=Resource.choices)
    status = models.CharField(max_length=15, choices=ReadinessStatus.choices, default=ReadinessStatus.UNKNOWN)
    updated_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.PROTECT, related_name="+"
    )
    last_updated = models.DateTimeField(default=timezone.now)

    class Meta:
        constraints = [models.UniqueConstraint(fields=["facility", "resource"], name="uniq_facility_resource")]
        verbose_name_plural = "facility readiness"

    @property
    def effective_status(self):
        """Computed at read time. Stale data is UNKNOWN, never AVAILABLE."""
        return effective_readiness_status(self.status, self.last_updated, self.facility.county)

    @property
    def is_stale(self):
        return self.effective_status == ReadinessStatus.UNKNOWN and self.status != ReadinessStatus.UNKNOWN


class FacilityReadinessHistory(AppendOnlyModel):
    """Append-only log of readiness updates. Never backfilled or invented."""

    facility = models.ForeignKey(Facility, on_delete=models.PROTECT, related_name="readiness_history")
    resource = models.CharField(max_length=30, choices=Resource.choices)
    status = models.CharField(max_length=15, choices=ReadinessStatus.choices)
    updated_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.PROTECT, related_name="+"
    )
    recorded_at = models.DateTimeField(default=timezone.now)

    class Meta:
        verbose_name_plural = "facility readiness history"
        indexes = [models.Index(fields=["facility", "resource", "-recorded_at"])]
