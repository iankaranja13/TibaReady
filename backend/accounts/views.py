from rest_framework import generics
from rest_framework.response import Response
from rest_framework.views import APIView
from rest_framework_simplejwt.serializers import TokenObtainPairSerializer
from rest_framework_simplejwt.views import TokenObtainPairView

from core.permissions import ADMIN_ROLES, COUNTY_ROLES, FACILITY_STAFF_ROLES, IsCountyAdmin, scope_to_county

from .models import User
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
    serializer_class = UserSerializer
    permission_classes = [IsCountyAdmin]
    filterset_fields = ["role", "status", "facility"]
    search_fields = ["full_name", "email"]

    def get_queryset(self):
        qs = User.objects.select_related("county", "facility").order_by("full_name")
        return scope_to_county(qs, self.request.user)
