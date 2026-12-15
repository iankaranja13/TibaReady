from .models import AuditLog


def log_action(user, entity_type, entity_id, action, previous=None, new=None, county_id=None):
    """Write an append-only audit record. Never include patient names or clinical free text.

    `county_id` defaults to the acting user's county; pass it explicitly for system-generated entries.
    """
    if county_id is None and user is not None:
        county_id = user.county_id
    return AuditLog.objects.create(
        entity_type=entity_type, entity_id=str(entity_id), action=action, previous_value=previous,
        new_value=new, responsible_user=user, county_id=county_id,
    )
