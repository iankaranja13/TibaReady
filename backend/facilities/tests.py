from datetime import timedelta

from django.utils import timezone

from audit.models import AuditLog
from core.test_utils import ApiTestBase
from facilities.models import (
    AdminStatus, ApplicationStatus, Facility, FacilityApplication, FacilityReadiness, FacilityReadinessHistory,
    FacilityVerification,
)

NEW_FACILITY = {
    "facility": {
        "name": "New Mission Hospital", "registration_code": "N-100", "level": 4, "facility_type": "faith_based",
        "sub_county": "Ruaraka", "can_receive_referrals": True, "can_receive_maternal_emergencies": True,
        "capabilities": [{"capability": "blood_transfusion"}],
        "contacts": [{"contact_role": "superintendent", "full_name": "Dr Test"}],
    },
    "requested_services": ["maternal_emergency"],
}


class FacilityAccessTests(ApiTestBase):
    def test_list_and_detail_are_county_scoped(self):
        r = self.as_user(self.admin_a).get("/api/v1/facilities/")
        names = {f["name"] for f in r.data["results"]}
        self.assertEqual(names, {"Hospital A"})
        self.assertEqual(self.client.get(f"/api/v1/facilities/{self.facility_b.id}/").status_code, 404)
        self.assertEqual(self.client.get(f"/api/v1/facilities/{self.facility_a.id}/").status_code, 200)

    def test_filters(self):
        self.facility("Hospital A2", "A-002", self.county_a, AdminStatus.SUSPENDED)
        c = self.as_user(self.admin_a)
        self.assertEqual(len(c.get("/api/v1/facilities/?admin_status=SUSPENDED").data["results"]), 1)
        self.assertEqual(len(c.get("/api/v1/facilities/?level=4&can_receive=true").data["results"]), 2)

    def test_detail_separates_declared_verified_and_readiness(self):
        cap = self.capability(self.facility_a)
        self.capability(self.facility_a, "operating_theatre")
        c = self.as_user(self.admin_a)
        c.post(f"/api/v1/facilities/{self.facility_a.id}/capabilities/{cap.id}/verify/", {"outcome": "VERIFIED"})
        d = c.get(f"/api/v1/facilities/{self.facility_a.id}/").data
        self.assertEqual(len(d["declared_capabilities"]), 2)
        self.assertEqual([x["capability"] for x in d["verified_capabilities"]], ["blood_transfusion"])
        self.assertEqual(d["readiness"]["blood_transfusion"]["effective_status"], "unknown")

    def test_patch_requires_admin_and_audits_status_change(self):
        url = f"/api/v1/facilities/{self.facility_a.id}/"
        self.assertEqual(self.as_user(self.coord_a).patch(url, {"admin_status": "SUSPENDED"}).status_code, 403)
        self.assertEqual(self.as_user(self.nurse_a).patch(url, {"phone": "1"}).status_code, 403)
        self.assertEqual(self.as_user(self.admin_b).patch(url, {"phone": "1"}).status_code, 404)
        r = self.as_user(self.admin_a).patch(url, {"admin_status": "SUSPENDED", "status_reason": "Audit"})
        self.assertEqual(r.status_code, 200, r.content)
        self.assertEqual(r.data["admin_status"], "suspended")
        log = AuditLog.objects.get(action="status_changed")
        self.assertEqual(log.previous_value["admin_status"], "active")
        self.assertEqual(log.responsible_user, self.admin_a)

    def test_patch_profile_audited_and_invalid_transition_blocked(self):
        url = f"/api/v1/facilities/{self.facility_a.id}/"
        c = self.as_user(self.admin_a)
        self.assertEqual(c.patch(url, {"phone": "0700"}).status_code, 200)
        self.assertTrue(AuditLog.objects.filter(action="profile_updated", entity_id=str(self.facility_a.id)).exists())
        pending = self.facility("P", "P-1", self.county_a, AdminStatus.PENDING_VERIFICATION)
        r = c.patch(f"/api/v1/facilities/{pending.id}/", {"admin_status": "ACTIVE"})
        self.assertEqual(r.status_code, 400)  # activation only via application approval

    def test_patch_cannot_change_capabilities_directly(self):
        self.capability(self.facility_a)
        self.as_user(self.admin_a).patch(f"/api/v1/facilities/{self.facility_a.id}/",
                                         {"capabilities": [{"capability": "icu"}]}, format="json")
        self.assertEqual(self.facility_a.capabilities.count(), 1)


