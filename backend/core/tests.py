from io import StringIO

from django.core.management import call_command
from django.test import TestCase, override_settings

from accounts.models import County, User
from facilities.models import Facility, FacilityReadiness
from referrals.models import Referral


@override_settings(PASSWORD_HASHERS=["django.contrib.auth.hashers.MD5PasswordHasher"])  # speed only
class SeedLoaderTests(TestCase):
    def load(self, *args):
        out = StringIO()
        call_command("load_seed_data", *args, stdout=out)
        return out.getvalue()

    def test_builtin_seed_is_idempotent(self):
        self.load()
        counts = (County.objects.count(), Facility.objects.count(), User.objects.count(), Referral.objects.count(),
                  FacilityReadiness.objects.count())
        self.load()
        self.assertEqual(counts, (County.objects.count(), Facility.objects.count(), User.objects.count(),
                                  Referral.objects.count(), FacilityReadiness.objects.count()))
        self.assertGreater(counts[1], 3)

    def test_demo_login_works_and_stale_readiness_seeded(self):
        self.load()
        self.assertTrue(User.objects.get(email="admin@tibaready.demo").check_password("TibaReady2026!"))
        row = FacilityReadiness.objects.get(facility__registration_code="SYN-002", resource="blood_transfusion")
        self.assertEqual(row.status, "available")
        self.assertEqual(row.effective_status, "unknown")  # seeded 30h ago, county window is 12h

    def test_existing_password_not_reset(self):
        self.load()
        u = User.objects.get(email="admin@tibaready.demo")
        u.set_password("changed-password-1")
        u.save()
        self.load()
        self.assertTrue(User.objects.get(email="admin@tibaready.demo").check_password("changed-password-1"))

    def test_custom_json_file(self):
        import json, tempfile
        data = {"counties": [{"name": "Test"}], "users": [{"email": "a@t.ke", "full_name": "A", "role": "county_health_admin", "county": "Test"}]}
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as f:
            json.dump(data, f)
        self.load(f.name)
        self.assertTrue(County.objects.filter(name="Test").exists())
        self.assertFalse(Facility.objects.exists())


class CorsAndHostTests(TestCase):
    URL = "/api/v1/auth/login/"

    def preflight(self, origin):
        return self.client.options(self.URL, HTTP_ORIGIN=origin, HTTP_ACCESS_CONTROL_REQUEST_METHOD="POST",
                                   HTTP_ACCESS_CONTROL_REQUEST_HEADERS="authorization,content-type")

    def test_react_dev_server_is_allowed(self):
        r = self.preflight("http://localhost:5173")
        self.assertEqual(r["Access-Control-Allow-Origin"], "http://localhost:5173")
        self.assertIn("authorization", r["Access-Control-Allow-Headers"].lower())

    def test_unknown_origin_is_not_allowed(self):
        self.assertNotIn("Access-Control-Allow-Origin", self.preflight("http://evil.example"))

    def test_android_emulator_host_alias_is_accepted(self):
        from django.conf import settings
        self.assertIn("10.0.2.2", settings.ALLOWED_HOSTS)
        # Native Android sends no Origin header; only the Host check applies. 401 (not 400 DisallowedHost) proves it.
        r = self.client.post(self.URL, {"email": "x@y.ke", "password": "nope"}, HTTP_HOST="10.0.2.2:8000")
        self.assertEqual(r.status_code, 401)

    def test_unlisted_host_is_rejected(self):
        self.assertEqual(self.client.get(self.URL, HTTP_HOST="evil.example").status_code, 400)

    def test_cors_package_installed_and_configured(self):
        from django.conf import settings
        self.assertIn("corsheaders", settings.INSTALLED_APPS)
        self.assertEqual(settings.MIDDLEWARE[0], "corsheaders.middleware.CorsMiddleware")
        self.assertIn("http://localhost:5173", settings.CORS_ALLOWED_ORIGINS)
        self.assertFalse(getattr(settings, "CORS_ALLOW_ALL_ORIGINS", False))


class ConfigTests(TestCase):
    def test_ai_configuration(self):
        from pathlib import Path

        from django.conf import settings
        root = Path(settings.BASE_DIR)
        self.assertRegex((root / "requirements.txt").read_text(), r"(?m)^anthropic==")
        self.assertIn("ANTHROPIC_API_KEY=", (root / ".env.example").read_text())
        self.assertTrue(hasattr(settings, "ANTHROPIC_API_KEY"))
        self.assertIn(settings.ANTHROPIC_MODEL, ("claude-sonnet-5-5", "claude-haiku-5-5"))
