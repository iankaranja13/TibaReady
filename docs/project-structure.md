# TibaReady – Current Structure (branch: backend/django-setup)

```
TibaReady/
├── CLAUDE.md                      # project context + non-negotiable rules
├── .gitignore
├── docs/
│   ├── backend-design-rules.md    # binding backend design rules
│   └── project-structure.md       # this file
└── backend/
    ├── manage.py
    ├── requirements.txt
    ├── .env.example               # env template (no secrets)
    ├── config/                    # settings.py, urls.py, wsgi/asgi
    ├── core/                      # TimeStampedModel (UUID pk), AppendOnlyModel
    ├── accounts/                  # County, User (roles, county, facility), serializers
    ├── facilities/                # Facility, Contact, Capability, Verification, Application,
    │                              # ApplicationDecision, Readiness (+History), serializers, tests
    ├── referrals/                 # Referral, ReferralEvent, ReferralDecision, serializers
    ├── escalations/               # Escalation, CoordinationNote, serializers
    ├── audit/                     # AuditLog, services.log_action, serializers
    └── notifications/             # Notification, serializers
```

## Not built yet
Viewsets, permission classes + county scoping, URLs/JWT endpoints, admin registration,
seed command for synthetic demo data, matching engine, analytics queries.
