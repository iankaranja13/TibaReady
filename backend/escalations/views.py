from datetime import datetime, time

from django.core.exceptions import ValidationError as DjangoValidationError
from django.shortcuts import get_object_or_404
from django.utils import timezone
from django.utils.dateparse import parse_date
from rest_framework import generics, status
from rest_framework.exceptions import ValidationError
from rest_framework.response import Response
from rest_framework.views import APIView

from audit.services import log_action
from core.csv_export import csv_response
from core.permissions import IsCountyUser, roles_permission, scope_to_county
from referrals import reporting

from .models import Escalation
from .serializers import (
    AssignInputSerializer, CoordinationNoteSerializer, EscalationSerializer, NoteInputSerializer,
    ResolveInputSerializer,
)

CanCoordinate = roles_permission("county_referral_coordinator", "county_health_admin", "system_admin")


def escalation_queryset(user):
    qs = Escalation.objects.select_related("referral__referring_facility", "assigned_coordinator").prefetch_related(
        "notes__coordinator", "referral__decisions__receiving_facility")
    return scope_to_county(qs, user, lookup="referral__referring_facility__county")


class EscalationListView(generics.ListAPIView):
    serializer_class = EscalationSerializer
    permission_classes = [IsCountyUser]
    search_fields = ["referral__reference"]

    def get_queryset(self):
        qs = escalation_queryset(self.request.user)
        s = self.request.query_params.get("status")
        qs = qs.filter(status=s.lower()) if s else qs
        referral = self.request.query_params.get("referral")
        if referral:
            try:
                qs = qs.filter(referral_id=referral)
            except (ValueError, DjangoValidationError):
                return qs.none()
        return qs


class EscalationActionView(APIView):
    permission_classes = [CanCoordinate]
    serializer_class = None
    success_status = status.HTTP_200_OK

    def post(self, request, pk):
        escalation = get_object_or_404(escalation_queryset(request.user), pk=pk)
        serializer = self.serializer_class(data=request.data, context={"request": request, "escalation": escalation})
        serializer.is_valid(raise_exception=True)
        result = serializer.save()
        if hasattr(result, "note"):
            return Response(CoordinationNoteSerializer(result).data, status=status.HTTP_201_CREATED)
        escalation = escalation_queryset(request.user).get(pk=pk)
        return Response(EscalationSerializer(escalation).data)


class EscalationAssignView(EscalationActionView):
    serializer_class = AssignInputSerializer


class EscalationNotesView(EscalationActionView):
    serializer_class = NoteInputSerializer


class EscalationResolveView(EscalationActionView):
    serializer_class = ResolveInputSerializer


class DashboardOverviewView(APIView):
    permission_classes = [IsCountyUser]

    def get(self, request):
        try:
            days = max(1, min(int(request.query_params.get("days", 30)), 365))
        except ValueError:
            raise ValidationError({"days": "Must be an integer."})
        return Response(reporting.overview(request.user, days))


class AnalyticsView(APIView):
    permission_classes = [IsCountyUser]

    def get(self, request):
        def parse(name, end=False):
            raw = request.query_params.get(name)
            if not raw:
                return None
            d = parse_date(raw)
            if d is None:
                raise ValidationError({name: "Use YYYY-MM-DD."})
            return timezone.make_aware(datetime.combine(d, time.max if end else time.min))

        data = reporting.analytics(
            request.user, parse("from"), parse("to", end=True), request.query_params.get("sub_county"),
            request.query_params.get("facility"))
        if request.query_params.get("export", "").lower() != "csv":
            return Response(data)
        log_action(request.user, "analytics", "analytics", "exported_csv", None,
                   {k: v for k, v in request.query_params.items() if k != "export"})
        return csv_response("analytics-summary", ["section", "metric", "value"], reporting.analytics_csv_rows(data))
