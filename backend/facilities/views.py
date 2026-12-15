import django_filters
from django.db.models import Q
from django.shortcuts import get_object_or_404
from rest_framework import generics, status
from rest_framework.response import Response
from rest_framework.views import APIView

from core.permissions import (
    FACILITY_STAFF_ROLES, InUserCounty, IsCountyAdmin, IsCountyUser, IsFacilityStaff, scope_to_county,
)

from . import services
from .models import (
    AdminStatus, ApplicationStatus, Facility, FacilityApplication, FacilityCapability, FacilityReadinessHistory,
)
from .serializers import (
    ApplicationReviewSerializer, ApplicationSubmitSerializer, CapabilityVerifySerializer,
    FacilityApplicationSerializer, FacilityDetailSerializer, FacilityListSerializer, FacilityReadinessHistorySerializer,
    FacilityReadinessSerializer,
    FacilityUpdateSerializer, FacilityVerificationSerializer, ReadinessUpdateSerializer,
)


class LowerChoiceFilter(django_filters.CharFilter):
    """Contract filters use UPPERCASE values; stored values are lowercase."""

    def filter(self, qs, value):
        return super().filter(qs, value.lower() if value else value)


class FacilityFilter(django_filters.FilterSet):
    admin_status = LowerChoiceFilter(field_name="admin_status")
    sub_county = django_filters.CharFilter(field_name="sub_county", lookup_expr="iexact")
    level = django_filters.NumberFilter()
    can_receive = django_filters.BooleanFilter(field_name="can_receive_referrals")

    class Meta:
        model = Facility
        fields = ["admin_status", "sub_county", "level", "can_receive"]


def facility_queryset(user):
    qs = Facility.objects.select_related("county")
    qs = scope_to_county(qs, user)
    if user.role in FACILITY_STAFF_ROLES:
        # Facility staff only see active facilities plus their own record.
        qs = qs.filter(Q(admin_status=AdminStatus.ACTIVE) | Q(id=user.facility_id))
    return qs


class FacilityListView(generics.ListAPIView):
    serializer_class = FacilityListSerializer
    filterset_class = FacilityFilter
    search_fields = ["name", "registration_code"]
    ordering_fields = ["name", "level", "created_at"]

    def _full(self):
        return self.request.query_params.get("expand") == "full"

    def get_queryset(self):
        qs = facility_queryset(self.request.user)
        if self._full():
            qs = qs.prefetch_related("contacts", "capabilities__verified_by", "readiness__updated_by")
        return qs

    def get_serializer_class(self):
        # ?expand=full returns the same payload as the detail endpoint, avoiding one request per facility.
        return FacilityDetailSerializer if self._full() else FacilityListSerializer


class FacilityDetailView(generics.RetrieveUpdateAPIView):
    http_method_names = ["get", "patch", "head", "options"]
    county_lookup = "county"

    def get_permissions(self):
        perms = [IsCountyAdmin()] if self.request.method == "PATCH" else []
        return [*super().get_permissions(), *perms, InUserCounty()]

    def get_queryset(self):
        return facility_queryset(self.request.user).prefetch_related(
            "contacts", "capabilities__verified_by", "readiness__updated_by"
        )

    def get_serializer_class(self):
        return FacilityUpdateSerializer if self.request.method == "PATCH" else FacilityDetailSerializer

    def update(self, request, *args, **kwargs):
        facility = self.get_object()
        serializer = FacilityUpdateSerializer(facility, data=request.data, partial=True, context={"request": request})
        serializer.is_valid(raise_exception=True)
        serializer.save()
        facility = self.get_queryset().get(pk=facility.pk)
        return Response(FacilityDetailSerializer(facility, context={"request": request}).data)


class ApplicationQuerysetMixin:
    permission_classes = [IsCountyAdmin]
    county_lookup = "facility__county"

    def get_queryset(self):
        qs = FacilityApplication.objects.select_related("facility__county").prefetch_related(
            "facility__contacts", "facility__capabilities", "history__administrator"
        )
        return scope_to_county(qs, self.request.user, lookup="facility__county")


class ApplicationListCreateView(ApplicationQuerysetMixin, generics.ListCreateAPIView):
    search_fields = ["reference", "facility__name"]

    def get_serializer_class(self):
        return ApplicationSubmitSerializer if self.request.method == "POST" else FacilityApplicationSerializer

    def get_queryset(self):
        qs = super().get_queryset()
        s = self.request.query_params.get("status")
        return qs.filter(status=s.lower()) if s else qs

    def create(self, request, *args, **kwargs):
        serializer = ApplicationSubmitSerializer(data=request.data, context={"request": request})
        serializer.is_valid(raise_exception=True)
        application = serializer.save()
        return Response(FacilityApplicationSerializer(application, context={"request": request}).data,
                        status=status.HTTP_201_CREATED)


class ApplicationDecisionView(ApplicationQuerysetMixin, APIView):
    def post(self, request, pk):
        application = get_object_or_404(self.get_queryset(), pk=pk)
        serializer = ApplicationReviewSerializer(data=request.data, context={"request": request, "application": application})
        serializer.is_valid(raise_exception=True)
        serializer.save()
        application.refresh_from_db()
        return Response(FacilityApplicationSerializer(application, context={"request": request}).data)


class CapabilityVerifyView(APIView):
    permission_classes = [IsCountyAdmin]

    def post(self, request, pk, cap_id):
        facility = get_object_or_404(scope_to_county(Facility.objects.all(), request.user), pk=pk)
        capability = get_object_or_404(FacilityCapability, pk=cap_id, facility=facility)
        serializer = CapabilityVerifySerializer(data=request.data, context={"request": request, "capability": capability})
        serializer.is_valid(raise_exception=True)
        verification = serializer.save()
        return Response(FacilityVerificationSerializer(verification).data, status=status.HTTP_201_CREATED)


class ReadinessMatrixView(APIView):
    """County-wide matrix. Stale or missing values are returned as UNKNOWN."""

    permission_classes = [IsCountyUser]

    def get(self, request):
        facilities = scope_to_county(Facility.objects.filter(admin_status=AdminStatus.ACTIVE), request.user)
        facilities = facilities.select_related("county").prefetch_related("readiness__updated_by")
        sub_county = request.query_params.get("sub_county")
        if sub_county:
            facilities = facilities.filter(sub_county__iexact=sub_county)
        return Response({"results": services.readiness_matrix(facilities)})


class ReadinessHistoryView(generics.ListAPIView):
    """Append-only readiness history for the county's facilities (newest first). Filters: facility, resource, from."""

    serializer_class = FacilityReadinessHistorySerializer
    permission_classes = [IsCountyUser]

    def get_queryset(self):
        qs = scope_to_county(FacilityReadinessHistory.objects.select_related("updated_by"), self.request.user,
                             lookup="facility__county")
        p = self.request.query_params
        if p.get("facility"):
            qs = qs.filter(facility_id=p["facility"])
        if p.get("resource"):
            qs = qs.filter(resource=p["resource"].lower())
        if p.get("from"):
            qs = qs.filter(recorded_at__gte=p["from"])
        return qs.order_by("-recorded_at")


class FacilityReadinessUpdateView(APIView):
    permission_classes = [IsFacilityStaff]

    def post(self, request, pk):
        facility = get_object_or_404(facility_queryset(request.user), pk=pk)
        serializer = ReadinessUpdateSerializer(data=request.data, context={"request": request, "facility": facility})
        serializer.is_valid(raise_exception=True)
        row = serializer.save()
        return Response(FacilityReadinessSerializer(row).data, status=status.HTTP_201_CREATED)
