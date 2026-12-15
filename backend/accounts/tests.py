from django.urls import reverse

from accounts.models import AccountStatus
from core.test_utils import ApiTestBase


class AuthTests(ApiTestBase):
    def test_login_refresh_me(self):
        r = self.client.post("/api/v1/auth/login/", {"email": "admin_a@x.ke", "password": self.PASSWORD})
        self.assertEqual(r.status_code, 200, r.content)
        self.assertEqual(r.data["user"]["role"], "county_health_admin")
        self.assertEqual(r.data["user"]["county"], str(self.county_a.id))
        self.assertIn("access", r.data)
        r2 = self.client.post("/api/v1/auth/refresh/", {"refresh": r.data["refresh"]})
        self.assertEqual(r2.status_code, 200)
        self.client.credentials(HTTP_AUTHORIZATION=f"Bearer {r.data['access']}")
        me = self.client.get("/api/v1/auth/me/")
        self.assertEqual(me.status_code, 200)
        self.assertTrue(me.data["permissions"]["can_review_applications"])

    def test_bad_password_and_suspended_user_rejected(self):
        self.assertEqual(self.client.post("/api/v1/auth/login/", {"email": "admin_a@x.ke", "password": "nope"}).status_code, 401)
        self.admin_a.status = AccountStatus.SUSPENDED
        self.admin_a.save()
        self.assertEqual(self.client.post("/api/v1/auth/login/", {"email": "admin_a@x.ke", "password": self.PASSWORD}).status_code, 401)

    def test_endpoints_require_authentication(self):
        self.assertEqual(self.client.get("/api/v1/auth/me/").status_code, 401)
        self.assertEqual(self.client.get("/api/v1/facilities/").status_code, 401)

    def test_nurse_permissions_flags(self):
        me = self.as_user(self.nurse_a).get("/api/v1/auth/me/")
        self.assertTrue(me.data["permissions"]["can_update_readiness"])
        self.assertFalse(me.data["permissions"]["can_manage_users"])

    def test_user_list_is_admin_only_and_county_scoped(self):
        r = self.as_user(self.admin_a).get("/api/v1/users/")
        emails = {u["email"] for u in r.data["results"]}
        self.assertIn("coord_a@x.ke", emails)
        self.assertNotIn("admin_b@x.ke", emails)
        self.assertEqual(self.as_user(self.coord_a).get("/api/v1/users/").status_code, 403)
        self.assertEqual(self.as_user(self.nurse_a).get("/api/v1/users/").status_code, 403)
