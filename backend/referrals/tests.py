from datetime import timedelta
from unittest import mock

from django.test import override_settings
from django.utils import timezone

from audit.models import AuditLog
from core.test_utils import WorkflowTestBase
from escalations.models import Escalation
from facilities.models import AdminStatus, FacilityReadiness, VerificationStatus
from notifications.models import Notification
from referrals.models import Referral, ReferralDecision, ReferralEvent
from referrals import ai

MATCH = "/api/v1/referrals/match/"


class MatchingTests(WorkflowTestBase):
    def ids(self, query, user=None):
        r = self.as_user(user or self.nurse_a).get(f"{MATCH}?{query}")
        self.assertEqual(r.status_code, 200, r.content)
        return {x["facility"] for x in r.data["results"]}

    def test_eligible_facilities_returned(self):
        self.assertEqual(self.ids("required_capabilities=blood_transfusion,operating_theatre"),
                         {self.r1.id, self.r2.id})

    def test_results_are_deterministic_higher_level_first(self):
        r = self.as_user(self.nurse_a).get(f"{MATCH}?required_capabilities=blood_transfusion")
        self.assertEqual([x["name"] for x in r.data["results"]], ["Receiving One", "Receiving Two"])

    def test_stale_readiness_excluded(self):
        FacilityReadiness.objects.filter(facility=self.r1, resource="blood_transfusion").update(
            last_updated=timezone.now() - timedelta(hours=48))
        self.assertEqual(self.ids("required_capabilities=blood_transfusion"), {self.r2.id})

    def test_unverified_capability_excluded(self):
        self.r1.capabilities.filter(capability="operating_theatre").update(verification_status=VerificationStatus.UNVERIFIED)
        self.assertEqual(self.ids("required_capabilities=operating_theatre"), {self.r2.id})

    def test_rejected_capability_excluded(self):
        self.r1.capabilities.update(verification_status=VerificationStatus.REJECTED)
        self.assertNotIn(self.r1.id, self.ids("required_capabilities=blood_transfusion"))

    def test_suspended_and_pending_facilities_excluded(self):
        self.r1.admin_status = AdminStatus.SUSPENDED
        self.r1.save()
        self.r2.admin_status = AdminStatus.PENDING_VERIFICATION
        self.r2.save()
        self.assertEqual(self.ids("required_capabilities=blood_transfusion"), set())

    def test_not_configured_to_receive_or_category_excluded(self):
        self.r1.can_receive_referrals = False
        self.r1.save()
        self.r2.accepted_emergency_categories = ["pre_eclampsia_eclampsia"]
        self.r2.save()
        self.assertEqual(self.ids("required_capabilities=blood_transfusion&emergency_category=POSTPARTUM_HAEMORRHAGE"), set())
        self.assertEqual(self.ids("required_capabilities=blood_transfusion&emergency_category=pre_eclampsia_eclampsia"), {self.r2.id})

    def test_unavailable_and_limited_handling(self):
        FacilityReadiness.objects.filter(facility=self.r1).update(status="unavailable")
        FacilityReadiness.objects.filter(facility=self.r2).update(status="limited")
        self.assertEqual(self.ids("required_capabilities=blood_transfusion"), set())
        self.assertEqual(self.ids("required_capabilities=blood_transfusion&allow_limited=true"), {self.r2.id})

    def test_missing_readiness_is_unknown_and_excluded(self):
        FacilityReadiness.objects.filter(facility=self.r1, resource="blood_transfusion").delete()
        self.assertEqual(self.ids("required_capabilities=blood_transfusion"), {self.r2.id})

    def test_county_isolation_and_validation(self):
        self.ready_facility("Other County", "K-9", county=self.county_b)
        self.assertNotIn("K-9", {x["registration_code"] for x in
                               self.as_user(self.nurse_a).get(f"{MATCH}?required_capabilities=blood_transfusion").data["results"]})
        self.assertEqual(self.as_user(self.nurse_a).get(MATCH).status_code, 400)
        self.assertEqual(self.as_user(self.nurse_a).get(f"{MATCH}?required_capabilities=teleport").status_code, 400)


