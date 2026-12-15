from rest_framework import serializers

from .models import Notification


class NotificationSerializer(serializers.ModelSerializer):
    class Meta:
        model = Notification
        fields = ["id", "notification_type", "description", "severity", "referral", "facility", "is_read", "created_at"]
        read_only_fields = ["id", "notification_type", "description", "severity", "referral", "facility", "created_at"]
