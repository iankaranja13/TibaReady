"""Shared helpers for API tests."""
from django.test import override_settings
from rest_framework.test import APITestCase

from accounts.models import County, Role, User
from facilities.models import AdminStatus, Facility, FacilityCapability


@override_settings(PASSWORD_HASHERS=["django.contrib.auth.hashers.MD5PasswordHasher"])  # speed only; tests
class ApiTestBase(APITestCase):
    PASSWORD = "S3cure-pass-phrase!"

    def setUp(self):
        self.county_a = County.objects.create(name="Nairobi")
        self.county_b = County.objects.create(name="Kiambu")
        self.admin_a = self.user("admin_a@x.ke", Role.COUNTY_HEALTH_ADMIN, self.county_a)
        self.admin_b = self.user("admin_b@x.ke", Role.COUNTY_HEALTH_ADMIN, self.county_b)
        self.coord_a = self.user("coord_a@x.ke", Role.COUNTY_REFERRAL_COORDINATOR, self.county_a)
        self.facility_a = self.facility("Hospital A", "A-001", self.county_a, AdminStatus.ACTIVE)
        self.facility_b = self.facility("Hospital B", "B-001", self.county_b, AdminStatus.ACTIVE)
        self.nurse_a = self.user("nurse_a@x.ke", Role.NURSE, self.county_a, self.facility_a)

    def user(self, email, role, county, facility=None):
        return User.objects.create_user(email, self.PASSWORD, full_name=email.split("@")[0], role=role,
                                        county=county, facility=facility)

    def facility(self, name, code, county, admin_status=AdminStatus.ACTIVE):
        return Facility.objects.create(
            name=name, registration_code=code, level=4, facility_type="public", county=county,
            sub_county="Kasarani", admin_status=admin_status, can_receive_referrals=True,
            can_receive_maternal_emergencies=True,
        )

    def capability(self, facility, code="blood_transfusion"):
        return FacilityCapability.objects.create(facility=facility, capability=code)

    def as_user(self, user):
        self.client.force_authenticate(user)
        return self.client


class WorkflowTestBase(ApiTestBase):
    """Adds a receiving ecosystem: matchable hospitals R1..R3 (blood + theatre verified and fresh)."""

    def setUp(self):
        super().setUp()
        from datetime import timedelta  # noqa: F401

        self.facility_a.can_initiate_referrals = True
        self.facility_a.can_receive_referrals = False
        self.facility_a.save()
        self.r1 = self.ready_facility("Receiving One", "R-001", level=5)
        self.r2 = self.ready_facility("Receiving Two", "R-002", level=4)
        self.doc1 = self.user("doc1@x.ke", "doctor", self.county_a, self.r1)
        self.doc2 = self.user("doc2@x.ke", "on_call_obstetrician", self.county_a, self.r2)
        self.nurse_r1 = self.user("nurse_r1@x.ke", "nurse", self.county_a, self.r1)

    def ready_facility(self, name, code, county=None, level=4, caps=("blood_transfusion", "operating_theatre"),
                       status="available", hours_ago=1):
        from datetime import timedelta

        from django.utils import timezone

        from facilities.models import FacilityReadiness, VerificationStatus
        f = self.facility(name, code, county or self.county_a)
        f.level = level
        f.save()
        for c in caps:
            cap = self.capability(f, c)
            cap.verification_status = VerificationStatus.VERIFIED
            cap.save()
            FacilityReadiness.objects.create(facility=f, resource=c, status=status,
                                             last_updated=timezone.now() - timedelta(hours=hours_ago))
        return f

    def create_referral(self, receiving=None, **extra):
        body = {"patient_reference": "SYN-P-100", "referring_facility": str(self.facility_a.id),
                "emergency_category": "postpartum_haemorrhage",
                "required_resources": ["blood_transfusion", "operating_theatre"],
                "original_notes": "Synthetic notes", **extra}
        if receiving:
            body["receiving_facility"] = str(receiving.id)
        r = self.as_user(self.nurse_a).post("/api/v1/referrals/", body, format="json")
        assert r.status_code == 201, r.content
        return r.data

    def decide(self, user, referral_id, decision, **body):
        return self.as_user(user).post(f"/api/v1/referrals/{referral_id}/decision/",
                                       {"decision": decision, **body}, format="json")

    def set_status(self, user, referral_id, status, **body):
        return self.as_user(user).post(f"/api/v1/referrals/{referral_id}/status/",
                                       {"status": status, **body}, format="json")