class ReferralCreateAndVisibilityTests(WorkflowTestBase):
    def test_create_with_receiving_sets_awaiting_and_timeline(self):
        d = self.create_referral(self.r1, clinician_confirmed=True, ai_structured_notes={"situation": "x", "background": "", "observations": ""})
        self.assertEqual(d["status"], "awaiting_response")
        self.assertTrue(d["clinician_confirmed"])
        self.assertEqual([e["event_type"] for e in d["events"]], ["created", "submitted", "facility_notified"])

    def test_create_without_receiving_is_submitted(self):
        self.assertEqual(self.create_referral()["status"], "submitted")

    def test_ai_notes_unconfirmed_by_default(self):
        d = self.create_referral(ai_structured_notes={"situation": "x", "background": "", "observations": ""})
        self.assertFalse(d["clinician_confirmed"])

    def test_only_own_facility_staff_can_create_and_target_must_be_matchable(self):
        body = {"patient_reference": "P", "referring_facility": str(self.facility_a.id), "emergency_category": "other"}
        self.assertEqual(self.as_user(self.admin_a).post("/api/v1/referrals/", body, format="json").status_code, 403)
        self.assertEqual(self.as_user(self.nurse_r1).post("/api/v1/referrals/", body, format="json").status_code, 403)
        self.r1.admin_status = AdminStatus.SUSPENDED
        self.r1.save()
        r = self.as_user(self.nurse_a).post("/api/v1/referrals/", {**body, "receiving_facility": str(self.r1.id)}, format="json")
        self.assertEqual(r.status_code, 400)

    def test_county_roles_never_see_clinical_fields(self):
        d = self.create_referral(self.r1)
        admin = self.as_user(self.admin_a)
        detail = admin.get(f"/api/v1/referrals/{d['id']}/").data
        for f in ("original_notes", "ai_structured_notes", "presenting_complaint", "clinical_observations"):
            self.assertNotIn(f, detail)
        self.assertEqual(detail["patient_reference"], "SYN-P-100")
        self.assertEqual(len(detail["events"]), 3)
        nurse = self.as_user(self.nurse_a).get(f"/api/v1/referrals/{d['id']}/").data
        self.assertEqual(nurse["original_notes"], "Synthetic notes")

    def test_visibility_scoping_and_filters(self):
        d = self.create_referral(self.r1)
        self.assertEqual(len(self.as_user(self.admin_a).get("/api/v1/referrals/").data["results"]), 1)
        self.assertEqual(len(self.as_user(self.admin_b).get("/api/v1/referrals/").data["results"]), 0)
        self.assertEqual(self.as_user(self.admin_b).get(f"/api/v1/referrals/{d['id']}/").status_code, 404)
        other = self.user("n2@x.ke", "nurse", self.county_a, self.r2)
        self.assertEqual(self.as_user(other).get(f"/api/v1/referrals/{d['id']}/").status_code, 404)
        self.assertEqual(self.as_user(self.doc1).get(f"/api/v1/referrals/{d['id']}/").status_code, 200)
        c = self.as_user(self.admin_a)
        self.assertEqual(len(c.get("/api/v1/referrals/?status=AWAITING_RESPONSE").data["results"]), 1)
        self.assertEqual(len(c.get("/api/v1/referrals/?status=COMPLETED").data["results"]), 0)
        self.assertEqual(len(c.get(f"/api/v1/referrals/?receiving_facility={self.r1.id}").data["results"]), 1)


