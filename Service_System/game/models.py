import uuid
from django.conf import settings
from django.db import models


class PlayerCounter(models.Model):
    owner = models.OneToOneField(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="game_counter")
    last_number = models.PositiveIntegerField(default=0)


class GameSession(models.Model):
    class Status(models.TextChoices):
        DRAFT = "DRAFT", "Waiting for ground truth"
        READY = "READY", "Ready"
        PROCESSING = "PROCESSING", "Processing"
        COMPLETED = "COMPLETED", "Completed"
        FAILED = "FAILED", "Failed"

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    owner = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="game_sessions")
    play_number = models.PositiveIntegerField(null=True, blank=True, editable=False)
    demo_id = models.CharField(max_length=40, blank=True, default="")
    before_image = models.ImageField(upload_to="game/before/%Y/%m/%d/")
    after_image = models.ImageField(upload_to="game/after/%Y/%m/%d/")
    status = models.CharField(max_length=12, choices=Status.choices, default=Status.DRAFT, db_index=True)
    publish_to_blog = models.BooleanField(default=False)
    assigned_worker = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.SET_NULL, null=True, blank=True, related_name="claimed_game_sessions")
    before_counts = models.JSONField(default=dict, blank=True)
    after_counts = models.JSONField(default=dict, blank=True)
    difference = models.JSONField(default=dict, blank=True)
    before_detections = models.JSONField(default=list, blank=True)
    after_detections = models.JSONField(default=list, blank=True)
    score = models.PositiveSmallIntegerField(null=True, blank=True)
    score_details = models.JSONField(default=dict, blank=True)
    truth_annotations = models.JSONField(default=dict, blank=True)
    error_message = models.CharField(max_length=500, blank=True, default="")
    created_at = models.DateTimeField(auto_now_add=True, db_index=True)
    claimed_at = models.DateTimeField(null=True, blank=True)
    completed_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        ordering = ["-created_at"]
        constraints = [models.UniqueConstraint(fields=["owner", "play_number"], name="unique_owner_play_number")]

    def __str__(self):
        return f"{self.demo_id or f'Play #{self.play_number}'} ({self.status})"


class GroundTruth(models.Model):
    class Change(models.TextChoices):
        ADDED = "ADDED", "Added"
        REMOVED = "REMOVED", "Removed"

    game = models.ForeignKey(GameSession, on_delete=models.CASCADE, related_name="ground_truths")
    class_name = models.CharField(max_length=40)
    change_type = models.CharField(max_length=7, choices=Change.choices)
    count = models.PositiveSmallIntegerField(default=1)
    bbox = models.JSONField(null=True, blank=True, help_text="Optional normalized xyxy coordinates")

    class Meta:
        constraints = [models.UniqueConstraint(fields=["game", "class_name", "change_type"], name="unique_truth_per_class_change")]
