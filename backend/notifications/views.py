from django.shortcuts import get_object_or_404
from rest_framework import generics
from rest_framework.response import Response
from rest_framework.views import APIView

from .models import Notification
from .serializers import NotificationSerializer


class NotificationListView(generics.ListAPIView):
    """A user only ever sees their own notifications."""

    serializer_class = NotificationSerializer
    filterset_fields = ["is_read", "severity", "notification_type"]

    def get_queryset(self):
        return Notification.objects.filter(recipient=self.request.user)

    def list(self, request, *args, **kwargs):
        response = super().list(request, *args, **kwargs)
        response.data["unread_count"] = self.get_queryset().filter(is_read=False).count()
        return response


class NotificationReadView(APIView):
    def post(self, request, pk):
        n = get_object_or_404(Notification.objects.filter(recipient=request.user), pk=pk)
        n.is_read = True
        n.save(update_fields=["is_read", "updated_at"])
        return Response(NotificationSerializer(n).data)