class DecisionTests(WorkflowTestBase):
    def test_accept_records_decision_event_audit(self):
        d = self.create_referral(self.r1)
        r = self.decide(self.doc1, d["id"], "ACCEPTED")
        self.assertEqual(r.status_code, 200, r.content)
        self.assertEqual(r.data["status"], "accepted")
        self.assertEqual(ReferralDecision.objects.count(), 1)
        self.assertIn("accepted", [e["event_type"] for e in r.data["events"]])
        self.assertTrue(AuditLog.objects.filter(action="referral_accepted", responsible_user=self.doc1).exists())

    def test_only_receiving_facility_decision_makers(self):
        d = self.create_referral(self.r1)
        self.assertEqual(self.decide(self.nurse_r1, d["id"], "ACCEPTED").status_code, 403)  # nurse not allowed
        self.assertEqual(self.decide(self.doc2, d["id"], "ACCEPTED").status_code, 404)  # other facility cannot even see it
        self.assertEqual(self.decide(self.admin_a, d["id"], "ACCEPTED").status_code, 403)  # county can't override
        self.assertEqual(self.decide(self.coord_a, d["id"], "DECLINED", reason="x").status_code, 403)
        self.assertEqual(self.decide(self.nurse_a, d["id"], "ACCEPTED").status_code, 403)  # referring side
        self.assertEqual(Referral.objects.get().status, "awaiting_response")

    def test_decline_requires_reason_and_records_category(self):
        d = self.create_referral(self.r1)
        self.assertEqual(self.decide(self.doc1, d["id"], "DECLINED").status_code, 400)
        r = self.decide(self.doc1, d["id"], "DECLINED", reason="Blood unavailable", decline_reason="BLOOD_UNAVAILABLE")
        self.assertEqual(r.status_code, 200, r.content)
        dec = r.data["decisions"][0]
        self.assertEqual(dec["decline_reason"], "blood_unavailable")
        self.assertIn("blood_transfusion", dec["readiness_snapshot"])

    def test_cannot_decide_twice(self):
        d = self.create_referral(self.r1)
        self.decide(self.doc1, d["id"], "ACCEPTED")
        self.assertEqual(self.decide(self.doc1, d["id"], "DECLINED", reason="x").status_code, 400)

    def test_single_decline_with_alternatives_does_not_escalate(self):
        d = self.create_referral(self.r1)
        r = self.decide(self.doc1, d["id"], "DECLINED", reason="No beds")
        self.assertEqual(r.data["status"], "declined")
        self.assertEqual(Escalation.objects.count(), 0)

    def test_multiple_declines_auto_escalate_and_notify(self):
        d = self.create_referral(self.r1)
        self.decide(self.doc1, d["id"], "DECLINED", reason="No blood", decline_reason="blood_unavailable")
        self.as_user(self.nurse_a).post(f"/api/v1/referrals/{d['id']}/reroute/", {"receiving_facility": str(self.r2.id)}, format="json")
        r = self.decide(self.doc2, d["id"], "DECLINED", reason="No theatre", decline_reason="theatre_unavailable")
        self.assertEqual(r.data["status"], "escalated")
        esc = Escalation.objects.get()
        self.assertEqual(esc.reason, "multiple_declines")
        self.assertIsNone(esc.raised_by)
        self.assertEqual(Notification.objects.filter(notification_type="multiple_declines").count(), 2)  # coordinator + admin
        self.assertEqual(Notification.objects.filter(recipient=self.admin_b).count(), 0)
        self.assertTrue(AuditLog.objects.filter(entity_type="escalation", county=self.county_a).exists())

    def test_no_eligible_facility_auto_escalates(self):
        self.r2.admin_status = AdminStatus.SUSPENDED
        self.r2.save()
        d = self.create_referral(self.r1)
        self.decide(self.doc1, d["id"], "DECLINED", reason="Full")
        self.assertEqual(Escalation.objects.get().reason, "no_eligible_facility")
        self.assertEqual(Referral.objects.get().status, "escalated")
        self.assertTrue(Notification.objects.filter(notification_type="no_eligible_facility").exists())

    def test_scenario_decline_then_alternative_accepts_then_arrival(self):
        d = self.create_referral(self.r1)
        self.decide(self.doc1, d["id"], "DECLINED", reason="No blood", decline_reason="blood_unavailable")
        self.assertEqual(self.as_user(self.nurse_a).post(f"/api/v1/referrals/{d['id']}/reroute/",
                         {"receiving_facility": str(self.r2.id)}, format="json").data["status"], "awaiting_response")
        self.assertEqual(self.decide(self.doc2, d["id"], "ACCEPTED").data["status"], "accepted")


