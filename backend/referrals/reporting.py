"""Deterministic dashboard and analytics queries. All figures come from database records; nothing is estimated."""
from collections import Counter
from datetime import timedelta
from statistics import mean, median

from django.conf import settings
from django.db.models import Max, Q
from django.utils import timezone

from escalations.models import Escalation, EscalationStatus
from facilities.models import AdminStatus, Facility, ReadinessStatus, Resource, effective_readiness_status
from referrals.matching import CAPABILITY_RESOURCE

from .models import Decision, EventType, Referral, ReferralDecision, ReferralEvent, ReferralStatus
from .serializers import ReferralListSerializer

S = ReferralStatus
ACTIVE_STATUSES = [s for s in ReferralStatus.values if s != S.COMPLETED]
OPEN_ESCALATION = [EscalationStatus.OPEN, EscalationStatus.ASSIGNED, EscalationStatus.UNDER_COORDINATION]
SEVERITY_ORDER = {"critical": 0, "high": 1, "attention": 2}


def county_referrals(user):
    from .services import visible_referrals
    return visible_referrals(user)


def _minutes(delta):
    return round(delta.total_seconds() / 60, 1)


def immediate_attention(referrals, now):
    alerts = []

    def add(r, reason, severity):
        alerts.append({
            "referral": r.id, "reference": r.reference, "emergency_category": r.emergency_category,
            "referring_facility": r.referring_facility.name,
            "receiving_facility": r.receiving_facility.name if r.receiving_facility_id else None,
            "minutes_since_submission": _minutes(now - r.submitted_at), "status": r.status,
            "reason": reason, "severity": severity,
        })

    threshold = timedelta(minutes=settings.REFERRAL_RESPONSE_THRESHOLD_MINUTES)
    # 1. Delayed responses (administrative threshold, not a clinical rule). Clock starts when the facility was notified.
    awaiting = referrals.filter(status=S.AWAITING_RESPONSE).annotate(
        notified_at=Max("events__created_at", filter=Q(events__event_type=EventType.FACILITY_NOTIFIED)))
    for r in awaiting:
        waited = now - (r.notified_at or r.submitted_at)
        if waited > threshold:
            add(r, f"No response for {int(waited.total_seconds() // 60)} min (threshold "
                   f"{settings.REFERRAL_RESPONSE_THRESHOLD_MINUTES} min)",
                "critical" if waited > 2 * threshold else "high")

    # 2. Open escalations (includes multi-decline and no-eligible-facility)
    esc = Escalation.objects.filter(referral__in=referrals, status__in=OPEN_ESCALATION).select_related(
        "referral__referring_facility", "referral__receiving_facility")
    for e in esc:
        add(e.referral, e.get_reason_display(), "critical" if e.status == EscalationStatus.OPEN else "high")

    # 3. Multiple declines not yet escalated
    escalated_ids = {e.referral_id for e in esc}
    for r in referrals.filter(status=S.DECLINED).exclude(id__in=escalated_ids):
        n = r.decisions.filter(decision=Decision.DECLINED).values("receiving_facility").distinct().count()
        add(r, f"Declined by {n} facilit{'y' if n == 1 else 'ies'}; awaiting re-routing", "high" if n > 1 else "attention")

    # 4. Active referrals whose receiving facility has stale/unknown readiness for a required resource
    live = referrals.filter(status__in=[S.AWAITING_RESPONSE, S.ACCEPTED], receiving_facility__isnull=False)
    live = live.select_related("receiving_facility__county").prefetch_related("receiving_facility__readiness")
    for r in live:
        rows = {x.resource: x for x in r.receiving_facility.readiness.all()}
        stale = []
        for cap in r.required_resources:
            res = CAPABILITY_RESOURCE.get(cap)
            if not res:
                continue
            row = rows.get(res)
            if row is None or effective_readiness_status(row.status, row.last_updated,
                                                         r.receiving_facility.county) == ReadinessStatus.UNKNOWN:
                stale.append(res)
        if stale:
            add(r, f"Receiving facility readiness unknown/stale for: {', '.join(stale)}", "attention")

    alerts.sort(key=lambda a: (SEVERITY_ORDER[a["severity"]], -a["minutes_since_submission"]))
    return alerts


def coordination_settings(user):
    """Administrative (not clinical) thresholds in force for the caller's county."""
    from facilities.models import freshness_window
    return {
        "response_threshold_minutes": settings.REFERRAL_RESPONSE_THRESHOLD_MINUTES,
        "critical_response_threshold_minutes": 2 * settings.REFERRAL_RESPONSE_THRESHOLD_MINUTES,
        "readiness_freshness_hours": round(freshness_window(user.county).total_seconds() / 3600, 2),
        "multiple_decline_threshold": settings.MULTI_DECLINE_THRESHOLD,
    }


