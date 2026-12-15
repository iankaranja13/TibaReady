"""Additive API extensions used by the county dashboard (see docs/api-contract.md, 'Dashboard extensions')."""
from datetime import timedelta

from django.utils import timezone

from core.test_utils import WorkflowTestBase
from facilities.models import FacilityReadiness


class DashboardExtensionTests(WorkflowTestBase):
    def test_page_size_parameter(self):
        for i in range(30):
            self.facility(f"Extra {i}", f"X-{i}", self.county_a)
        c = self.as_user(self.admin_a)
        self.assertEqual(len(c.get("/api/v1/facilities/").data["results"]), 25)
        r = c.get("/api/v1/facilities/?page_size=100")
        self.assertEqual(len(r.data["results"]), 33)
        self.assertIsNone(r.data["next"])
        self.assertEqual(len(c.get("/api/v1/facilities/?page_size=100000").data["results"]), 33)  # capped at 500, not an error

    def test_facility_list_expand_full_matches_detail(self):
        c = self.as_user(self.admin_a)
        slim = c.get("/api/v1/facilities/").data["results"][0]
        self.assertNotIn("capabilities", slim)
        full = c.get("/api/v1/facilities/?expand=full").data["results"]
        by_id = {f["id"]: f for f in full}
        r1 = str(self.r1.id)
        detail = c.get(f"/api/v1/facilities/{self.r1.id}/").data
        self.assertEqual(by_id[r1]["declared_capabilities"], detail["declared_capabilities"])
        self.assertEqual(by_id[r1]["readiness"], detail["readiness"])
        self.assertIn("contacts", by_id[r1])
        self.assertNotIn(str(self.facility_b.id), by_id)  # still county scoped

    def test_readiness_cells_carry_updater_id(self):
        self.as_user(self.nurse_r1).post(f"/api/v1/facilities/{self.r1.id}/readiness/",
                                         {"resource": "maternity_beds", "status": "LIMITED"})
        cell = self.as_user(self.admin_a).get(f"/api/v1/facilities/{self.r1.id}/").data["readiness"]["maternity_beds"]
        self.assertEqual(cell["updated_by_id"], self.nurse_r1.id)
        self.assertIsNone(self.as_user(self.admin_a).get(f"/api/v1/facilities/{self.r1.id}/").data["readiness"]["critical_care"]["updated_by_id"])

    def test_readiness_history_is_scoped_filtered_newest_first(self):
        c = self.as_user(self.nurse_r1)
        for st in ("LIMITED", "AVAILABLE"):
            c.post(f"/api/v1/facilities/{self.r1.id}/readiness/", {"resource": "maternity_beds", "status": st})
        self.as_user(self.doc2).post(f"/api/v1/facilities/{self.r2.id}/readiness/", {"resource": "maternity_beds", "status": "LIMITED"})
        a = self.as_user(self.admin_a)
        rows = a.get(f"/api/v1/facilities/readiness/history/?facility={self.r1.id}&resource=MATERNITY_BEDS").data["results"]
        self.assertEqual([r["status"] for r in rows], ["available", "limited"])
        self.assertEqual(rows[0]["updated_by_name"], "nurse_r1")
        self.assertEqual(len(a.get("/api/v1/facilities/readiness/history/").data["results"]), 3)
        self.assertEqual(len(self.as_user(self.admin_b).get("/api/v1/facilities/readiness/history/").data["results"]), 0)
        self.assertEqual(self.as_user(self.nurse_a).get("/api/v1/facilities/readiness/history/").status_code, 403)

    def test_referral_board_fields_and_decisions_endpoint(self):
        d = self.create_referral(self.r1)
        self.decide(self.doc1, d["id"], "ACCEPTED")
        self.set_status(self.nurse_a, d["id"], "TRANSFERRED")
        row = self.as_user(self.admin_a).get("/api/v1/referrals/").data["results"][0]
        for k in ("first_response_at", "accepted_at", "transferred_at"):
            self.assertIsNotNone(row[k], k)
        self.assertIsNone(row["arrived_at"])
        self.assertIsNone(row["completed_at"])
        self.assertEqual(row["required_resources"], ["blood_transfusion", "operating_theatre"])
        self.assertNotIn("original_notes", row)
        self.assertFalse(row["is_escalated"])
        decisions = self.as_user(self.admin_a).get("/api/v1/referrals/decisions/").data["results"]
        self.assertEqual([(x["decision"], x["referral"]) for x in decisions], [("accepted", self.referral_uuid(d["id"]))])
        self.assertEqual(len(self.as_user(self.admin_b).get("/api/v1/referrals/decisions/").data["results"]), 0)
        self.assertEqual(self.as_user(self.nurse_a).get("/api/v1/referrals/decisions/").status_code, 403)

    @staticmethod
    def referral_uuid(value):
        import uuid
        return uuid.UUID(str(value))

    def test_board_marks_open_escalations(self):
        d = self.create_referral(self.r1)
        self.set_status(self.coord_a, d["id"], "ESCALATED")
        self.assertTrue(self.as_user(self.admin_a).get("/api/v1/referrals/").data["results"][0]["is_escalated"])

    def test_escalation_exposes_raiser_role(self):
        d = self.create_referral(self.r1)
        self.set_status(self.coord_a, d["id"], "ESCALATED")
        e = self.as_user(self.coord_a).get("/api/v1/escalations/").data["results"][0]
        self.assertEqual(e["raised_by_role"], "county_referral_coordinator")

    def test_assignable_users_for_any_county_user(self):
        mnh = self.user("mnh@x.ke", "county_mnh_coordinator", self.county_a)
        self.as_user(self.coord_a)
        r = self.client.get("/api/v1/users/?assignable=1")
        self.assertEqual(r.status_code, 200)
        self.assertEqual({u["email"] for u in r.data["results"]}, {"admin_a@x.ke", "coord_a@x.ke"})  # no MNH, no nurses, no county B
        self.assertEqual(self.client.get("/api/v1/users/").status_code, 403)  # full list still admin-only
        self.assertEqual(self.as_user(mnh).get("/api/v1/users/?assignable=1").status_code, 200)
        self.assertEqual(self.as_user(self.nurse_a).get("/api/v1/users/?assignable=1").status_code, 403)

    def test_overview_reports_county_settings(self):
        self.county_a.readiness_freshness_hours = 6
        self.county_a.save()
        s = self.as_user(self.admin_a).get("/api/v1/dashboard/overview/").data["settings"]
        self.assertEqual(s["readiness_freshness_hours"], 6)
        self.assertEqual(s["critical_response_threshold_minutes"], 2 * s["response_threshold_minutes"])
        self.assertEqual(s["multiple_decline_threshold"], 2)
        FacilityReadiness.objects.update(last_updated=timezone.now() - timedelta(hours=7))  # stale under 6h window

    def test_ruptured_ectopic_is_an_accepted_category(self):
        d = self.create_referral(self.r1, emergency_category="RUPTURED_ECTOPIC")
        self.assertEqual(d["emergency_category"], "ruptured_ectopic")

    def test_decision_carries_responder_name(self):
        d = self.create_referral(self.r1)
        self.decide(self.doc1, d["id"], "ACCEPTED")
        row = self.as_user(self.admin_a).get("/api/v1/referrals/decisions/").data["results"][0]
        self.assertEqual(row["responsible_user_name"], self.doc1.full_name)

    def test_escalation_list_filters_by_referral(self):
        a, b = self.create_referral(self.r1), self.create_referral(self.r1)
        self.set_status(self.coord_a, a["id"], "ESCALATED")
        self.set_status(self.coord_a, b["id"], "ESCALATED")
        c = self.as_user(self.coord_a)
        self.assertEqual(len(c.get("/api/v1/escalations/").data["results"]), 2)
        rows = c.get(f"/api/v1/escalations/?referral={a['id']}").data["results"]
        self.assertEqual([str(x["referral"]) for x in rows], [str(a["id"])])
        self.assertEqual(c.get("/api/v1/escalations/?referral=not-a-uuid").data["results"], [])

    def test_audit_log_filters_by_entity_id(self):
        d = self.create_referral(self.r1)
        self.decide(self.doc1, d["id"], "ACCEPTED")
        self.create_referral(self.r1)
        c = self.as_user(self.admin_a)
        rows = c.get(f"/api/v1/audit-logs/?entity_id={d['id']}").data["results"]
        self.assertTrue(rows and all(str(x["entity_id"]) == str(d["id"]) for x in rows))
