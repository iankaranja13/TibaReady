"""Idempotent loader for SYNTHETIC demo data: python manage.py load_seed_data [path.json]

Safe to re-run: records are matched by natural keys (county name, registration code, email, referral
reference). Existing passwords are never reset. Never run against production data.
"""
import json
from datetime import timedelta
from decimal import Decimal
from pathlib import Path

from django.conf import settings
from django.core.management.base import BaseCommand, CommandError
from django.db import transaction
from django.utils import timezone

from accounts.models import County, User
from core.seed_defaults import DEFAULT_SEED
from facilities.models import (
    ApplicationDecision, Facility, FacilityApplication, FacilityCapability, FacilityContact, FacilityReadiness,
    FacilityReadinessHistory, FacilityVerification, VerificationStatus,
)
from referrals.models import Referral, ReferralDecision, ReferralEvent

DEFAULT_PASSWORD = "TibaReady2026!"


class Command(BaseCommand):
    help = "Load synthetic demo data (counties, facilities, readiness, users, referrals). Idempotent."

    def add_arguments(self, parser):
        parser.add_argument("path", nargs="?", help="JSON file (default: backend/seed_data.json, else built-in set)")
        parser.add_argument("--password", default=DEFAULT_PASSWORD, help="Password for newly created demo users")

    def handle(self, *args, **opts):
        if opts["path"]:
            path = Path(opts["path"])
            if not path.exists():
                raise CommandError(f"Seed file not found: {path}")
            data, source = json.loads(path.read_text()), str(path)
        elif (default := Path(settings.BASE_DIR) / "seed_data.json").exists():
            data, source = json.loads(default.read_text()), str(default)
        else:
            data, source = DEFAULT_SEED, "built-in dataset"
        self.password = opts["password"]
        self.stdout.write(f"Loading synthetic seed data from {source}")
        with transaction.atomic():
            self.counties = {c["name"]: self.county(c) for c in data.get("counties", [])}
            self.users = {}
            for u in data.get("users", []):
                if not u.get("facility"):
                    self.user(u)
            self.facilities = {f["registration_code"]: self.facility(f) for f in data.get("facilities", [])}
            for u in data.get("users", []):
                if u.get("facility"):
                    self.user(u)
            for f in data.get("facilities", []):
                self.facility_children(f)
            for r in data.get("referrals", []):
                self.referral(r)
        self.stdout.write(self.style.SUCCESS(
            f"Done: {len(self.counties)} counties, {len(self.facilities)} facilities, {len(self.users)} users. "
            f"Demo password for new users: {self.password}"))

    def county(self, c):
        obj, _ = County.objects.update_or_create(name=c["name"], defaults={
            k: c[k] for k in ("code", "readiness_freshness_hours") if k in c})
        return obj

    def user(self, u):
        defaults = {"full_name": u["full_name"], "role": u["role"], "designation": u.get("designation", ""),
                    "county": self.counties.get(u.get("county")),
                    "facility": self.facilities.get(u.get("facility")) if u.get("facility") else None}
        obj, created = User.objects.get_or_create(email=u["email"], defaults=defaults)
        if created:
            obj.set_password(self.password)
            obj.save()
        else:
            for k, v in defaults.items():
                setattr(obj, k, v)
            obj.save()
        self.users[u["email"]] = obj
        return obj

    def facility(self, f):
        fields = {k: f[k] for k in ("name", "level", "facility_type", "sub_county", "ward", "admin_status",
                                    "can_initiate_referrals", "can_receive_referrals",
                                    "can_receive_maternal_emergencies", "accepted_emergency_categories") if k in f}
        for k in ("latitude", "longitude"):
            if f.get(k) is not None:
                fields[k] = Decimal(str(f[k]))
        obj, _ = Facility.objects.update_or_create(
            registration_code=f["registration_code"], defaults={**fields, "county": self.counties[f["county"]]})
        return obj

    def verifier(self):
        return next((u for u in self.users.values() if u.role in ("county_health_admin", "system_admin")), None)

    def facility_children(self, f):
        fac = self.facilities[f["registration_code"]]
        now = timezone.now()
        for c in f.get("contacts", []):
            FacilityContact.objects.get_or_create(facility=fac, contact_role=c["contact_role"],
                                                  full_name=c["full_name"], defaults={"phone": c.get("phone", "")})
        for c in f.get("capabilities", []):
            cap, created = FacilityCapability.objects.get_or_create(facility=fac, capability=c["capability"])
            if c.get("verified") and cap.verification_status != VerificationStatus.VERIFIED:
                v = self.verifier()
                cap.verification_status, cap.verified_at, cap.verified_by = VerificationStatus.VERIFIED, now, v
                cap.save()
                if v:
                    FacilityVerification.objects.create(facility=fac, capability=cap.capability,
                                                        verification_type="capability", outcome="verified",
                                                        verified_by=v, notes="Synthetic seed verification")
        for r in f.get("readiness", []):
            when = now - timedelta(hours=r["hours_ago_updated"])
            by = self.users.get(r.get("updated_by"))
            FacilityReadiness.objects.update_or_create(
                facility=fac, resource=r["resource"],
                defaults={"status": r["status"], "last_updated": when, "updated_by": by})
            if not FacilityReadinessHistory.objects.filter(facility=fac, resource=r["resource"]).exists():
                FacilityReadinessHistory.objects.create(facility=fac, resource=r["resource"], status=r["status"],
                                                        updated_by=by, recorded_at=when)
        a = f.get("application")
        if a and not FacilityApplication.objects.filter(facility=fac).exists():
            app = FacilityApplication(facility=fac, reference=a["reference"], status=a.get("status", "submitted"),
                                      requested_services=a.get("requested_services", []), submitted_at=now)
            app.save()
            ApplicationDecision.objects.create(application=app, administrator=self.verifier(), decision="submit",
                                               previous_status="draft", new_status=app.status)

    def referral(self, r):
        if Referral.objects.filter(reference=r["reference"]).exists():
            return
        creator = self.users[r["created_by"]]
        when = timezone.now() - timedelta(hours=r.get("hours_ago", 1))
        ref = Referral(
            reference=r["reference"], patient_reference=r["patient_reference"], created_by=creator,
            emergency_category=r["emergency_category"], status=r["status"], submitted_at=when,
            referring_facility=self.facilities[r["referring_facility"]],
            receiving_facility=self.facilities.get(r.get("receiving_facility")),
            required_resources=r.get("required_resources", []),
            presenting_complaint=r.get("presenting_complaint", ""),
        )
        ref.save()
        ReferralEvent.objects.create(referral=ref, event_type="created", responsible_user=creator, facility=ref.referring_facility)
        ReferralEvent.objects.create(referral=ref, event_type="submitted", responsible_user=creator, facility=ref.referring_facility)
        if ref.receiving_facility:
            ReferralEvent.objects.create(referral=ref, event_type="facility_notified", facility=ref.receiving_facility)
        for d in r.get("decisions", []):
            by, fac = self.users[d["by"]], self.facilities[d["facility"]]
            ReferralDecision.objects.create(
                referral=ref, receiving_facility=fac, decision=d["decision"], decline_reason=d.get("decline_reason", ""),
                reason_notes=d.get("reason", ""), responsible_user=by)
            ReferralEvent.objects.create(referral=ref, event_type=d["decision"], responsible_user=by, facility=fac,
                                         notes=d.get("reason", ""))
        # Backdate the immutable timestamps so seeded timelines read naturally (seed data only).
        Referral.objects.filter(pk=ref.pk).update(created_at=when)
