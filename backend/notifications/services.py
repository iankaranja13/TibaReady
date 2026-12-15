from accounts.models import AccountStatus, User

from .models import Notification, Severity

COUNTY_ALERT_ROLES = ("county_referral_coordinator", "county_health_admin")


def notify_county(county_id, notification_type, description, severity=Severity.HIGH, referral=None, facility=None,
                  roles=COUNTY_ALERT_ROLES):
    """Create a real notification for each active county user holding one of `roles`."""
    users = User.objects.filter(county_id=county_id, role__in=roles, status=AccountStatus.ACTIVE)
    return Notification.objects.bulk_create([
        Notification(recipient=u, notification_type=notification_type, description=description[:300],
                     severity=severity, referral=referral, facility=facility)
        for u in users
    ])


def notify_user(user, notification_type, description, severity=Severity.INFO, referral=None, facility=None):
    return Notification.objects.create(
        recipient=user, notification_type=notification_type, description=description[:300],
        severity=severity, referral=referral, facility=facility,
    )
