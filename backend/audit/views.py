from rest_framework import generics

from core.permissions import IsCountyAdmin

from .models import AuditLog
from .serializers import AuditLogSerializer


class AuditLogListView(generics.ListAPIView):
    """Read-only. Limited to entries by users of the caller's county (system admin without county: all)."""

    serializer_class = AuditLogSerializer
    permission_classes = [IsCountyAdmin]
    filterset_fields = ["entity_type", "entity_id", "action", "responsible_user"]
    search_fields = ["entity_id", "action"]

    def get_queryset(self):
        u = self.request.user
        qs = AuditLog.objects.select_related("responsible_user")
        if u.role == "system_admin" and u.county_id is None:
            return qs
        return qs.filter(county_id=u.county_id) if u.county_id else qs.none()
