from django.urls import path

from . import views

urlpatterns = [
    path("facilities/", views.FacilityListView.as_view(), name="facility-list"),
    path("facilities/readiness/", views.ReadinessMatrixView.as_view(), name="readiness-matrix"),
    path("facilities/readiness/history/", views.ReadinessHistoryView.as_view(), name="readiness-history"),
    path("facilities/applications/", views.ApplicationListCreateView.as_view(), name="application-list"),
    path("facilities/applications/<uuid:pk>/decision/", views.ApplicationDecisionView.as_view(),
         name="application-decision"),
    path("facilities/<uuid:pk>/", views.FacilityDetailView.as_view(), name="facility-detail"),
    path("facilities/<uuid:pk>/capabilities/<uuid:cap_id>/verify/", views.CapabilityVerifyView.as_view(),
         name="capability-verify"),
    path("facilities/<uuid:pk>/readiness/", views.FacilityReadinessUpdateView.as_view(), name="facility-readiness"),
]
