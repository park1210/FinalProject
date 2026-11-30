from django.urls import path
from . import views
from .bbox_api import submit_boxes

urlpatterns = [
    path("", views.GameListCreateView.as_view(), name="game-list-create"),
    path("worker/claim/", views.worker_claim, name="game-worker-claim"),
    path("worker/<uuid:pk>/image/<str:kind>/", views.worker_image, name="game-worker-image"),
    path("worker/<uuid:pk>/complete/", views.worker_complete, name="game-worker-complete"),
    path("worker/<uuid:pk>/fail/", views.worker_fail, name="game-worker-fail"),
    path("<uuid:pk>/ground-truth/", views.submit_ground_truth, name="game-ground-truth"),
    path("<uuid:pk>/ground-truth/boxes/", submit_boxes, name="game-ground-truth-boxes"),
    path("<uuid:pk>/image/<str:kind>/", views.owner_image, name="game-owner-image"),
    path("<uuid:pk>/", views.GameDetailView.as_view(), name="game-detail"),
]