class StatusTransitionTests(WorkflowTestBase):
    def accepted(self):
        d = self.create_referral(self.r1)
        self.decide(self.doc1, d["id"], "ACCEPTED")
        return d["id"]

    def test_full_happy_path_with_events_and_audit(self):
        rid = self.accepted()
        self.assertEqual(self.set_status(self.nurse_a, rid, "TRANSFERRED").data["status"], "transferred")
        self.assertEqual(self.set_status(self.nurse_a, rid, "IN_TRANSIT").data["status"], "in_transit")
        self.assertEqual(self.set_status(self.nurse_r1, rid, "ARRIVED").data["status"], "arrived")
        r = self.set_status(self.doc1, rid, "COMPLETED")
        self.assertEqual(r.data["status"], "completed")
        self.assertEqual([e["event_type"] for e in r.data["events"]][-4:], ["transferred", "in_transit", "arrived", "completed"])
        self.assertEqual(AuditLog.objects.filter(action__startswith="status_").count(), 4)

    def test_county_roles_cannot_fake_arrival_or_completion(self):
        rid = self.accepted()
        self.set_status(self.nurse_a, rid, "TRANSFERRED")
        for user in (self.admin_a, self.coord_a):
            for s in ("ARRIVED", "COMPLETED", "TRANSFERRED", "IN_TRANSIT"):
                self.assertEqual(self.set_status(user, rid, s).status_code, 403, (user.role, s))
        self.assertEqual(Referral.objects.get().status, "transferred")

    def test_wrong_facility_cannot_record_events(self):
        rid = self.accepted()
        self.set_status(self.nurse_a, rid, "TRANSFERRED")
        self.assertEqual(self.set_status(self.nurse_a, rid, "ARRIVED").status_code, 403)  # referring can't record arrival
        self.assertEqual(self.set_status(self.nurse_r1, rid, "IN_TRANSIT").status_code, 403)  # receiving can't dispatch

    def test_invalid_transitions_and_accept_decline_not_allowed_here(self):
        rid = self.accepted()
        self.assertEqual(self.set_status(self.nurse_a, rid, "IN_TRANSIT").status_code, 400)  # must transfer first
        self.assertEqual(self.set_status(self.nurse_r1, rid, "COMPLETED").status_code, 400)  # must arrive first
        self.assertEqual(self.set_status(self.doc1, rid, "ACCEPTED").status_code, 400)
        self.assertEqual(self.set_status(self.doc1, rid, "DECLINED").status_code, 400)
        self.assertEqual(self.set_status(self.admin_a, rid, "ESCALATED").status_code, 400)  # accepted can't escalate

    def test_county_coordinator_can_escalate_awaiting_referral(self):
        d = self.create_referral(self.r1)
        r = self.set_status(self.coord_a, d["id"], "ESCALATED", escalation_reason="NO_RESPONSE", notes="Silent")
        self.assertEqual(r.status_code, 200, r.content)
        self.assertEqual(r.data["status"], "escalated")
        self.assertEqual(Escalation.objects.get().reason, "no_response")
        self.assertEqual(self.set_status(self.coord_a, d["id"], "ESCALATED").status_code, 400)
        mnh = self.user("mnh@x.ke", "county_mnh_coordinator", self.county_a)
        d2 = self.create_referral(self.r1)
        self.assertEqual(self.set_status(mnh, d2["id"], "ESCALATED").status_code, 403)

    def test_reroute_rules(self):
        d = self.create_referral(self.r1)
        url = f"/api/v1/referrals/{d['id']}/reroute/"
        self.assertEqual(self.as_user(self.nurse_a).post(url, {"receiving_facility": str(self.r2.id)}, format="json").status_code, 400)  # not declined
        self.decide(self.doc1, d["id"], "DECLINED", reason="x")
        self.assertEqual(self.as_user(self.admin_a).post(url, {"receiving_facility": str(self.r2.id)}, format="json").status_code, 403)
        self.assertEqual(self.as_user(self.nurse_a).post(url, {"receiving_facility": str(self.facility_b.id)}, format="json").status_code, 400)


