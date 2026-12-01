import os
from django.db import transaction
from django.db.models import F
from django.http import FileResponse, Http404
from django.shortcuts import get_object_or_404
from django.utils import timezone
from rest_framework import generics, serializers, status
from rest_framework.authentication import TokenAuthentication
from rest_framework.decorators import api_view, authentication_classes, permission_classes
from rest_framework.parsers import FormParser, MultiPartParser
from rest_framework.permissions import IsAuthenticated
from rest_framework.response import Response

from blog.models import Post
from .models import GameSession, GroundTruth, PlayerCounter
from .scoring import score_game
from .location_grading import location_score
from .spatial_payload import valid_detections, valid_spatial_result
from .serializers import GameSessionCreateSerializer, GameSessionReadSerializer, GroundTruthSubmitSerializer


class GameListCreateView(generics.ListCreateAPIView):
    authentication_classes = [TokenAuthentication]
    permission_classes = [IsAuthenticated]
    parser_classes = [MultiPartParser, FormParser]

    def get_queryset(self):
        return GameSession.objects.filter(owner=self.request.user)

    def get_serializer_class(self):
        return GameSessionCreateSerializer if self.request.method == "POST" else GameSessionReadSerializer

    @transaction.atomic
    def perform_create(self, serializer):
        counter, _ = PlayerCounter.objects.get_or_create(owner=self.request.user)
        PlayerCounter.objects.filter(pk=counter.pk).update(last_number=F("last_number") + 1)
        counter.refresh_from_db()
        suffix = os.getenv("GAME_DEMO_SUFFIX", "5460")
        if not (len(suffix) == 4 and suffix.isdigit()):
            raise ValueError("GAME_DEMO_SUFFIX must contain exactly four digits")
        demo_id = f"BTY-{suffix}-{counter.last_number:03d}"
        serializer.save(owner=self.request.user, play_number=counter.last_number,
                        demo_id=demo_id)


class GameDetailView(generics.RetrieveAPIView):
    authentication_classes = [TokenAuthentication]
    permission_classes = [IsAuthenticated]
    serializer_class = GameSessionReadSerializer

    def get_queryset(self):
        return GameSession.objects.filter(owner=self.request.user)


@api_view(["POST"])
@authentication_classes([TokenAuthentication])
@permission_classes([IsAuthenticated])
def submit_ground_truth(request, pk):
    payload = GroundTruthSubmitSerializer(data=request.data)
    payload.is_valid(raise_exception=True)
    with transaction.atomic():
        game = get_object_or_404(GameSession.objects.select_for_update(), pk=pk, owner=request.user)
        if game.status != GameSession.Status.DRAFT:
            return Response({"detail": "Ground truth already locked"}, status=status.HTTP_409_CONFLICT)
        for item in payload.validated_data["items"]:
            GroundTruth.objects.create(game=game, **item)
        game.publish_to_blog = payload.validated_data["publish_to_blog"]
        game.status = GameSession.Status.READY
        game.save(update_fields=["publish_to_blog", "status"])
    return Response({"id": str(game.pk), "status": game.status}, status=status.HTTP_200_OK)


def _require_worker(request):
    if not request.user.is_staff:
        return Response({"detail": "Worker permission required"}, status=status.HTTP_403_FORBIDDEN)
    return None


def _valid_counts(counts):
    return isinstance(counts, dict) and all(
        isinstance(k, str) and bool(k) and type(v) is int and v >= 0 for k, v in counts.items()
    )


def _expected_difference(before, after):
    keys = set(before) | set(after)
    return {
        "added": {k: after.get(k, 0)-before.get(k, 0) for k in keys if after.get(k, 0)>before.get(k, 0)},
        "removed": {k: before.get(k, 0)-after.get(k, 0) for k in keys if before.get(k, 0)>after.get(k, 0)},
    }


@api_view(["POST"])
@authentication_classes([TokenAuthentication])
@permission_classes([IsAuthenticated])
def worker_claim(request):
    denied = _require_worker(request)
    if denied is not None:
        return denied
    while True:
        candidate = GameSession.objects.filter(status=GameSession.Status.READY, ground_truths__isnull=False).order_by("created_at", "pk").values_list("pk", flat=True).first()
        if candidate is None:
            return Response(status=status.HTTP_204_NO_CONTENT)
        updated = GameSession.objects.filter(pk=candidate, status=GameSession.Status.READY).update(
            status=GameSession.Status.PROCESSING, assigned_worker=request.user, claimed_at=timezone.now()
        )
        if updated:
            return Response({"id": str(candidate), "demo_id": GameSession.objects.only("demo_id").get(pk=candidate).demo_id, "before_download": f"/api/game/worker/{candidate}/image/before/", "after_download": f"/api/game/worker/{candidate}/image/after/"})


def _send_image(image, kind):
    if not image:
        raise Http404("Image missing")
    try:
        image.open("rb")
    except (OSError, ValueError):
        raise Http404("Image unavailable")
    return FileResponse(image, content_type="application/octet-stream", as_attachment=True, filename=f"{kind}.jpg")


