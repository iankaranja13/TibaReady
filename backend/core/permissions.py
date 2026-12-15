"""Shared, server-side permission classes and county scoping helpers.

Frontend route guards are never the security boundary; everything here runs in the API.
"""
from operator import attrgetter

from rest_framework.permissions import BasePermission

# Role groups (string values of accounts.models.Role)
ADMIN_ROLES = {"county_health_admin", "system_admin"}
COUNTY_ROLES = {"county_referral_coordinator", "county_health_admin", "county_mnh_coordinator", "system_admin"}
FACILITY_STAFF_ROLES = {
    "nurse", "clinical_officer", "doctor", "on_call_obstetrician", "maternity_in_charge",
    "facility_referral_coordinator",
}


def scope_to_county(queryset, user, lookup="county"):
    """Restrict a queryset to the user's county. A system admin with no county sees everything.

    Anyone else without a county sees nothing (fail closed).
    """
    if user.role == "system_admin" and user.county_id is None:
        return queryset
    if user.county_id is None:
        return queryset.none()
    return queryset.filter(**{f"{lookup}_id": user.county_id})


class HasRole(BasePermission):
    """Base class; subclasses set `roles`. Requires an authenticated, active user."""

    roles: set = set()

    def has_permission(self, request, view):
        u = request.user
        return bool(u and u.is_authenticated and u.is_active and u.role in self.roles)


class IsCountyUser(HasRole):
    roles = COUNTY_ROLES


class IsCountyAdmin(HasRole):
    roles = ADMIN_ROLES


class IsFacilityStaff(HasRole):
    roles = FACILITY_STAFF_ROLES


def roles_permission(*roles):
    """Build a permission class allowing exactly the given roles."""
    return type("RolesPermission", (HasRole,), {"roles": set(roles)})


class InUserCounty(BasePermission):
    """Object-level county isolation. The view sets `county_lookup` (e.g. "county", "facility__county")."""

    def has_object_permission(self, request, view, obj):
        u = request.user
        if u.role == "system_admin" and u.county_id is None:
            return True
        county_id = attrgetter(getattr(view, "county_lookup", "county") + "_id")(obj)
        return u.county_id is not None and county_id == u.county_id
