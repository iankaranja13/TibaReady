from rest_framework import generics
from rest_framework.response import Response
from rest_framework.views import APIView
from rest_framework_simplejwt.serializers import TokenObtainPairSerializer
from rest_framework_simplejwt.views import TokenObtainPairView

from core.permissions import (
    ADMIN_ROLES, COUNTY_ROLES, FACILITY_STAFF_ROLES, IsCountyAdmin, IsCountyUser, scope_to_county,
)

from escalations.services import ASSIGNABLE_ROLES

from .models import AccountStatus, User
from .serializers import UserSerializer


def permissions_for(user):
    """Role-derived capability flags for client UI. The API still enforces everything server-side."""
    return {
        "is_county_user": user.role in COUNTY_ROLES,
        "can_manage_facilities": user.role in ADMIN_ROLES,
        "can_review_applications": user.role in ADMIN_ROLES,
        "can_verify_capabilities": user.role in ADMIN_ROLES,
        "can_update_readiness": user.role in FACILITY_STAFF_ROLES and user.facility_id is not None,
        "can_view_clinical_data": user.role in FACILITY_STAFF_ROLES,
        "can_manage_users": user.role in ADMIN_ROLES,
    }


def user_payload(user):
    return {
        "id": str(user.id), "email": user.email, "full_name": user.full_name, "role": user.role,
        "county": str(user.county_id) if user.county_id else None,
        "facility": str(user.facility_id) if user.facility_id else None,
    }


class LoginSerializer(TokenObtainPairSerializer):
    def validate(self, attrs):
        data = super().validate(attrs)
        data["user"] = user_payload(self.user)
        return data


class LoginView(TokenObtainPairView):
    serializer_class = LoginSerializer
    permission_classes = []
    authentication_classes = []


class MeView(APIView):
    def get(self, request):
        data = UserSerializer(request.user).data
        data["permissions"] = permissions_for(request.user)
        return Response(data)


class UserListView(generics.ListAPIView):
    """Admins list their county's users. Any county user may pass ?assignable=1 to list the active coordinators
    and administrators an escalation can be assigned to (needed to pick an assignee)."""

    serializer_class = UserSerializer
    filterset_fields = ["role", "status", "facility"]
    search_fields = ["full_name", "email"]

    def _assignable(self):
        return self.request.query_params.get("assignable") in ("1", "true")

    def get_permissions(self):
        return [IsCountyUser()] if self._assignable() else [IsCountyAdmin()]

    def get_queryset(self):
        qs = User.objects.select_related("county", "facility").order_by("full_name")
        if self._assignable():
            qs = qs.filter(role__in=ASSIGNABLE_ROLES, status=AccountStatus.ACTIVE)
        return scope_to_county(qs, self.request.user)