def overview(user, days=30):
    now = timezone.now()
    refs = county_referrals(user)
    open_esc_referrals = Escalation.objects.filter(referral__in=refs, status__in=OPEN_ESCALATION).values("referral")
    kpis = {
        "active": refs.filter(status__in=ACTIVE_STATUSES).count(),
        "awaiting_acceptance": refs.filter(status__in=[S.SUBMITTED, S.AWAITING_RESPONSE]).count(),
        "accepted": refs.filter(status=S.ACCEPTED).count(),
        "in_transit": refs.filter(status__in=[S.TRANSFERRED, S.IN_TRANSIT]).count(),
        "escalated": refs.filter(Q(status=S.ESCALATED) | Q(id__in=open_esc_referrals)).distinct().count(),
    }
    from core.permissions import scope_to_county
    facilities = scope_to_county(Facility.objects.filter(admin_status=AdminStatus.ACTIVE), user)
    kpis["active_facilities"] = facilities.count()

    cells, stale_facilities = Counter(), 0
    for f in facilities.select_related("county").prefetch_related("readiness"):
        rows = {r.resource: r for r in f.readiness.all()}
        facility_stale = False
        for res in Resource:
            row = rows.get(res.value)
            eff = effective_readiness_status(row.status, row.last_updated, f.county) if row else ReadinessStatus.UNKNOWN
            cells[eff] += 1
            facility_stale |= eff == ReadinessStatus.UNKNOWN
        stale_facilities += facility_stale
    readiness = {s.value: cells.get(s.value, 0) for s in ReadinessStatus}

    since = now - timedelta(days=days)
    events = ReferralEvent.objects.filter(referral__in=refs, created_at__gte=since,
                                          event_type__in=["submitted", "accepted", "declined", "completed"])
    series = {}
    for e in events:
        day = timezone.localtime(e.created_at).date().isoformat()
        series.setdefault(day, Counter())[e.event_type] += 1
    activity = [{"date": d, **{k: series[d].get(k, 0) for k in ("submitted", "accepted", "declined", "completed")}}
                for d in sorted(series)]

    return {
        "generated_at": now, "kpis": kpis, "settings": coordination_settings(user),
        "immediate_attention": immediate_attention(refs, now),
        "readiness": {"cells": readiness, "facilities_with_stale_or_unknown": stale_facilities,
                      "facilities_total": kpis["active_facilities"]},
        "activity": activity, "activity_days": days,
        "recent_referrals": ReferralListSerializer(refs.order_by("-updated_at")[:10], many=True).data,
    }


def analytics(user, date_from=None, date_to=None, sub_county=None, facility=None):
    now = timezone.now()
    date_from = date_from or now - timedelta(days=30)
    date_to = date_to or now
    refs = county_referrals(user).filter(submitted_at__gte=date_from, submitted_at__lte=date_to)
    if sub_county:
        refs = refs.filter(Q(referring_facility__sub_county__iexact=sub_county)
                           | Q(receiving_facility__sub_county__iexact=sub_county))
    if facility:
        refs = refs.filter(Q(referring_facility_id=facility) | Q(receiving_facility_id=facility))

    total = refs.count()
    decisions = ReferralDecision.objects.filter(referral__in=refs)
    accepted_d = decisions.filter(decision=Decision.ACCEPTED).count()
    declined_d = decisions.filter(decision=Decision.DECLINED).count()
    n_decisions = accepted_d + declined_d

    first_notified = {}
    for rid, t in ReferralEvent.objects.filter(referral__in=refs, event_type=EventType.FACILITY_NOTIFIED) \
            .order_by("created_at").values_list("referral_id", "created_at"):
        first_notified.setdefault(rid, t)
    first_resp, first_accept = [], []
    seen_resp, seen_acc = set(), set()
    for d in decisions.order_by("created_at"):
        start = first_notified.get(d.referral_id)
        if start is None or d.created_at < start:
            continue  # exclude records with missing/invalid timing
        mins = (d.created_at - start).total_seconds() / 60
        if d.referral_id not in seen_resp:
            seen_resp.add(d.referral_id)
            first_resp.append(mins)
        if d.decision == Decision.ACCEPTED and d.referral_id not in seen_acc:
            seen_acc.add(d.referral_id)
            first_accept.append(mins)

    accepted_refs = decisions.filter(decision=Decision.ACCEPTED).values("referral").distinct().count()
    completed = refs.filter(status=S.COMPLETED).count()
    escalated_refs = Escalation.objects.filter(referral__in=refs).values("referral").distinct().count()

    def rate(n, d):
        return round(n / d, 4) if d else None

    def stats(vals):
        return {"n": len(vals), "average_minutes": round(mean(vals), 1) if vals else None,
                "median_minutes": round(median(vals), 1) if vals else None}

    return {
        "period": {"from": date_from, "to": date_to},
        "totals": {"referrals": total, "decisions": n_decisions, "accepted_decisions": accepted_d,
                   "declined_decisions": declined_d, "referrals_ever_accepted": accepted_refs,
                   "completed": completed, "escalated": escalated_refs},
        "rates": {
            "acceptance_rate": rate(accepted_d, n_decisions), "decline_rate": rate(declined_d, n_decisions),
            "completion_rate": rate(completed, accepted_refs), "escalation_rate": rate(escalated_refs, total),
        },
        "denominators": {
            "acceptance_rate": "accepted decisions / all decisions", "decline_rate": "declined decisions / all decisions",
            "completion_rate": "completed referrals / referrals ever accepted (ACCEPTED is not COMPLETED)",
            "escalation_rate": "referrals with an escalation / all referrals in period",
        },
        "time_to_first_response": stats(first_resp), "time_to_acceptance": stats(first_accept),
        "by_status": dict(Counter(refs.values_list("status", flat=True))),
        "by_emergency_category": dict(Counter(refs.values_list("emergency_category", flat=True))),
        "decline_reasons": dict(Counter(decisions.filter(decision=Decision.DECLINED)
                                        .values_list("decline_reason", flat=True))),
    }


def analytics_csv_rows(data):
    """Flatten the analytics payload into (section, metric, value) rows for a downloadable summary."""
    rows = [("period", "from", data["period"]["from"]), ("period", "to", data["period"]["to"])]
    for section in ("totals", "rates"):
        rows += [(section, k, "" if v is None else v) for k, v in data[section].items()]
    rows += [("rates_denominator", k, v) for k, v in data["denominators"].items()]
    for section in ("time_to_first_response", "time_to_acceptance"):
        rows += [(section, k, "" if v is None else v) for k, v in data[section].items()]
    for section in ("by_status", "by_emergency_category", "decline_reasons"):
        rows += [(section, k or "unspecified", v) for k, v in sorted(data[section].items())]
    return rows
