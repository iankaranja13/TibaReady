from rest_framework import serializers

from .models import COUNTY_ROLES, County, Role, User


class CountySerializer(serializers.ModelSerializer):
    class Meta:
        model = County
        fields = ["id", "name", "code"]


class UserSerializer(serializers.ModelSerializer):
    facility_name = serializers.CharField(source="facility.name", read_only=True)
    county_name = serializers.CharField(source="county.name", read_only=True)

    class Meta:
        model = User
        fields = [
            "id", "email", "full_name", "designation", "phone", "role", "county", "county_name",
            "facility", "facility_name", "status", "last_login",
        ]
        read_only_fields = ["id", "last_login"]


class UserCreateSerializer(serializers.ModelSerializer):
    password = serializers.CharField(write_only=True, min_length=10, required=False)

    class Meta:
        model = User
        fields = ["id", "email", "full_name", "designation", "phone", "role", "county", "facility", "password"]
        read_only_fields = ["id"]

    def validate(self, attrs):
        role, facility = attrs.get("role"), attrs.get("facility")
        request = self.context.get("request")
        if role == Role.SYSTEM_ADMIN and not (request and request.user.role == Role.SYSTEM_ADMIN):
            raise serializers.ValidationError({"role": "Only a system administrator can assign this role."})
        if role not in COUNTY_ROLES:
            if not facility:
                raise serializers.ValidationError({"facility": "Facility personnel must be linked to a facility."})
            if facility.admin_status != "active":
                raise serializers.ValidationError(
                    {"facility": "Facility must be approved and active before personnel are authorised."}
                )
        return attrs

    def create(self, validated_data):
        password = validated_data.pop("password", None)
        return User.objects.create_user(password=password, **validated_data)