class DraftAITests(WorkflowTestBase):
    URL = "/api/v1/referrals/draft-ai/"

    def test_unset_key_gives_clear_503_and_never_blocks_referrals(self):
        with override_settings(ANTHROPIC_API_KEY=""):
            r = self.as_user(self.nurse_a).post(self.URL, {"raw_notes": "heavy bleeding"})
        self.assertEqual(r.status_code, 503)
        self.assertEqual(r.data["code"], "ai_unavailable")
        self.assertIn("ANTHROPIC_API_KEY", r.data["detail"])
        self.assertEqual(self.create_referral()["status"], "submitted")

    def test_permissions_and_validation(self):
        self.assertEqual(self.as_user(self.admin_a).post(self.URL, {"raw_notes": "x"}).status_code, 403)
        self.assertEqual(self.as_user(self.nurse_a).post(self.URL, {}).status_code, 400)
        self.assertEqual(self.as_user(self.nurse_a).post(self.URL, {"raw_notes": "x", "language": "fr"}).status_code, 400)

    def _fake(self, text, stop="end_turn"):
        block = mock.Mock(type="text", text=text)
        client = mock.Mock()
        client.beta.messages.create.return_value = mock.Mock(content=[block], stop_reason=stop)
        return client

    def test_success_with_mocked_claude(self):
        payload = ('{"ai_structured_notes":{"situation":"PPH","background":"","observations":""},'
                   '"missing_fields":["blood pressure"],"bilingual_summary":{"en":"PPH","sw":"Kutokwa damu"}}')
        client = self._fake(payload)
        with mock.patch.object(ai, "get_client", return_value=client):
            r = self.as_user(self.nurse_a).post(self.URL, {"raw_notes": "heavy bleeding", "language": "sw"})
        self.assertEqual(r.status_code, 200, r.content)
        self.assertEqual(r.data["missing_fields"], ["blood pressure"])
        self.assertEqual(r.data["bilingual_summary"]["sw"], "Kutokwa damu")
        kwargs = client.beta.messages.create.call_args.kwargs
        self.assertEqual(kwargs["model"], "claude-sonnet-5-5")
        self.assertEqual(kwargs["output_config"]["format"]["type"], "json_schema")
        self.assertEqual(set(kwargs["output_config"]["format"]["schema"]["required"]),
                         {"ai_structured_notes", "missing_fields", "bilingual_summary"})
        self.assertIn("Use ONLY information stated in the notes", kwargs["system"])
        self.assertIn("heavy bleeding", kwargs["messages"][0]["content"])

    def test_refusal_and_bad_json_return_503(self):
        for client in (self._fake("", "refusal"), self._fake("not json")):
            with mock.patch.object(ai, "get_client", return_value=client):
                r = self.as_user(self.nurse_a).post(self.URL, {"raw_notes": "x"})
            self.assertEqual(r.status_code, 503)


class SdkFailureTests(WorkflowTestBase):
    """Any Claude/SDK failure must surface as a clean 503, never a 500 traceback."""

    def test_api_errors_become_503(self):
        import anthropic
        import httpx2 as httpx  # the SDK's HTTP layer in this version

        req = httpx.Request("POST", "https://api.anthropic.com/v1/messages")
        errors = [
            anthropic.APIConnectionError(request=req),
            anthropic.AuthenticationError("bad key", response=httpx.Response(401, request=req), body=None),
            anthropic.RateLimitError("slow down", response=httpx.Response(429, request=req), body=None),
            anthropic.InternalServerError("boom", response=httpx.Response(500, request=req), body=None),
        ]
        for err in errors:
            client = mock.Mock()
            client.beta.messages.create.side_effect = err
            with mock.patch.object(ai, "get_client", return_value=client):
                r = self.as_user(self.nurse_a).post("/api/v1/referrals/draft-ai/", {"raw_notes": "x"})
            self.assertEqual(r.status_code, 503, type(err).__name__)
            self.assertEqual(r.data["code"], "ai_unavailable")


class MatchingIsDeterministicTests(WorkflowTestBase):
    def test_matching_never_touches_claude(self):
        import inspect

        from referrals import matching, views
        self.assertNotIn("anthropic", inspect.getsource(matching))
        self.assertNotIn("ai.", inspect.getsource(views.MatchView))
        with mock.patch.object(ai, "get_client", side_effect=AssertionError("Claude called for matching")), \
                mock.patch("anthropic.Anthropic", side_effect=AssertionError("Claude called for matching")):
            r = self.as_user(self.nurse_a).get("/api/v1/referrals/match/?required_capabilities=blood_transfusion")
        self.assertEqual(r.status_code, 200)
        self.assertEqual(len(r.data["results"]), 2)
        again = self.as_user(self.nurse_a).get("/api/v1/referrals/match/?required_capabilities=blood_transfusion")
        self.assertEqual(r.data["results"], again.data["results"])


