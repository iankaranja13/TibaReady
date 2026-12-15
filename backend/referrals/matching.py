"""Deterministic facility matching. No AI involved: every rule below is an explicit, testable check.

A facility is eligible only when ALL hold:
 1. admin_status == ACTIVE and it is configured to receive (maternal emergency) referrals
 2. it is configured for the referral's emergency category (empty list = all categories)
 3. every required capability is declared AND verified
 4. for each required capability that maps to a live resource, readiness is fresh and AVAILABLE
    (or LIMITED when allow_limited=True). Stale or missing readiness is UNKNOWN and excludes the facility.
"""
from facilities.models import (
    AdminStatus, Capability, Facility, ReadinessStatus, VerificationStatus, effective_readiness_status,
)

# Registered capability -> live readiness resource (None-mapped capabilities have no live readiness signal)
CAPABILITY_RESOURCE = {
    Capability.BLOOD_TRANSFUSION: "blood_transfusion",
    Capability.OPERATING_THEATRE: "operating_theatre",
    Capability.ANAESTHESIA: "anaesthesia",
    Capability.OBSTETRIC_SERVICES: "obstetric_staff",
    Capability.MATERNITY: "maternity_beds",
    Capability.CRITICAL_CARE: "critical_care",
    Capability.NEONATAL_CARE: "neonatal_support",
}


def parse_capabilities(raw):
    values = [c.strip().lower() for c in (raw or "").split(",") if c.strip()] if isinstance(raw, str) else list(raw or [])
    valid = {c.value for c in Capability}
    bad = [c for c in values if c not in valid]
    return values, bad


def find_eligible_facilities(county_id, required_capabilities, emergency_category=None, allow_limited=False,
                             exclude_ids=()):
    allowed = {ReadinessStatus.AVAILABLE}
    if allow_limited:
        allowed.add(ReadinessStatus.LIMITED)

    qs = (Facility.objects.filter(
        county_id=county_id, admin_status=AdminStatus.ACTIVE,
        can_receive_referrals=True, can_receive_maternal_emergencies=True,
    ).exclude(id__in=list(exclude_ids)).select_related("county").prefetch_related("capabilities", "readiness"))

    results = []
    for f in qs:
        if emergency_category and f.accepted_emergency_categories and emergency_category not in f.accepted_emergency_categories:
            continue
        verified = {c.capability for c in f.capabilities.all()
                    if c.declared and c.verification_status == VerificationStatus.VERIFIED}
        if not set(required_capabilities) <= verified:
            continue
        readiness = {r.resource: r for r in f.readiness.all()}
        cells, ok = {}, True
        for cap in required_capabilities:
            resource = CAPABILITY_RESOURCE.get(cap)
            if resource is None:
                continue
            row = readiness.get(resource)
            effective = (effective_readiness_status(row.status, row.last_updated, f.county)
                         if row else ReadinessStatus.UNKNOWN)
            cells[resource] = {"status": effective, "last_updated": row.last_updated if row else None}
            if effective not in allowed:
                ok = False
        if ok:
            limited = sum(1 for c in cells.values() if c["status"] == ReadinessStatus.LIMITED)
            results.append({"facility": f, "verified_capabilities": sorted(verified), "readiness": cells,
                            "limited_count": limited})
    # Deterministic ordering: fewest LIMITED resources, higher level first, then name.
    results.sort(key=lambda r: (r["limited_count"], -r["facility"].level, r["facility"].name))
    return results
