from rest_framework import serializers
from .models import Post


class PostSerializer(serializers.ModelSerializer):
    play_number = serializers.IntegerField(source="game.play_number", read_only=True, allow_null=True)
    score = serializers.IntegerField(source="game.score", read_only=True, allow_null=True)
    before_image = serializers.SerializerMethodField()
    after_image = serializers.SerializerMethodField()
    detections = serializers.SerializerMethodField()

    class Meta:
        model = Post
        fields = (
            "id", "author", "title", "text", "created_date", "published_date", "image",
            "play_number", "score", "before_image", "after_image", "detections",
        )
        read_only_fields = ("id", "play_number", "score", "before_image", "after_image", "detections")

    def _url(self, image):
        request = self.context.get("request")
        url = image.url if image else None
        return request.build_absolute_uri(url) if request is not None and url else url

    def get_before_image(self, obj):
        return self._url(obj.game.before_image) if obj.game_id else None

    def get_after_image(self, obj):
        return self._url(obj.game.after_image) if obj.game_id else None

    def get_detections(self, obj):
        return obj.game.difference if obj.game_id else None
