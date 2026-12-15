from rest_framework import serializers

from .models import AuditLog


class AuditLogSerializer(serializers.ModelSerializer):
    responsible_user_name = serializers.CharField(source="responsible_user.full_name", read_only=True)

    class Meta:
        model = AuditLog
        fields = ["id", "entity_type", "entity_id", "action", "previous_value", "new_value",
                  "responsible_user", "responsible_user_name", "created_at"]
        read_only_fields = fields