@api_view(["GET"])
@authentication_classes([TokenAuthentication])
@permission_classes([IsAuthenticated])
def worker_image(request, pk, kind):
    denied = _require_worker(request)
    if denied is not None:
        return denied
    if kind not in ("before", "after"):
        raise Http404("Unknown kind")
    game = get_object_or_404(GameSession, pk=pk, status=GameSession.Status.PROCESSING, assigned_worker=request.user)
    return _send_image(game.before_image if kind == "before" else game.after_image, kind)


@api_view(["GET"])
@authentication_classes([TokenAuthentication])
@permission_classes([IsAuthenticated])
def owner_image(request, pk, kind):
    if kind not in ("before", "after"):
        raise Http404("Unknown kind")
    game = get_object_or_404(GameSession, pk=pk, owner=request.user)
    return _send_image(game.before_image if kind == "before" else game.after_image, kind)


@api_view(["POST"])
@authentication_classes([TokenAuthentication])
@permission_classes([IsAuthenticated])
def worker_complete(request, pk):
    denied = _require_worker(request)
    if denied is not None:
        return denied
    before, after, difference = (request.data.get(k) for k in ("before_counts", "after_counts", "difference"))
    if not _valid_counts(before) or not _valid_counts(after):
        return Response({"detail": "Invalid object counts"}, status=status.HTTP_400_BAD_REQUEST)
    expected = _expected_difference(before, after)
    if difference != expected:
        return Response({"detail": "Difference mismatch"}, status=status.HTTP_400_BAD_REQUEST)

    # All location fields are optional for old workers; partially supplied payloads are rejected.
    before_detections = request.data.get("before_detections")
    after_detections = request.data.get("after_detections")
    spatial = request.data.get("spatial_difference")
    provided = [x is not None for x in (before_detections, after_detections, spatial)]
    if any(provided) and not all(provided):
        return Response({"detail": "Incomplete spatial payload"}, status=status.HTTP_400_BAD_REQUEST)
    if all(provided):
        if not (valid_detections(before_detections, before)
                and valid_detections(after_detections, after)
                and valid_spatial_result(spatial, before_detections, after_detections)):
            return Response({"detail": "Invalid spatial payload"}, status=status.HTTP_400_BAD_REQUEST)

    with transaction.atomic():
        game = get_object_or_404(GameSession.objects.select_for_update(), pk=pk)
        if game.status != GameSession.Status.PROCESSING or game.assigned_worker_id != request.user.pk:
            return Response({"detail": "Not claimed by this worker"}, status=status.HTTP_409_CONFLICT)
        if game.truth_annotations:
            if not all(provided):
                return Response({"detail": "Bounding-box scoring requires spatial worker results"}, status=status.HTTP_400_BAD_REQUEST)
            calculation = location_score(game.truth_annotations, spatial)
        else:
            calculation = score_game(game.ground_truths.all(), expected)
        game.before_counts = before
        game.after_counts = after
        game.difference = expected
        if all(provided):
            game.before_detections = before_detections
            game.after_detections = after_detections
        game.score = calculation["score"]
        game.score_details = calculation["details"]
        if all(provided):
            # Diagnostic position candidates; class/count score remains unchanged.
            game.score_details["spatial_candidates"] = spatial
        game.status = GameSession.Status.COMPLETED
        game.completed_at = timezone.now()
        game.error_message = ""
        game.save(update_fields=["before_counts", "after_counts", "difference", "before_detections", "after_detections", "score", "score_details", "status", "completed_at", "error_message"])

        if game.publish_to_blog:
            Post.objects.get_or_create(
                game=game,
                defaults={
                    "author": game.owner,
                    "title": f"{game.demo_id} | Play #{game.play_number:03d}" if game.demo_id else f"Play #{game.play_number:03d}",
                    "text": f"User score: {game.score}/100\nAI detected: {expected}\nResult: {calculation['details']['winner']}",
                    "image": game.before_image.name,
                    "published_date": timezone.now(),
                }
            )
    return Response({"id": str(game.pk), "demo_id": game.demo_id, "status": game.status, "score": game.score, "score_details": game.score_details})


@api_view(["POST"])
@authentication_classes([TokenAuthentication])
@permission_classes([IsAuthenticated])
def worker_fail(request, pk):
    denied = _require_worker(request)
    if denied is not None:
        return denied
    reason = request.data.get("error_message", "Analysis failed")
    if not isinstance(reason, str):
        raise serializers.ValidationError({"error_message": "Expected string"})
    updated = GameSession.objects.filter(pk=pk, status=GameSession.Status.PROCESSING, assigned_worker=request.user).update(
        status=GameSession.Status.FAILED, error_message=reason[:500], completed_at=timezone.now()
    )
    if not updated:
        return Response({"detail": "Not claimed"}, status=status.HTTP_409_CONFLICT)
    return Response({"id": str(pk), "status": GameSession.Status.FAILED})
