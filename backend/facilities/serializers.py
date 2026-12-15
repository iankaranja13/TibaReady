from django.db import transaction
from rest_framework import serializers

from . import services
from .models import (
    AdminStatus, ApplicationDecision, ApplicationStatus, Facility, FacilityApplication, FacilityCapability,
    FacilityContact, FacilityReadiness, FacilityReadinessHistory, FacilityVerification, ReadinessStatus,
    Resource, VerificationStatus,
)


class FacilityContactSerializer(serializers.ModelSerializer):
    class Meta:
        model = FacilityContact
        fields = ["id", "contact_role", "full_name", "phone", "email", "is_active"]
        read_only_fields = ["id"]


class FacilityCapabilitySerializer(serializers.ModelSerializer):
    verified_by_name = serializers.CharField(source="verified_by.full_name", read_only=True)

    class Meta:
        model = FacilityCapability
        fields = [
            "id", "capability", "declared", "verification_status", "verified_at", "verified_by",
            "verified_by_name", "notes",
        ]
        # Verification fields change only through FacilityVerificationSerializer (audited).
        read_only_fields = ["id", "verification_status", "verified_at", "verified_by"]


class FacilityListSerializer(serializers.ModelSerializer):
    county_name = serializers.CharField(source="county.name", read_only=True)

    class Meta:
        model = Facility
        fields = [
            "id", "name", "registration_code", "level", "facility_type", "county", "county_name",
            "sub_county", "ward", "admin_status", "can_receive_referrals",
        ]
        read_only_fields = fields


class FacilitySerializer(serializers.ModelSerializer):
    contacts = FacilityContactSerializer(many=True, required=False)
    capabilities = FacilityCapabilitySerializer(many=True, required=False)
    admin_status = serializers.CharField(read_only=True)  # changed only via approve/suspend actions

    class Meta:
        model = Facility
        fields = [
            "id", "name", "registration_code", "level", "facility_type", "county", "sub_county", "ward",
            "physical_address", "latitude", "longitude", "phone", "email", "admin_status",
            "can_initiate_referrals", "can_receive_referrals", "can_receive_maternal_emergencies",
            "accepted_emergency_categories", "contacts", "capabilities", "created_at", "updated_at",
        ]
        read_only_fields = ["id", "created_at", "updated_at"]

    def validate(self, attrs):
        lat, lon = attrs.get("latitude"), attrs.get("longitude")
        if (lat is None) != (lon is None):
            raise serializers.ValidationError("Provide both latitude and longitude, or neither.")
        return attrs

    @transaction.atomic
    def create(self, validated_data):
        contacts = validated_data.pop("contacts", [])
        capabilities = validated_data.pop("capabilities", [])
        # New facilities never start active; matching still requires ACTIVE status and verified capabilities.
        validated_data.update(admin_status=AdminStatus.DRAFT)
        facility = Facility.objects.create(**validated_data)
        FacilityContact.objects.bulk_create([FacilityContact(facility=facility, **c) for c in contacts])
        FacilityCapability.objects.bulk_create([FacilityCapability(facility=facility, **c) for c in capabilities])
        return facility

    @transaction.atomic
    def update(self, instance, validated_data):
        contacts = validated_data.pop("contacts", None)
        validated_data.pop("capabilities", None)  # capability changes require verification workflow
        for k, v in validated_data.items():
            setattr(instance, k, v)
        instance.save()
        if contacts is not None:
            instance.contacts.update(is_active=False)  # preserve history, don't delete
            FacilityContact.objects.bulk_create([FacilityContact(facility=instance, **c) for c in contacts])
        return instance


class CaseInsensitiveChoiceField(serializers.ChoiceField):
    """Accepts the contract's UPPERCASE values; stored values are lowercase."""

    def to_internal_value(self, data):
        return super().to_internal_value(str(data).lower())


class FacilityDetailSerializer(FacilitySerializer):
    """Full profile. Registered, verified and live readiness are kept as three separate concepts."""

    declared_capabilities = serializers.SerializerMethodField()
    verified_capabilities = serializers.SerializerMethodField()
    readiness = serializers.SerializerMethodField()

    class Meta(FacilitySerializer.Meta):
        fields = FacilitySerializer.Meta.fields + ["declared_capabilities", "verified_capabilities", "readiness"]
        read_only_fields = FacilitySerializer.Meta.read_only_fields

    def get_declared_capabilities(self, obj):
        return FacilityCapabilitySerializer([c for c in obj.capabilities.all() if c.declared], many=True).data

    def get_verified_capabilities(self, obj):
        rows = [c for c in obj.capabilities.all() if c.verification_status == VerificationStatus.VERIFIED]
        return FacilityCapabilitySerializer(rows, many=True).data

    def get_readiness(self, obj):
        by_resource = {r.resource: r for r in obj.readiness.all()}
        return {res.value: services.readiness_cell(by_resource.get(res.value), obj.county) for res in Resource}


