from datetime import timedelta

from django.utils import timezone

from audit.models import AuditLog
from core.test_utils import WorkflowTestBase
from escalations.models import CoordinationNote, Escalation
from facilities.models import FacilityReadiness
from notifications.models import Notification
from referrals.models import ReferralEvent


class EscalationWorkflowTests(WorkflowTestBase):
    def setUp(self):
        super().setUp()
        d = self.create_referral(self.r1)
        self.referral_id = d["id"]
        self.set_status(self.coord_a, self.referral_id, "ESCALATED", escalation_reason="NO_RESPONSE")
        self.esc = Escalation.objects.get()
        self.url = f"/api/v1/escalations/{self.esc.id}"

    def test_queue_visibility_and_roles(self):
        r = self.as_user(self.coord_a).get("/api/v1/escalations/?status=OPEN")
        self.assertEqual(len(r.data["results"]), 1)
        self.assertEqual(r.data["results"][0]["referral_reference"], Escalation.objects.get().referral.reference)
        self.assertEqual(len(self.as_user(self.admin_b).get("/api/v1/escalations/").data["results"]), 0)
        self.assertEqual(self.as_user(self.nurse_a).get("/api/v1/escalations/").status_code, 403)
        self.assertEqual(self.as_user(self.admin_b).post(f"{self.url}/assign/", {}).status_code, 404)

    def test_assign_audited_and_status_assigned(self):
        r = self.as_user(self.coord_a).post(f"{self.url}/assign/", {}, format="json")
        self.assertEqual(r.status_code, 200, r.content)
        self.assertEqual(r.data["status"], "assigned")
        self.assertEqual(r.data["assigned_coordinator"], self.coord_a.id)
        self.assertTrue(AuditLog.objects.filter(action="assigned", entity_id=str(self.esc.id), responsible_user=self.coord_a).exists())
        self.assertEqual(len(self.as_user(self.coord_a).get("/api/v1/escalations/?status=ASSIGNED").data["results"]), 1)

    def test_assign_to_another_coordinator_notifies_and_validates(self):
        other = self.user("c2@x.ke", "county_referral_coordinator", self.county_a)
        r = self.as_user(self.admin_a).post(f"{self.url}/assign/", {"coordinator": str(other.id)}, format="json")
        self.assertEqual(r.status_code, 200, r.content)
        self.assertTrue(Notification.objects.filter(recipient=other, notification_type="escalation_assigned").exists())
        self.assertEqual(self.as_user(self.admin_a).post(f"{self.url}/assign/", {"coordinator": str(self.nurse_a.id)}, format="json").status_code, 400)
        self.assertEqual(self.as_user(self.admin_a).post(f"{self.url}/assign/", {"coordinator": str(self.admin_b.id)}, format="json").status_code, 400)

    def test_mnh_coordinator_can_view_but_not_act(self):
        mnh = self.user("mnh@x.ke", "county_mnh_coordinator", self.county_a)
        self.assertEqual(self.as_user(mnh).get("/api/v1/escalations/").status_code, 200)
        for action in ("assign", "notes", "resolve"):
            self.assertEqual(self.as_user(mnh).post(f"{self.url}/{action}/", {}, format="json").status_code, 403)

    def test_notes_are_appended_and_audited(self):
        c = self.as_user(self.coord_a)
        r = c.post(f"{self.url}/notes/", {"note": "Called Pumwani", "action_taken": "Phone call"}, format="json")
        self.assertEqual(r.status_code, 201, r.content)
        c.post(f"{self.url}/notes/", {"note": "Awaiting callback"}, format="json")
        self.assertEqual(CoordinationNote.objects.count(), 2)
        self.assertEqual(AuditLog.objects.filter(action="note_added").count(), 2)
        self.assertEqual(c.post(f"{self.url}/notes/", {}, format="json").status_code, 400)
        detail = c.get("/api/v1/escalations/").data["results"][0]
        self.assertEqual(len(detail["notes"]), 2)

    def test_opening_or_assigning_never_resolves(self):
        c = self.as_user(self.coord_a)
        c.get("/api/v1/escalations/")
        c.post(f"{self.url}/assign/", {}, format="json")
        self.esc.refresh_from_db()
        self.assertNotEqual(self.esc.status, "resolved")
        self.assertIsNone(self.esc.resolved_at)

    def test_resolve_requires_notes_and_valid_category_then_is_final(self):
        c = self.as_user(self.coord_a)
        self.assertEqual(c.post(f"{self.url}/resolve/", {"resolution_category": "FACILITY_CONFIRMED", "notes": " "}, format="json").status_code, 400)
        self.assertEqual(c.post(f"{self.url}/resolve/", {"resolution_category": "MAGIC", "notes": "x"}, format="json").status_code, 400)
        r = c.post(f"{self.url}/resolve/", {"resolution_category": "FACILITY_CONFIRMED", "notes": "Pumwani confirmed by phone"}, format="json")
        self.assertEqual(r.status_code, 200, r.content)
        self.assertEqual((r.data["status"], r.data["resolution"]), ("resolved", "facility_confirmed"))
        log = AuditLog.objects.get(action="resolved")
        self.assertEqual(log.new_value["resolution"], "facility_confirmed")
        self.assertEqual(c.post(f"{self.url}/resolve/", {"resolution_category": "OTHER", "notes": "again"}, format="json").status_code, 400)
        self.assertEqual(c.post(f"{self.url}/notes/", {"note": "late"}, format="json").status_code, 400)
        self.assertTrue(Notification.objects.filter(notification_type="escalation_resolved").exists())
        self.assertTrue(ReferralEvent.objects.filter(notes__startswith="Escalation resolved").exists())

    def test_notifications_api_is_per_user(self):
        c = self.as_user(self.coord_a)
        r = c.get("/api/v1/notifications/")
        self.assertGreaterEqual(r.data["unread_count"], 1)
        n = r.data["results"][0]
        self.assertEqual(c.post(f"/api/v1/notifications/{n['id']}/read/").data["is_read"], True)
        self.assertEqual(self.as_user(self.admin_b).get("/api/v1/notifications/").data["count"], 0)
        self.assertEqual(self.as_user(self.admin_b).post(f"/api/v1/notifications/{n['id']}/read/").status_code, 404)

    def test_audit_feed_admin_only_and_county_scoped(self):
        self.as_user(self.coord_a).post(f"{self.url}/assign/", {}, format="json")
        r = self.as_user(self.admin_a).get("/api/v1/audit-logs/")
        self.assertEqual(r.status_code, 200)
        self.assertTrue(any(x["action"] == "assigned" for x in r.data["results"]))
        self.assertEqual(len(self.as_user(self.admin_b).get("/api/v1/audit-logs/").data["results"]), 0)
        self.assertEqual(self.as_user(self.coord_a).get("/api/v1/audit-logs/").status_code, 403)
        self.assertEqual(self.as_user(self.admin_a).post("/api/v1/audit-logs/", {}).status_code, 405)


