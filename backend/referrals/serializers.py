from rest_framework import serializers

from escalations.models import EscalationReason
from facilities.models import Capability, Facility
from facilities.serializers import CaseInsensitiveChoiceField

from . import services
from .models import DeclineReason, Decision, EmergencyCategory, Referral, ReferralDecision, ReferralEvent, ReferralStatus

# Clinical content is returned only to clinical roles at the referral's facilities; county roles never see it.
CLINICAL_FIELDS = [
    "presenting_complaint", "relevant_history", "original_notes", "clinical_observations",
    "interventions_documented", "ai_structured_notes", "clinician_confirmed",
]
CLINICAL_ROLES = {
    "nurse", "clinical_officer", "doctor", "on_call_obstetrician", "maternity_in_charge",
    "facility_referral_coordinator",
}


class ReferralEventSerializer(serializers.ModelSerializer):
    responsible_user_name = serializers.CharField(source="responsible_user.full_name", read_only=True)
    facility_name = serializers.CharField(source="facility.name", read_only=True)

    class Meta:
        model = ReferralEvent
        fields = ["id", "event_type", "responsible_user", "responsible_user_name", "facility", "facility_name",
                  "notes", "created_at"]
        read_only_fields = fields


class ReferralDecisionSerializer(serializers.ModelSerializer):
    receiving_facility_name = serializers.CharField(source="receiving_facility.name", read_only=True)
    responsible_user_name = serializers.CharField(source="responsible_user.full_name", read_only=True)

    class Meta:
        model = ReferralDecision
        fields = ["id", "referral", "receiving_facility", "receiving_facility_name", "decision", "decline_reason",
                  "reason_notes", "responsible_user", "responsible_user_name", "readiness_snapshot", "created_at"]
        read_only_fields = fields


class ReferralListSerializer(serializers.ModelSerializer):
    """County-wide table: patient reference only, no clinical content."""

    referring_facility_name = serializers.CharField(source="referring_facility.name", read_only=True)
    receiving_facility_name = serializers.CharField(source="receiving_facility.name", read_only=True)
    coordinator_name = serializers.CharField(source="assigned_coordinator.full_name", read_only=True)
    is_escalated = serializers.SerializerMethodField()

    class Meta:
        model = Referral
        fields = [
            "id", "reference", "patient_reference", "emergency_category", "referring_facility",
            "referring_facility_name", "receiving_facility", "receiving_facility_name", "status",
            "submitted_at", "updated_at", "assigned_coordinator", "coordinator_name", "is_escalated",
        ]
        read_only_fields = fields

    def get_is_escalated(self, obj):
        if hasattr(obj, "has_open_escalation"):  # annotated by the list view; avoids a query per row
            return obj.status == ReferralStatus.ESCALATED or obj.has_open_escalation
        return obj.status == ReferralStatus.ESCALATED or obj.escalations.exclude(
            status__in=["resolved", "closed"]).exists()


class ReferralBoardSerializer(ReferralListSerializer):
    """List payload for the county board: adds lifecycle timestamps (from recorded events/decisions) and the
    capability codes the referral requires. Still no clinical content."""

    first_response_at = serializers.DateTimeField(read_only=True, default=None)
    accepted_at = serializers.DateTimeField(read_only=True, default=None)
    transferred_at = serializers.DateTimeField(read_only=True, default=None)
    arrived_at = serializers.DateTimeField(read_only=True, default=None)
    completed_at = serializers.DateTimeField(read_only=True, default=None)

    class Meta(ReferralListSerializer.Meta):
        fields = ReferralListSerializer.Meta.fields + [
            "required_resources", "created_by", "created_at", "first_response_at", "accepted_at",
            "transferred_at", "arrived_at", "completed_at",
        ]
        read_only_fields = fields


class ReferralDetailSerializer(ReferralListSerializer):
    events = ReferralEventSerializer(many=True, read_only=True)
    decisions = ReferralDecisionSerializer(many=True, read_only=True)
    original_notes = serializers.CharField(source="original_clinical_notes", read_only=True)
    clinician_confirmed = serializers.SerializerMethodField()

    class Meta(ReferralListSerializer.Meta):
        fields = ReferralListSerializer.Meta.fields + [
            "required_resources", "created_by", "presenting_complaint", "relevant_history", "original_notes",
            "clinical_observations", "interventions_documented", "ai_structured_notes", "clinician_confirmed",
            "events", "decisions",
        ]
        read_only_fields = fields

    def get_clinician_confirmed(self, obj):
        return obj.ai_notes_confirmed_at is not None

    def to_representation(self, instance):
        data = super().to_representation(instance)
        if self.context["request"].user.role not in CLINICAL_ROLES:
            for field in CLINICAL_FIELDS:
                data.pop(field, None)
        return data


class ReferralCreateSerializer(serializers.ModelSerializer):
    original_notes = serializers.CharField(source="original_clinical_notes", required=False, allow_blank=True)
    clinician_confirmed = serializers.BooleanField(required=False, default=False)
    emergency_category = CaseInsensitiveChoiceField(choices=EmergencyCategory.choices)
    required_resources = serializers.ListField(
        child=serializers.ChoiceField(choices=Capability.choices), required=False, default=list)
    receiving_facility = serializers.PrimaryKeyRelatedField(queryset=Facility.objects.all(), required=False,
                                                            allow_null=True)

    class Meta:
        model = Referral
        fields = [
            "id", "reference", "status", "patient_reference", "referring_facility", "receiving_facility",
            "emergency_category", "presenting_complaint", "relevant_history", "original_notes",
            "clinical_observations", "interventions_documented", "required_resources", "ai_structured_notes",
            "clinician_confirmed",
        ]
        read_only_fields = ["id", "reference", "status"]

    def create(self, validated_data):
        if validated_data.get("receiving_facility") is None:
            validated_data.pop("receiving_facility", None)
        return services.create_referral(self.context["request"].user, validated_data)


class DecisionInputSerializer(serializers.Serializer):
    decision = CaseInsensitiveChoiceField(choices=[Decision.ACCEPTED.value, Decision.DECLINED.value])
    reason = serializers.CharField(required=False, allow_blank=True)
    decline_reason = CaseInsensitiveChoiceField(choices=DeclineReason.choices, required=False)

    def save(self, **kwargs):
        d = self.validated_data
        return services.record_decision(self.context["request"].user, self.context["referral"], d["decision"],
                                        d.get("reason", ""), d.get("decline_reason", ""))


class StatusInputSerializer(serializers.Serializer):
    status = CaseInsensitiveChoiceField(choices=[s.value for s in ReferralStatus])
    notes = serializers.CharField(required=False, allow_blank=True)
    escalation_reason = CaseInsensitiveChoiceField(choices=EscalationReason.choices, required=False,
                                                   default=EscalationReason.OTHER)

    def save(self, **kwargs):
        d = self.validated_data
        return services.change_status(self.context["request"].user, self.context["referral"], d["status"],
                                      d.get("notes", ""), d["escalation_reason"])


class RerouteInputSerializer(serializers.Serializer):
    receiving_facility = serializers.PrimaryKeyRelatedField(queryset=Facility.objects.all())

    def save(self, **kwargs):
        return services.reroute_referral(self.context["request"].user, self.context["referral"],
                                         self.validated_data["receiving_facility"])


class DraftAIInputSerializer(serializers.Serializer):
    raw_notes = serializers.CharField(max_length=10000)
    language = CaseInsensitiveChoiceField(choices=["en", "sw"], default="en")
