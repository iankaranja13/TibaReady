import django_filters
from django.db.models import Exists, Min, OuterRef, Q
from django.shortcuts import get_object_or_404
from rest_framework import generics, status
from rest_framework.exceptions import PermissionDenied
from rest_framework.response import Response
from rest_framework.views import APIView

from audit.services import log_action
from core.csv_export import csv_response
from core.permissions import COUNTY_ROLES, FACILITY_STAFF_ROLES, IsFacilityStaff, roles_permission

from . import ai, services
from .matching import find_eligible_facilities, parse_capabilities
from escalations.models import Escalation

from .models import Referral, ReferralDecision
from .serializers import (
    DecisionInputSerializer, DraftAIInputSerializer, ReferralBoardSerializer, ReferralCreateSerializer,
    ReferralDecisionSerializer, ReferralDetailSerializer, RerouteInputSerializer, StatusInputSerializer,
)

IsStaffOrCounty = roles_permission(*(FACILITY_STAFF_ROLES | COUNTY_ROLES))


class LowerCharFilter(django_filters.CharFilter):
    def filter(self, qs, value):
        return super().filter(qs, value.lower() if value else value)


class ReferralFilter(django_filters.FilterSet):
    status = LowerCharFilter()
    emergency_category = LowerCharFilter()

    class Meta:
        model = Referral
        fields = ["status", "emergency_category", "referring_facility", "receiving_facility"]


class ReferralListCreateView(generics.ListCreateAPIView):
    filterset_class = ReferralFilter
    search_fields = ["reference", "patient_reference", "referring_facility__name", "receiving_facility__name"]
    ordering_fields = ["submitted_at", "updated_at", "status"]
    ordering = ["-submitted_at"]

    def get_permissions(self):
        return [IsFacilityStaff()] if self.request.method == "POST" else super().get_permissions()

    def get_queryset(self):
        qs = services.visible_referrals(self.request.user)
        if self.request.method != "GET":
            return qs
        ev = lambda t: Min("events__created_at", filter=Q(events__event_type=t))  # noqa: E731
        return qs.annotate(
            first_response_at=Min("decisions__created_at"), accepted_at=ev("accepted"),
            transferred_at=ev("transferred"), arrived_at=ev("arrived"), completed_at=ev("completed"),
            has_open_escalation=Exists(Escalation.objects.filter(
                referral=OuterRef("pk"), status__in=["open", "assigned", "under_coordination"])),
        )

    def get_serializer_class(self):
        return ReferralCreateSerializer if self.request.method == "POST" else ReferralBoardSerializer

    CSV_HEADER = ["referral_id", "patient_reference", "emergency_category", "referring_facility",
                  "receiving_facility", "status", "created_at", "updated_at"]

    def list(self, request, *args, **kwargs):
        if request.query_params.get("export", "").lower() != "csv":
            return super().list(request, *args, **kwargs)
        # Exports leave the system, so they are limited to county roles. Only the pseudonymous patient
        # reference is exported; no patient names or clinical text exist in these columns.
        if request.user.role not in COUNTY_ROLES:
            raise PermissionDenied("Only county roles may export referrals.")
        qs = self.filter_queryset(self.get_queryset())
        rows = [[r.reference, r.patient_reference, r.emergency_category, r.referring_facility.name,
                 r.receiving_facility.name if r.receiving_facility_id else "", r.status, r.created_at, r.updated_at]
                for r in qs]
        log_action(request.user, "referral_export", "referrals", "exported_csv", None,
                   {"rows": len(rows), "filters": {k: v for k, v in request.query_params.items() if k != "export"}})
        return csv_response("referrals", self.CSV_HEADER, rows)

    def create(self, request, *args, **kwargs):
        serializer = ReferralCreateSerializer(data=request.data, context={"request": request})
        serializer.is_valid(raise_exception=True)
        referral = serializer.save()
        return Response(ReferralDetailSerializer(referral, context={"request": request}).data,
                        status=status.HTTP_201_CREATED)


class ReferralDetailView(generics.RetrieveAPIView):
    serializer_class = ReferralDetailSerializer

    def get_queryset(self):
        return services.visible_referrals(self.request.user).prefetch_related(
            "events__responsible_user", "events__facility", "decisions__receiving_facility")


class ReferralActionView(APIView):
    """Shared plumbing for POST actions on a visible referral."""

    serializer_class = None

    def post(self, request, pk):
        referral = get_object_or_404(services.visible_referrals(request.user), pk=pk)
        serializer = self.serializer_class(data=request.data, context={"request": request, "referral": referral})
        serializer.is_valid(raise_exception=True)
        serializer.save()
        referral = services.visible_referrals(request.user).prefetch_related(
            "events__responsible_user", "events__facility", "decisions__receiving_facility").get(pk=pk)
        return Response(ReferralDetailSerializer(referral, context={"request": request}).data)


class ReferralDecisionView(ReferralActionView):
    serializer_class = DecisionInputSerializer


class ReferralStatusView(ReferralActionView):
    serializer_class = StatusInputSerializer


class ReferralRerouteView(ReferralActionView):
    serializer_class = RerouteInputSerializer


class DecisionListView(generics.ListAPIView):
    """Accept/decline decisions across the county's referrals (county roles; no clinical content)."""

    serializer_class = ReferralDecisionSerializer
    permission_classes = [roles_permission(*COUNTY_ROLES)]
    filterset_fields = ["referral", "receiving_facility"]

    def get_queryset(self):
        return ReferralDecision.objects.filter(
            referral__in=services.visible_referrals(self.request.user)
        ).select_related("receiving_facility").order_by("-created_at")


class MatchView(APIView):
    """Deterministic list of eligible receiving facilities in the caller's county."""

    permission_classes = [IsStaffOrCounty]

    def get(self, request):
        from rest_framework.exceptions import ValidationError

        caps, bad = parse_capabilities(request.query_params.get("required_capabilities", ""))
        if bad or not caps:
            raise ValidationError({"required_capabilities": f"Provide valid capability codes. Invalid: {bad}" if bad
                                   else "This parameter is required (comma-separated)."})
        if request.user.county_id is None:
            raise ValidationError("Your account has no county.")
        category = (request.query_params.get("emergency_category") or "").lower() or None
        allow_limited = request.query_params.get("allow_limited", "").lower() in ("1", "true", "yes")
        exclude = [request.user.facility_id] if request.user.facility_id else []
        matches = find_eligible_facilities(request.user.county_id, caps, category, allow_limited, exclude)
        return Response({
            "required_capabilities": caps, "allow_limited": allow_limited,
            "results": [{
                "facility": m["facility"].id, "name": m["facility"].name, "level": m["facility"].level,
                "sub_county": m["facility"].sub_county, "registration_code": m["facility"].registration_code,
                "verified_capabilities": m["verified_capabilities"], "readiness": m["readiness"],
            } for m in matches],
        })


class DraftAIView(APIView):
    """Structures clinician notes with Claude. A draft only: clinicians confirm it, and referrals never require it."""

    permission_classes = [IsFacilityStaff]

    def post(self, request):
        serializer = DraftAIInputSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        try:
            result = ai.structure_notes(serializer.validated_data["raw_notes"], serializer.validated_data["language"])
        except ai.AIUnavailable as e:
            return Response({"detail": str(e), "code": "ai_unavailable",
                             "hint": "You can still submit the referral with your original notes."},
                            status=status.HTTP_503_SERVICE_UNAVAILABLE)
        return Response(result)