class FacilityUpdateSerializer(serializers.ModelSerializer):
    """PATCH input. `admin_status` may only move to ACTIVE/SUSPENDED/INACTIVE through allowed transitions."""

    admin_status = CaseInsensitiveChoiceField(choices=["active", "suspended", "inactive"], required=False)
    status_reason = serializers.CharField(required=False, allow_blank=True, write_only=True)
    contacts = FacilityContactSerializer(many=True, required=False)

    class Meta:
        model = Facility
        fields = [
            "name", "level", "facility_type", "sub_county", "ward", "physical_address", "latitude", "longitude",
            "phone", "email", "admin_status", "status_reason", "can_initiate_referrals", "can_receive_referrals",
            "can_receive_maternal_emergencies", "accepted_emergency_categories", "contacts",
        ]

    def update(self, instance, validated_data):
        new_status = validated_data.pop("admin_status", None)
        reason = validated_data.pop("status_reason", "")
        return services.update_facility(self.context["request"].user, instance, validated_data, new_status, reason)


class ApplicationSubmitSerializer(serializers.Serializer):
    facility = FacilitySerializer()
    requested_services = serializers.ListField(child=serializers.CharField(), required=False)
    supporting_information = serializers.CharField(required=False, allow_blank=True)

    def validate_facility(self, value):
        user = self.context["request"].user
        if user.role != "system_admin" and value["county"].id != user.county_id:
            raise serializers.ValidationError("You can only register facilities in your own county.")
        return value

    def create(self, validated_data):
        return services.submit_application(
            self.context["request"].user, validated_data["facility"],
            validated_data.get("requested_services"), validated_data.get("supporting_information", ""),
        )


class ApplicationDecisionSerializer(serializers.ModelSerializer):
    administrator_name = serializers.CharField(source="administrator.full_name", read_only=True)

    class Meta:
        model = ApplicationDecision
        fields = ["id", "administrator", "administrator_name", "decision", "previous_status", "new_status",
                  "reason", "created_at"]
        read_only_fields = fields


class FacilityApplicationSerializer(serializers.ModelSerializer):
    facility = FacilitySerializer(read_only=True)
    history = ApplicationDecisionSerializer(many=True, read_only=True)

    class Meta:
        model = FacilityApplication
        fields = [
            "id", "reference", "facility", "status", "requested_services", "supporting_information",
            "review_notes", "reviewed_by", "reviewed_at", "submitted_at", "history",
        ]
        read_only_fields = fields


class ApplicationReviewSerializer(serializers.Serializer):
    """Body: {decision: APPROVED|REJECTED|INFO_REQUIRED|UNDER_REVIEW, reason}."""

    DECISIONS = {
        "approved": ApplicationStatus.APPROVED,
        "rejected": ApplicationStatus.REJECTED,
        "info_required": ApplicationStatus.ADDITIONAL_INFO_REQUIRED,
        "under_review": ApplicationStatus.UNDER_REVIEW,
    }
    decision = CaseInsensitiveChoiceField(choices=list(DECISIONS))
    reason = serializers.CharField(required=False, allow_blank=True)

    def save(self, **kwargs):
        return services.review_application(
            self.context["request"].user, self.context["application"],
            self.DECISIONS[self.validated_data["decision"]], self.validated_data.get("reason", ""),
        )


class CapabilityVerifySerializer(serializers.Serializer):
    outcome = CaseInsensitiveChoiceField(choices=["verified", "rejected"])
    notes = serializers.CharField(required=False, allow_blank=True)

    def save(self, **kwargs):
        return services.verify_capability(
            self.context["request"].user, self.context["capability"],
            self.validated_data["outcome"], self.validated_data.get("notes", ""),
        )


class FacilityVerificationSerializer(serializers.ModelSerializer):
    verified_by_name = serializers.CharField(source="verified_by.full_name", read_only=True)

    class Meta:
        model = FacilityVerification
        fields = ["id", "facility", "capability", "verification_type", "outcome", "verified_by",
                  "verified_by_name", "verified_at", "notes"]
        read_only_fields = fields


class FacilityReadinessSerializer(serializers.ModelSerializer):
    effective_status = serializers.CharField(read_only=True)
    is_stale = serializers.BooleanField(read_only=True)
    updated_by_name = serializers.CharField(source="updated_by.full_name", read_only=True)

    class Meta:
        model = FacilityReadiness
        fields = ["id", "facility", "resource", "status", "effective_status", "is_stale", "last_updated",
                  "updated_by", "updated_by_name"]
        read_only_fields = fields


class ReadinessUpdateSerializer(serializers.Serializer):
    resource = CaseInsensitiveChoiceField(choices=Resource.choices)
    status = CaseInsensitiveChoiceField(choices=["available", "limited", "unavailable"])

    def save(self, **kwargs):
        return services.update_readiness(
            self.context["request"].user, self.context["facility"],
            self.validated_data["resource"], self.validated_data["status"],
        )


class FacilityReadinessHistorySerializer(serializers.ModelSerializer):
    updated_by_name = serializers.CharField(source="updated_by.full_name", read_only=True)

    class Meta:
        model = FacilityReadinessHistory
        fields = ["id", "facility", "resource", "status", "updated_by", "updated_by_name", "recorded_at"]
        read_only_fields = fields
