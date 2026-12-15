"""End-to-end demo scenarios A-D, run through the public API against data from `load_seed_data`.

Everything is driven by HTTP calls as the demo users; the only direct database writes are the seed itself and
creating the new facility's staff account (there is no user-creation endpoint yet).
"""
from django.core.management import call_command
from django.test import override_settings
from rest_framework.test import APITestCase

from accounts.models import County, User
from escalations.models import Escalation
from facilities.models import Facility

PW = "TibaReady2026!"
API = "/api/v1"


@override_settings(PASSWORD_HASHERS=["django.contrib.auth.hashers.MD5PasswordHasher"])
class DemoScenarioTests(APITestCase):
    @classmethod
    def setUpTestData(cls):
        call_command("load_seed_data", verbosity=0)

    def login(self, email):
        self.client.credentials()
        r = self.client.post(f"{API}/auth/login/", {"email": email, "password": PW})
        self.assertEqual(r.status_code, 200, r.content)
        self.client.credentials(HTTP_AUTHORIZATION=f"Bearer {r.data['access']}")
        return r.data["user"]

    def fid(self, code):
        return str(Facility.objects.get(registration_code=code).id)

    def referral(self, pc, to, resources=("blood_transfusion",)):
        self.login("nurse@kasarani.demo")
        r = self.client.post(f"{API}/referrals/", {
            "patient_reference": pc, "referring_facility": self.fid("SYN-001"), "receiving_facility": self.fid(to),
            "emergency_category": "postpartum_haemorrhage", "required_resources": list(resources),
            "original_notes": "Synthetic suspected PPH", "clinician_confirmed": False}, format="json")
        self.assertEqual(r.status_code, 201, r.content)
        return r.data["id"]

    def decide(self, who, rid, decision, **kw):
        self.login(who)
        return self.client.post(f"{API}/referrals/{rid}/decision/", {"decision": decision, **kw}, format="json")

    def status(self, who, rid, status, **kw):
        self.login(who)
        return self.client.post(f"{API}/referrals/{rid}/status/", {"status": status, **kw}, format="json")

    # ------------------------------------------------------------------ A
    def test_scenario_a_register_verify_approve_facility(self):
        self.login("admin@tibaready.demo")
        county = str(County.objects.get(name="Nairobi").id)
        r = self.client.post(f"{API}/facilities/applications/", {
            "facility": {"name": "Fictional Hope Maternity", "registration_code": "SYN-900", "level": 4,
                         "facility_type": "private", "county": county, "sub_county": "Roysambu",
                         "can_initiate_referrals": True, "can_receive_referrals": True,
                         "can_receive_maternal_emergencies": True,
                         "contacts": [{"contact_role": "superintendent", "full_name": "Demo Super"}],
                         "capabilities": [{"capability": "blood_transfusion"}, {"capability": "operating_theatre"}]},
            "requested_services": ["maternal_emergency"]}, format="json")
        self.assertEqual(r.status_code, 201, r.content)
        app_id, fac_id = r.data["id"], r.data["facility"]["id"]

        # pending verification queue shows it; it is not active or matchable yet
        queue = self.client.get(f"{API}/facilities/applications/?status=SUBMITTED").data["results"]
        self.assertIn("SYN-900", [a["facility"]["registration_code"] for a in queue])
        self.assertEqual(self.client.get(f"{API}/facilities/?admin_status=ACTIVE&level=4").data["count"], 1)  # only Mama Lucy
        early = self.client.post(f"{API}/facilities/applications/{app_id}/decision/", {"decision": "APPROVED"})
        self.assertEqual(early.status_code, 400)  # declared capabilities not yet verified

        detail = self.client.get(f"{API}/facilities/{fac_id}/").data
        self.assertEqual(len(detail["declared_capabilities"]), 2)
        self.assertEqual(detail["verified_capabilities"], [])
        for cap in detail["declared_capabilities"]:
            v = self.client.post(f"{API}/facilities/{fac_id}/capabilities/{cap['id']}/verify/",
                                 {"outcome": "VERIFIED", "notes": "Synthetic inspection"}, format="json")
            self.assertEqual(v.status_code, 201, v.content)
        ok = self.client.post(f"{API}/facilities/applications/{app_id}/decision/", {"decision": "APPROVED"})
        self.assertEqual(ok.status_code, 200, ok.content)

        listing = self.client.get(f"{API}/facilities/?admin_status=ACTIVE").data["results"]
        self.assertIn("SYN-900", [f["registration_code"] for f in listing])
        self.assertEqual(len(self.client.get(f"{API}/facilities/{fac_id}/").data["verified_capabilities"]), 2)

        # becomes matchable only once its own staff publish fresh readiness
        staff = User.objects.create_user("nurse@hope.demo", PW, full_name="Hope Nurse", role="doctor",
                                         county_id=county, facility_id=fac_id)
        match = f"{API}/referrals/match/?required_capabilities=blood_transfusion,operating_theatre"
        self.login("nurse@kasarani.demo")
        self.assertNotIn(fac_id, [str(m["facility"]) for m in self.client.get(match).data["results"]])
        self.login("nurse@hope.demo")
        for res in ("blood_transfusion", "operating_theatre"):
            self.assertEqual(self.client.post(f"{API}/facilities/{fac_id}/readiness/",
                                              {"resource": res, "status": "AVAILABLE"}).status_code, 201)
        self.login("nurse@kasarani.demo")
        self.assertIn(fac_id, [str(m["facility"]) for m in self.client.get(match).data["results"]])
        self.login("admin@tibaready.demo")
        actions = {x["action"] for x in self.client.get(f"{API}/audit-logs/").data["results"]}
        self.assertTrue({"application_submitted", "capability_verified", "application_approved"} <= actions)

    # ------------------------------------------------------------------ B
    def test_scenario_b_decline_then_accept_then_arrival(self):
        rid = self.referral("SYN-P-B1", "SYN-002", ("blood_transfusion", "operating_theatre"))
        self.login("admin@tibaready.demo")
        self.assertEqual(self.client.get(f"{API}/referrals/{rid}/").data["status"], "awaiting_response")
        self.assertNotIn("original_notes", self.client.get(f"{API}/referrals/{rid}/").data)

        r = self.decide("doctor@mamalucy.demo", rid, "DECLINED", reason="Blood unavailable",
                        decline_reason="BLOOD_UNAVAILABLE")
        self.assertEqual(r.status_code, 200, r.content)
        self.login("admin@tibaready.demo")
        detail = self.client.get(f"{API}/referrals/{rid}/").data
        self.assertEqual(detail["status"], "declined")
        self.assertEqual(detail["decisions"][0]["decline_reason"], "blood_unavailable")
        self.assertEqual(detail["decisions"][0]["readiness_snapshot"]["blood_transfusion"], "unknown")  # stale at the time

        self.login("nurse@kasarani.demo")
        match = self.client.get(f"{API}/referrals/match/?required_capabilities=blood_transfusion,operating_theatre")
        self.assertEqual([m["name"] for m in match.data["results"]], ["Pumwani Demo Maternity Hospital"])
        self.assertEqual(self.client.post(f"{API}/referrals/{rid}/reroute/",
                                          {"receiving_facility": self.fid("SYN-003")}, format="json").status_code, 200)
        self.assertEqual(self.decide("doctor@pumwani.demo", rid, "ACCEPTED").data["status"], "accepted")
        self.assertEqual(self.status("nurse@kasarani.demo", rid, "TRANSFERRED").status_code, 200)
        self.assertEqual(self.status("nurse@kasarani.demo", rid, "IN_TRANSIT").status_code, 200)
        self.assertEqual(self.status("coordinator@tibaready.demo", rid, "ARRIVED").status_code, 403)  # no faking
        self.assertEqual(self.status("doctor@pumwani.demo", rid, "ARRIVED").status_code, 200)

        self.login("coordinator@tibaready.demo")
        detail = self.client.get(f"{API}/referrals/{rid}/").data
        self.assertEqual([e["event_type"] for e in detail["events"]],
                         ["created", "submitted", "facility_notified", "declined", "facility_notified", "accepted",
                          "transferred", "in_transit", "arrived"])
        self.assertEqual(detail["status"], "arrived")
        a = self.client.get(f"{API}/analytics/").data
        self.assertGreaterEqual(a["totals"]["accepted_decisions"], 2)  # seed + this run
        self.assertEqual(a["decline_reasons"]["blood_unavailable"], 2)
        self.assertNotEqual(a["totals"]["completed"], a["totals"]["referrals_ever_accepted"])

    # ------------------------------------------------------------------ C
    def test_scenario_c_stale_readiness_then_update(self):
        self.login("coordinator@tibaready.demo")
        rows = {x["facility_name"]: x["resources"] for x in self.client.get(f"{API}/facilities/readiness/").data["results"]}
        cell = rows["Mama Lucy Demo Hospital"]["blood_transfusion"]
        self.assertEqual((cell["status"], cell["effective_status"], cell["is_stale"]), ("available", "unknown", True))

        rid = self.referral("SYN-P-C1", "SYN-002")  # active referral sent to the facility with stale blood data
        self.login("admin@tibaready.demo")
        alerts = self.client.get(f"{API}/dashboard/overview/").data["immediate_attention"]
        self.assertTrue(any(str(a["referral"]) == rid and "unknown/stale" in a["reason"] for a in alerts))
        stale_before = self.client.get(f"{API}/dashboard/overview/").data["readiness"]["facilities_with_stale_or_unknown"]

        self.login("doctor@mamalucy.demo")
        fac = self.fid("SYN-002")
        r = self.client.post(f"{API}/facilities/{fac}/readiness/", {"resource": "blood_transfusion", "status": "LIMITED"})
        self.assertEqual(r.status_code, 201, r.content)
        self.login("coordinator@tibaready.demo")
        rows = {x["facility_name"]: x["resources"] for x in self.client.get(f"{API}/facilities/readiness/").data["results"]}
        cell = rows["Mama Lucy Demo Hospital"]["blood_transfusion"]
        self.assertEqual((cell["effective_status"], cell["is_stale"], cell["updated_by"]),
                         ("limited", False, "Demo Dr Otieno"))
        self.login("admin@tibaready.demo")
        alerts = self.client.get(f"{API}/dashboard/overview/").data["immediate_attention"]
        self.assertFalse(any(str(a["referral"]) == rid and "blood_transfusion" in a["reason"] and "unknown/stale" in a["reason"] for a in alerts))
        self.assertIsNotNone(stale_before)

    # ------------------------------------------------------------------ D
    def test_scenario_d_escalation_assignment_and_resolution(self):
        rid = self.referral("SYN-P-D1", "SYN-002")
        self.decide("doctor@mamalucy.demo", rid, "DECLINED", reason="No blood", decline_reason="blood_unavailable")
        self.login("nurse@kasarani.demo")
        self.client.post(f"{API}/referrals/{rid}/reroute/", {"receiving_facility": self.fid("SYN-003")}, format="json")
        r = self.decide("doctor@pumwani.demo", rid, "DECLINED", reason="Theatre occupied", decline_reason="theatre_unavailable")
        self.assertEqual(r.data["status"], "escalated")

        self.login("coordinator@tibaready.demo")
        queue = self.client.get(f"{API}/escalations/?status=OPEN").data["results"]
        esc = next(e for e in queue if str(e["referral"]) == rid)
        self.assertEqual(esc["reason"], "multiple_declines")
        self.assertEqual(sorted(esc["previously_contacted_facilities"]),
                         ["Mama Lucy Demo Hospital", "Pumwani Demo Maternity Hospital"])
        notes = self.client.get(f"{API}/notifications/").data
        self.assertTrue(any(n["notification_type"] == "multiple_declines" for n in notes["results"]))

        base = f"{API}/escalations/{esc['id']}"
        self.assertEqual(self.client.post(f"{base}/assign/", {}, format="json").data["status"], "assigned")
        self.assertEqual(self.client.post(f"{base}/notes/", {"note": "Phoned Mama Lucy: blood restocked",
                                                              "action_taken": "Phone call"}, format="json").status_code, 201)
        # the resolution only follows a real, authorised facility decision through the normal workflow
        self.login("nurse@kasarani.demo")
        self.assertEqual(self.client.post(f"{API}/referrals/{rid}/reroute/",
                                          {"receiving_facility": self.fid("SYN-002")}, format="json").status_code, 200)
        self.assertEqual(self.decide("doctor@mamalucy.demo", rid, "ACCEPTED").data["status"], "accepted")

        self.login("coordinator@tibaready.demo")
        done = self.client.post(f"{base}/resolve/", {"resolution_category": "FACILITY_CONFIRMED",
                                                     "notes": "Mama Lucy accepted after restock"}, format="json")
        self.assertEqual(done.status_code, 200, done.content)
        self.assertEqual((done.data["status"], done.data["resolution"]), ("resolved", "facility_confirmed"))
        self.login("admin@tibaready.demo")
        actions = [x["action"] for x in self.client.get(f"{API}/audit-logs/?entity_type=escalation").data["results"]]
        for a in ("created", "assigned", "note_added", "resolved"):
            self.assertIn(a, actions)
        self.assertEqual(Escalation.objects.get(pk=esc["id"]).status, "resolved")
