from django.urls import path

from . import views

urlpatterns = [
    path("escalations/", views.EscalationListView.as_view(), name="escalation-list"),
    path("escalations/<uuid:pk>/assign/", views.EscalationAssignView.as_view(), name="escalation-assign"),
    path("escalations/<uuid:pk>/notes/", views.EscalationNotesView.as_view(), name="escalation-notes"),
    path("escalations/<uuid:pk>/resolve/", views.EscalationResolveView.as_view(), name="escalation-resolve"),
    path("dashboard/overview/", views.DashboardOverviewView.as_view(), name="dashboard-overview"),
    path("analytics/", views.AnalyticsView.as_view(), name="analytics"),
]