class ApplicationWorkflowTests(ApiTestBase):
    def submit(self, user=None, payload=None):
        return self.as_user(user or self.admin_a).post(
            "/api/v1/facilities/applications/", {**NEW_FACILITY, "facility": {**NEW_FACILITY["facility"], "county": str(self.county_a.id)}} if payload is None else payload,
            format="json")

    def test_submit_creates_pending_facility_and_audit(self):
        r = self.submit()
        self.assertEqual(r.status_code, 201, r.content)
        self.assertEqual(r.data["status"], "submitted")
        f = Facility.objects.get(registration_code="N-100")
        self.assertEqual(f.admin_status, AdminStatus.PENDING_VERIFICATION)
        self.assertFalse(f.is_matchable)
        self.assertTrue(AuditLog.objects.filter(action="application_submitted").exists())

    def test_submit_permissions_and_county(self):
        self.assertEqual(self.submit(self.coord_a).status_code, 403)
        self.assertEqual(self.submit(self.nurse_a).status_code, 403)
        bad = {**NEW_FACILITY, "facility": {**NEW_FACILITY["facility"], "county": str(self.county_b.id)}}
        self.assertEqual(self.submit(payload=bad).status_code, 400)

    def test_duplicate_registration_code_rejected(self):
        self.submit()
        payload = {**NEW_FACILITY, "facility": {**NEW_FACILITY["facility"], "county": str(self.county_a.id)}}
        self.assertEqual(self.submit(payload=payload).status_code, 400)

    def test_list_filter_and_county_scope(self):
        self.submit()
        c = self.as_user(self.admin_a)
        self.assertEqual(len(c.get("/api/v1/facilities/applications/?status=SUBMITTED").data["results"]), 1)
        self.assertEqual(len(c.get("/api/v1/facilities/applications/?status=APPROVED").data["results"]), 0)
        self.assertEqual(len(self.as_user(self.admin_b).get("/api/v1/facilities/applications/").data["results"]), 0)
        self.assertEqual(self.as_user(self.coord_a).get("/api/v1/facilities/applications/").status_code, 403)

    def test_decision_rules_and_full_approval_flow(self):
        app = FacilityApplication.objects.get(pk=self.submit().data["id"])
        url = f"/api/v1/facilities/applications/{app.id}/decision/"
        c = self.as_user(self.admin_a)

        self.assertEqual(c.post(url, {"decision": "REJECTED"}).status_code, 400)  # reason mandatory
        self.assertEqual(c.post(url, {"decision": "INFO_REQUIRED", "reason": ""}).status_code, 400)
        r = c.post(url, {"decision": "APPROVED"})  # capability not verified yet
        self.assertEqual(r.status_code, 400)
        app.facility.refresh_from_db()
        self.assertEqual(app.facility.admin_status, AdminStatus.PENDING_VERIFICATION)

        cap = app.facility.capabilities.get()
        v = c.post(f"/api/v1/facilities/{app.facility.id}/capabilities/{cap.id}/verify/",
                   {"outcome": "VERIFIED", "notes": "Licence seen"})
        self.assertEqual(v.status_code, 201, v.content)
        self.assertEqual(FacilityVerification.objects.count(), 1)
        self.assertTrue(AuditLog.objects.filter(action="capability_verified").exists())

        self.assertEqual(self.as_user(self.coord_a).post(url, {"decision": "APPROVED"}).status_code, 403)
        self.assertEqual(self.as_user(self.admin_b).post(url, {"decision": "APPROVED"}).status_code, 404)

        r = self.as_user(self.admin_a).post(url, {"decision": "APPROVED"})
        self.assertEqual(r.status_code, 200, r.content)
        app.facility.refresh_from_db()
        self.assertEqual(app.facility.admin_status, AdminStatus.ACTIVE)
        entry = r.data["history"][-1]
        self.assertEqual((entry["previous_status"], entry["new_status"]), ("submitted", "approved"))
        log = AuditLog.objects.get(action="application_approved")
        self.assertEqual(log.responsible_user, self.admin_a)

        self.assertEqual(c.post(url, {"decision": "REJECTED", "reason": "late"}).status_code, 400)  # already decided

    def test_reject_with_reason_records_everything(self):
        app = FacilityApplication.objects.get(pk=self.submit().data["id"])
        r = self.as_user(self.admin_a).post(f"/api/v1/facilities/applications/{app.id}/decision/",
                                            {"decision": "rejected", "reason": "Licence expired"})
        self.assertEqual(r.status_code, 200)
        app.refresh_from_db()
        self.assertEqual(app.status, ApplicationStatus.REJECTED)
        self.assertEqual(app.facility.admin_status, AdminStatus.REJECTED)
        log = AuditLog.objects.get(action="application_rejected")
        self.assertEqual(log.new_value["reason"], "Licence expired")

    def test_verification_is_append_only_and_rejection_needs_notes(self):
        cap = self.capability(self.facility_a)
        url = f"/api/v1/facilities/{self.facility_a.id}/capabilities/{cap.id}/verify/"
        c = self.as_user(self.admin_a)
        self.assertEqual(c.post(url, {"outcome": "REJECTED"}).status_code, 400)
        c.post(url, {"outcome": "VERIFIED"})
        c.post(url, {"outcome": "REJECTED", "notes": "Re-inspection failed"})
        self.assertEqual(FacilityVerification.objects.count(), 2)  # history kept, not overwritten
        v = FacilityVerification.objects.first()
        with self.assertRaises(ValueError):
            v.delete()
        self.assertEqual(self.as_user(self.coord_a).post(url, {"outcome": "VERIFIED"}).status_code, 403)


