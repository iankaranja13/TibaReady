from rest_framework import serializers

from accounts.models import User
from facilities.serializers import CaseInsensitiveChoiceField

from . import services
from .models import CoordinationNote, Escalation, Resolution


class CoordinationNoteSerializer(serializers.ModelSerializer):
    coordinator_name = serializers.CharField(source="coordinator.full_name", read_only=True)

    class Meta:
        model = CoordinationNote
        fields = ["id", "referral", "escalation", "coordinator", "coordinator_name", "note", "action_taken",
                  "created_at"]
        read_only_fields = fields


class EscalationSerializer(serializers.ModelSerializer):
    referral_reference = serializers.CharField(source="referral.reference", read_only=True)
    emergency_category = serializers.CharField(source="referral.emergency_category", read_only=True)
    referring_facility_name = serializers.CharField(source="referral.referring_facility.name", read_only=True)
    coordinator_name = serializers.CharField(source="assigned_coordinator.full_name", read_only=True)
    raised_by_role = serializers.CharField(source="raised_by.role", read_only=True, default=None)
    previously_contacted_facilities = serializers.SerializerMethodField()
    notes = CoordinationNoteSerializer(many=True, read_only=True)

    class Meta:
        model = Escalation
        fields = [
            "id", "referral", "referral_reference", "emergency_category", "referring_facility_name",
            "previously_contacted_facilities", "reason", "reason_notes", "raised_by", "raised_by_role", "assigned_coordinator",
            "coordinator_name", "status", "resolution", "resolution_notes", "resolved_at", "created_at", "notes",
        ]
        read_only_fields = fields

    def get_previously_contacted_facilities(self, obj):
        return sorted({d.receiving_facility.name for d in obj.referral.decisions.all()})


class AssignInputSerializer(serializers.Serializer):
    coordinator = serializers.PrimaryKeyRelatedField(queryset=User.objects.all(), required=False)

    def save(self, **kwargs):
        return services.assign_escalation(self.context["request"].user, self.context["escalation"],
                                          self.validated_data.get("coordinator"))


class NoteInputSerializer(serializers.Serializer):
    note = serializers.CharField()
    action_taken = serializers.CharField(required=False, allow_blank=True, max_length=200)

    def save(self, **kwargs):
        return services.add_note(self.context["request"].user, self.context["escalation"],
                                 self.validated_data["note"], self.validated_data.get("action_taken", ""))


class ResolveInputSerializer(serializers.Serializer):
    resolution_category = CaseInsensitiveChoiceField(choices=Resolution.choices)
    notes = serializers.CharField(allow_blank=True)

    def save(self, **kwargs):
        return services.resolve_escalation(self.context["request"].user, self.context["escalation"],
                                           self.validated_data["resolution_category"], self.validated_data["notes"])
