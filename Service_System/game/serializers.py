from rest_framework import serializers
from .coco import COCO_CLASS_SET
from .models import GameSession, GroundTruth


class GameSessionCreateSerializer(serializers.ModelSerializer):
    class Meta:
        model = GameSession
        fields = ("id", "play_number", "demo_id", "before_image", "after_image", "status", "created_at")
        read_only_fields = ("id", "play_number", "demo_id", "status", "created_at")

    def validate(self, attrs):
        for key in ("before_image", "after_image"):
            uploaded = attrs.get(key)
            if uploaded is None:
                raise serializers.ValidationError({key: "Image is required"})
            if uploaded.size > 10 * 1024 * 1024:
                raise serializers.ValidationError({key: "Max file size is 10 MB"})
            if not getattr(uploaded, "content_type", "").startswith("image/"):
                raise serializers.ValidationError({key: "Expected image upload"})
        return attrs


class GroundTruthItemSerializer(serializers.Serializer):
    class_name = serializers.CharField(max_length=40)
    change_type = serializers.ChoiceField(choices=GroundTruth.Change.choices)
    count = serializers.IntegerField(min_value=1, max_value=20)
    bbox = serializers.ListField(child=serializers.FloatField(min_value=0.0, max_value=1.0), min_length=4, max_length=4, required=False, allow_null=True)

    def validate_class_name(self, value):
        if value not in COCO_CLASS_SET:
            raise serializers.ValidationError("Class must belong to COCO 80")
        return value

    def validate_bbox(self, value):
        if value is not None and not (value[0] < value[2] and value[1] < value[3]):
            raise serializers.ValidationError("Expected xyxy rectangle with x1<x2 and y1<y2")
        return value


class GroundTruthSubmitSerializer(serializers.Serializer):
    items = GroundTruthItemSerializer(many=True, allow_empty=False)
    publish_to_blog = serializers.BooleanField(required=True)

    def validate_items(self, value):
        keys = [(x["class_name"], x["change_type"]) for x in value]
        if len(set(keys)) != len(keys):
            raise serializers.ValidationError("Duplicate class/change entries")
        return value


class GameSessionReadSerializer(serializers.ModelSerializer):
    ground_truths = GroundTruthItemSerializer(many=True, read_only=True)
    blog_post_id = serializers.SerializerMethodField()

    class Meta:
        model = GameSession
        fields = (
            "id", "play_number", "demo_id", "status", "publish_to_blog", "created_at", "claimed_at", "completed_at",
            "before_counts", "after_counts", "difference", "before_detections", "after_detections",
            "score", "score_details", "truth_annotations", "ground_truths", "blog_post_id", "error_message",
        )
        read_only_fields = fields

    def get_blog_post_id(self, obj):
        # related_name is game_post; absent unless user explicitly chose to publish
        return getattr(getattr(obj, "game_post", None), "pk", None)
