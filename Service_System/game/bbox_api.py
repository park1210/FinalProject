"""API for image-by-image manual box annotations, keeping old ground truth API."""
from django.db import transaction
from django.shortcuts import get_object_or_404
from rest_framework import serializers, status
from rest_framework.authentication import TokenAuthentication
from rest_framework.decorators import api_view, authentication_classes, permission_classes
from rest_framework.permissions import IsAuthenticated
from rest_framework.response import Response
from .coco import COCO_CLASS_SET
from .models import GameSession, GroundTruth
from .location_grading import spatial_changes, counts_from_changes


class BoxSerializer(serializers.Serializer):
    class_name = serializers.ChoiceField(choices=sorted(COCO_CLASS_SET))
    bbox = serializers.ListField(child=serializers.FloatField(min_value=0.0, max_value=1.0), min_length=4, max_length=4)

    def validate_bbox(self, box):
        if box[0] >= box[2] or box[1] >= box[3]:
            raise serializers.ValidationError('Expected normalized xyxy with positive area')
        return box


class AnnotationSerializer(serializers.Serializer):
    before = BoxSerializer(many=True, allow_empty=True, max_length=100)
    after = BoxSerializer(many=True, allow_empty=True, max_length=100)
    publish_to_blog = serializers.BooleanField()

    def validate(self, attrs):
        if not attrs['before'] and not attrs['after']:
            raise serializers.ValidationError('Annotate at least one object')
        changes = spatial_changes(attrs['before'], attrs['after'])
        if not changes['added'] and not changes['removed']:
            raise serializers.ValidationError('No spatial change found. Move/add/remove an object or adjust annotations.')
        return attrs


@api_view(['POST'])
@authentication_classes([TokenAuthentication])
@permission_classes([IsAuthenticated])
def submit_boxes(request, pk):
    data = AnnotationSerializer(data=request.data)
    data.is_valid(raise_exception=True)
    with transaction.atomic():
        game = get_object_or_404(GameSession.objects.select_for_update(), pk=pk, owner=request.user)
        if game.status != GameSession.Status.DRAFT:
            return Response({'detail': 'Ground truth already locked'}, status=status.HTTP_409_CONFLICT)
        annotation = {side: data.validated_data[side] for side in ('before', 'after')}
        changes = spatial_changes(annotation['before'], annotation['after'])
        # Legacy summary records keep existing READY worker claim and history compatible.
        for side, counts in counts_from_changes(changes).items():
            for klass, count in counts.items():
                GroundTruth.objects.create(game=game, class_name=klass, change_type=side.upper(), count=count)
        game.truth_annotations = annotation
        game.publish_to_blog = data.validated_data['publish_to_blog']
        game.status = GameSession.Status.READY
        game.save(update_fields=['truth_annotations', 'publish_to_blog', 'status'])
    return Response({'id': str(game.pk), 'status': game.status,
                     'change_summary': counts_from_changes(changes)}, status=status.HTTP_200_OK)