class CsvExportTests(WorkflowTestBase):
    def setUp(self):
        super().setUp()
        self.a = self.create_referral(self.r1, patient_reference="SYN-P-200")
        self.b = self.create_referral(self.r2, patient_reference="=HYPERLINK(\"evil\")")
        self.decide(self.doc1, self.a["id"], "DECLINED", reason="No blood", decline_reason="blood_unavailable")

    def rows(self, response):
        import csv
        import io
        return list(csv.reader(io.StringIO(response.content.decode())))

    def test_referral_export_columns_and_content(self):
        r = self.as_user(self.admin_a).get("/api/v1/referrals/?export=csv")
        self.assertEqual(r.status_code, 200)
        self.assertTrue(r["Content-Type"].startswith("text/csv"))
        self.assertIn("attachment", r["Content-Disposition"])
        rows = self.rows(r)
        self.assertEqual(rows[0], ["referral_id", "patient_reference", "emergency_category", "referring_facility",
                                   "receiving_facility", "status", "created_at", "updated_at"])
        self.assertEqual(len(rows), 3)
        by_ref = {row[1]: row for row in rows[1:]}
        row = by_ref["SYN-P-200"]
        self.assertEqual((row[3], row[4], row[5]), ("Hospital A", "Receiving One", "declined"))
        self.assertTrue(row[0].startswith("REF-"))
        self.assertIn("T", row[6])  # ISO timestamps

    def test_export_contains_no_clinical_text_and_neutralises_formulas(self):
        body = self.as_user(self.admin_a).get("/api/v1/referrals/?export=csv").content.decode()
        self.assertNotIn("Synthetic notes", body)
        self.assertNotIn("No blood", body)
        self.assertIn("'=HYPERLINK", body)
        self.assertNotIn(",=HYPERLINK", body)

    def test_export_honours_filters_scoping_and_roles(self):
        c = self.as_user(self.admin_a)
        self.assertEqual(len(self.rows(c.get("/api/v1/referrals/?export=csv&status=DECLINED"))), 2)
        self.assertEqual(len(self.rows(self.as_user(self.admin_b).get("/api/v1/referrals/?export=csv"))), 1)  # header only
        self.assertEqual(self.as_user(self.nurse_a).get("/api/v1/referrals/?export=csv").status_code, 403)
        self.assertEqual(self.as_user(self.nurse_a).get("/api/v1/referrals/").status_code, 200)  # normal list unaffected
        self.assertIn("results", self.as_user(self.admin_a).get("/api/v1/referrals/").data)

    def test_export_is_audited(self):
        self.as_user(self.admin_a).get("/api/v1/referrals/?export=csv&status=declined")
        log = AuditLog.objects.get(action="exported_csv", entity_type="referral_export")
        self.assertEqual(log.new_value["rows"], 1)
        self.assertEqual(log.responsible_user, self.admin_a)

    def test_analytics_export(self):
        r = self.as_user(self.admin_a).get("/api/v1/analytics/?export=csv")
        self.assertEqual(r.status_code, 200)
        self.assertTrue(r["Content-Type"].startswith("text/csv"))
        rows = self.rows(r)
        self.assertEqual(rows[0], ["section", "metric", "value"])
        table = {(x[0], x[1]): x[2] for x in rows[1:]}
        self.assertEqual(table[("totals", "referrals")], "2")
        self.assertEqual(table[("totals", "declined_decisions")], "1")
        self.assertEqual(table[("rates", "decline_rate")], "1.0")
        self.assertEqual(table[("decline_reasons", "blood_unavailable")], "1")
        self.assertIn(("rates_denominator", "completion_rate"), table)
        self.assertEqual(self.as_user(self.nurse_a).get("/api/v1/analytics/?export=csv").status_code, 403)
        self.assertTrue(AuditLog.objects.filter(entity_type="analytics", action="exported_csv").exists())
