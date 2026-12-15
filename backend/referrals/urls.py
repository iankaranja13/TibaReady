from django.urls import path

from . import views

urlpatterns = [
    path("referrals/draft-ai/", views.DraftAIView.as_view(), name="referral-draft-ai"),
    path("referrals/match/", views.MatchView.as_view(), name="referral-match"),
    path("referrals/decisions/", views.DecisionListView.as_view(), name="referral-decisions"),
    path("referrals/", views.ReferralListCreateView.as_view(), name="referral-list"),
    path("referrals/<uuid:pk>/", views.ReferralDetailView.as_view(), name="referral-detail"),
    path("referrals/<uuid:pk>/decision/", views.ReferralDecisionView.as_view(), name="referral-decision"),
    path("referrals/<uuid:pk>/status/", views.ReferralStatusView.as_view(), name="referral-status"),
    path("referrals/<uuid:pk>/reroute/", views.ReferralRerouteView.as_view(), name="referral-reroute"),
]