class ReadinessTests(ApiTestBase):
    def post(self, user, facility, **body):
        return self.as_user(user).post(f"/api/v1/facilities/{facility.id}/readiness/",
                                       body or {"resource": "blood_transfusion", "status": "AVAILABLE"})

    def cell(self, user=None, facility=None):
        r = self.as_user(user or self.admin_a).get("/api/v1/facilities/readiness/")
        row = next(x for x in r.data["results"] if x["facility"] == (facility or self.facility_a).id)
        return row["resources"]["blood_transfusion"]

    def test_staff_update_appends_history_and_shows_available(self):
        r = self.post(self.nurse_a, self.facility_a)
        self.assertEqual(r.status_code, 201, r.content)
        self.post(self.nurse_a, self.facility_a, resource="blood_transfusion", status="UNAVAILABLE")
        self.assertEqual(FacilityReadinessHistory.objects.count(), 2)
        self.assertEqual(FacilityReadiness.objects.count(), 1)  # current state upserted
        self.assertEqual(self.cell()["effective_status"], "unavailable")
        self.assertEqual(self.cell()["updated_by"], "nurse_a")

    def test_only_own_facility_staff_may_write(self):
        self.assertEqual(self.post(self.admin_a, self.facility_a).status_code, 403)  # county admins can't write
        self.assertEqual(self.post(self.coord_a, self.facility_a).status_code, 403)
        other = self.facility("Hosp A2", "A-002", self.county_a)
        self.assertEqual(self.post(self.nurse_a, other).status_code, 403)
        self.assertEqual(self.post(self.nurse_a, self.facility_a, resource="blood_transfusion", status="UNKNOWN").status_code, 400)

    def test_inactive_facility_cannot_update(self):
        self.facility_a.admin_status = AdminStatus.SUSPENDED
        self.facility_a.save()
        self.assertEqual(self.post(self.nurse_a, self.facility_a).status_code, 400)

    def test_stale_readiness_is_unknown(self):
        self.post(self.nurse_a, self.facility_a)
        FacilityReadiness.objects.update(last_updated=timezone.now() - timedelta(hours=48))
        c = self.cell()
        self.assertEqual(c["status"], "available")  # stored value untouched
        self.assertEqual(c["effective_status"], "unknown")
        self.assertTrue(c["is_stale"])
        detail = self.client.get(f"/api/v1/facilities/{self.facility_a.id}/").data
        self.assertEqual(detail["readiness"]["blood_transfusion"]["effective_status"], "unknown")
        self.assertTrue(detail["readiness"]["blood_transfusion"]["is_stale"])

    def test_county_freshness_window_is_configurable(self):
        self.post(self.nurse_a, self.facility_a)
        FacilityReadiness.objects.update(last_updated=timezone.now() - timedelta(hours=3))
        self.assertEqual(self.cell()["effective_status"], "available")  # within default 12h
        self.county_a.readiness_freshness_hours = 2
        self.county_a.save()
        self.assertEqual(self.cell()["effective_status"], "unknown")

    def test_missing_resource_is_unknown_and_matrix_is_county_scoped(self):
        r = self.as_user(self.admin_a).get("/api/v1/facilities/readiness/")
        ids = {x["facility"] for x in r.data["results"]}
        self.assertEqual(ids, {self.facility_a.id})
        self.assertEqual(r.data["results"][0]["resources"]["maternity_beds"]["effective_status"], "unknown")

    def test_matrix_not_visible_to_facility_staff(self):
        self.assertEqual(self.as_user(self.nurse_a).get("/api/v1/facilities/readiness/").status_code, 403)