class DashboardAndAnalyticsTests(WorkflowTestBase):
    def overview(self, user=None):
        r = self.as_user(user or self.admin_a).get("/api/v1/dashboard/overview/")
        self.assertEqual(r.status_code, 200, r.content)
        return r.data

    def test_kpis_count_each_state_separately(self):
        a = self.create_referral(self.r1)  # awaiting
        b = self.create_referral(self.r1)
        self.decide(self.doc1, b["id"], "ACCEPTED")  # accepted
        c = self.create_referral(self.r1)
        self.decide(self.doc1, c["id"], "ACCEPTED")
        self.set_status(self.nurse_a, c["id"], "TRANSFERRED")  # in transit bucket
        d = self.create_referral(self.r1)
        self.decide(self.doc1, d["id"], "ACCEPTED")
        self.set_status(self.nurse_a, d["id"], "TRANSFERRED")
        self.set_status(self.nurse_r1, d["id"], "ARRIVED")
        self.set_status(self.doc1, d["id"], "COMPLETED")  # completed: not active
        e = self.create_referral(self.r1)
        self.set_status(self.coord_a, e["id"], "ESCALATED")  # escalated
        k = self.overview()["kpis"]
        self.assertEqual(k["active"], 4)
        self.assertEqual(k["awaiting_acceptance"], 1)
        self.assertEqual(k["accepted"], 1)
        self.assertEqual(k["in_transit"], 1)
        self.assertEqual(k["escalated"], 1)
        self.assertEqual(k["active_facilities"], 3)  # facility_a, r1, r2
        self.assertEqual(len(self.overview()["recent_referrals"]), 5)

    def test_overview_is_county_scoped_and_role_restricted(self):
        self.create_referral(self.r1)
        k = self.overview(self.admin_b)["kpis"]
        self.assertEqual((k["active"], k["active_facilities"]), (0, 1))
        self.assertEqual(self.as_user(self.nurse_a).get("/api/v1/dashboard/overview/").status_code, 403)

    def test_delayed_response_alert_uses_administrative_threshold(self):
        d = self.create_referral(self.r1)
        self.assertEqual([a for a in self.overview()["immediate_attention"] if "No response" in a["reason"]], [])
        ReferralEvent.objects.filter(referral_id=d["id"], event_type="facility_notified").update(
            created_at=timezone.now() - timedelta(minutes=45))
        alerts = [a for a in self.overview()["immediate_attention"] if "No response" in a["reason"]]
        self.assertEqual(len(alerts), 1)
        self.assertEqual(alerts[0]["severity"], "high")
        self.assertEqual(alerts[0]["status"], "awaiting_response")
        ReferralEvent.objects.filter(referral_id=d["id"], event_type="facility_notified").update(
            created_at=timezone.now() - timedelta(minutes=90))
        self.assertEqual([a["severity"] for a in self.overview()["immediate_attention"] if "No response" in a["reason"]], ["critical"])

    def test_escalation_and_stale_readiness_alerts(self):
        d = self.create_referral(self.r2)
        FacilityReadiness.objects.filter(facility=self.r2, resource="blood_transfusion").update(
            last_updated=timezone.now() - timedelta(hours=40))
        reasons = [a["reason"] for a in self.overview()["immediate_attention"]]
        self.assertTrue(any("unknown/stale" in x and "blood_transfusion" in x for x in reasons))
        self.set_status(self.coord_a, d["id"], "ESCALATED", escalation_reason="NO_ELIGIBLE_FACILITY")
        alerts = self.overview()["immediate_attention"]
        self.assertEqual(alerts[0]["severity"], "critical")
        self.assertEqual(alerts[0]["reason"], "No eligible receiving facility")
        for key in ("reference", "emergency_category", "referring_facility", "minutes_since_submission"):
            self.assertIn(key, alerts[0])

    def test_readiness_counts_use_effective_status(self):
        FacilityReadiness.objects.filter(facility=self.r1, resource="blood_transfusion").update(
            last_updated=timezone.now() - timedelta(hours=40))
        FacilityReadiness.objects.filter(facility=self.r2, resource="blood_transfusion").update(status="limited")
        cells = self.overview()["readiness"]["cells"]
        self.assertEqual(cells["available"], 2)  # r1 and r2 theatre; r1 blood is stale, r2 blood limited
        self.assertEqual(cells["limited"], 1)
        self.assertGreaterEqual(cells["unknown"], 1)
        self.assertEqual(self.overview()["readiness"]["facilities_with_stale_or_unknown"], 3)

    def test_analytics_keeps_accepted_distinct_from_completed(self):
        a = self.create_referral(self.r1)
        self.decide(self.doc1, a["id"], "ACCEPTED")  # accepted only
        b = self.create_referral(self.r1)
        self.decide(self.doc1, b["id"], "ACCEPTED")
        self.set_status(self.nurse_a, b["id"], "TRANSFERRED")
        self.set_status(self.nurse_r1, b["id"], "ARRIVED")
        self.set_status(self.doc1, b["id"], "COMPLETED")
        c = self.create_referral(self.r1)
        self.decide(self.doc1, c["id"], "DECLINED", reason="No blood", decline_reason="blood_unavailable")
        r = self.as_user(self.admin_a).get("/api/v1/analytics/")
        self.assertEqual(r.status_code, 200, r.content)
        t, rates = r.data["totals"], r.data["rates"]
        self.assertEqual((t["referrals"], t["accepted_decisions"], t["declined_decisions"], t["completed"]), (3, 2, 1, 1))
        self.assertEqual(rates["acceptance_rate"], round(2 / 3, 4))
        self.assertEqual(rates["decline_rate"], round(1 / 3, 4))
        self.assertEqual(rates["completion_rate"], 0.5)  # 1 completed / 2 ever accepted, NOT 1 / 3
        self.assertEqual(r.data["decline_reasons"], {"blood_unavailable": 1})
        self.assertEqual(r.data["by_status"]["accepted"], 1)
        self.assertEqual(r.data["by_status"]["completed"], 1)
        self.assertEqual(r.data["time_to_first_response"]["n"], 3)

    def test_analytics_empty_period_has_null_rates_and_scoping(self):
        r = self.as_user(self.admin_b).get("/api/v1/analytics/?from=2026-01-01&to=2026-01-31")
        self.assertEqual(r.status_code, 200)
        self.assertIsNone(r.data["rates"]["acceptance_rate"])
        self.assertEqual(self.as_user(self.admin_b).get("/api/v1/analytics/?from=bad").status_code, 400)
        self.create_referral(self.r1)
        self.assertEqual(self.as_user(self.admin_b).get("/api/v1/analytics/").data["totals"]["referrals"], 0)
