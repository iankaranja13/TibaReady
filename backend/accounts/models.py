from django.contrib.auth.models import AbstractBaseUser, BaseUserManager, PermissionsMixin
from django.db import models

from core.models import TimeStampedModel


class County(TimeStampedModel):
    name = models.CharField(max_length=100, unique=True)
    code = models.CharField(max_length=10, unique=True, blank=True, null=True)
    # Administrative setting; falls back to settings.READINESS_FRESHNESS_HOURS when null.
    readiness_freshness_hours = models.PositiveIntegerField(null=True, blank=True)

    class Meta:
        verbose_name_plural = "counties"
        ordering = ["name"]

    def __str__(self):
        return self.name


class Role(models.TextChoices):
    NURSE = "nurse", "Nurse"
    CLINICAL_OFFICER = "clinical_officer", "Clinical officer"
    DOCTOR = "doctor", "Doctor"
    ON_CALL_OBSTETRICIAN = "on_call_obstetrician", "On-call obstetrician"
    MATERNITY_IN_CHARGE = "maternity_in_charge", "Maternity unit in-charge"
    FACILITY_REFERRAL_COORDINATOR = "facility_referral_coordinator", "Facility referral coordinator"
    COUNTY_REFERRAL_COORDINATOR = "county_referral_coordinator", "County referral coordinator"
    COUNTY_HEALTH_ADMIN = "county_health_admin", "County health administrator"
    COUNTY_MNH_COORDINATOR = "county_mnh_coordinator", "County maternal and newborn health coordinator"
    SYSTEM_ADMIN = "system_admin", "System administrator"


COUNTY_ROLES = {
    Role.COUNTY_REFERRAL_COORDINATOR,
    Role.COUNTY_HEALTH_ADMIN,
    Role.COUNTY_MNH_COORDINATOR,
    Role.SYSTEM_ADMIN,
}


class AccountStatus(models.TextChoices):
    INVITED = "invited", "Invited"
    ACTIVE = "active", "Active"
    SUSPENDED = "suspended", "Suspended"
    DEACTIVATED = "deactivated", "Deactivated"


class UserManager(BaseUserManager):
    use_in_migrations = True

    def create_user(self, email, password=None, **extra):
        if not email:
            raise ValueError("Email is required")
        user = self.model(email=self.normalize_email(email), **extra)
        user.set_password(password)
        user.save(using=self._db)
        return user

    def create_superuser(self, email, password=None, **extra):
        extra.setdefault("is_staff", True)
        extra.setdefault("is_superuser", True)
        extra.setdefault("role", Role.SYSTEM_ADMIN)
        return self.create_user(email, password, **extra)


class User(AbstractBaseUser, PermissionsMixin, TimeStampedModel):
    email = models.EmailField(unique=True)
    full_name = models.CharField(max_length=150)
    designation = models.CharField(max_length=100, blank=True)
    phone = models.CharField(max_length=30, blank=True)
    role = models.CharField(max_length=40, choices=Role.choices)
    county = models.ForeignKey(County, null=True, blank=True, on_delete=models.PROTECT, related_name="users")
    facility = models.ForeignKey(
        "facilities.Facility", null=True, blank=True, on_delete=models.PROTECT, related_name="users"
    )
    status = models.CharField(max_length=20, choices=AccountStatus.choices, default=AccountStatus.ACTIVE)
    is_staff = models.BooleanField(default=False)

    objects = UserManager()
    USERNAME_FIELD = "email"
    REQUIRED_FIELDS = ["full_name"]

    @property
    def is_active(self):
        return self.status == AccountStatus.ACTIVE

    @property
    def is_county_user(self):
        return self.role in COUNTY_ROLES

    def __str__(self):
        return f"{self.full_name} <{self.email}>"
