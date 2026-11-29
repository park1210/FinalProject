from io import BytesIO
from tempfile import TemporaryDirectory
from django.conf import settings
from django.contrib.auth import get_user_model
from django.core.files.uploadedfile import SimpleUploadedFile
from django.test import TestCase, override_settings
from PIL import Image
from rest_framework.authtoken.models import Token
from rest_framework.test import APIClient
from blog.models import Post
from .models import GameSession


def picture(name):
    buf = BytesIO()
    Image.new('RGB', (32, 32), 'red').save(buf, format='PNG')
    return SimpleUploadedFile(name, buf.getvalue(), content_type='image/png')


class GameAPITests(TestCase):
    def setUp(self):
        self.tmp = TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.media_override = override_settings(MEDIA_ROOT=self.tmp.name)
        self.media_override.enable()
        self.addCleanup(self.media_override.disable)
        User = get_user_model()
        self.player = User.objects.create_user(username='player', password='unused')
        self.other = User.objects.create_user(username='other', password='unused')
        self.worker = User.objects.create_user(username='worker', password='unused', is_staff=True)
        self.player_api = self.api(self.player)
        self.other_api = self.api(self.other)
        self.worker_api = self.api(self.worker)

    @staticmethod
    def api(user):
        client = APIClient()
        client.credentials(HTTP_AUTHORIZATION='Token ' + Token.objects.create(user=user).key)
        return client

    def create(self):
        res = self.player_api.post('/api/game/', {
            'before_image': picture('before.png'), 'after_image': picture('after.png'),
        }, format='multipart')
        self.assertEqual(res.status_code, 201, res.data)
        self.assertEqual(res.data['status'], 'DRAFT')
        return res.data['id']

    def ground_truth(self, game_id, publish=True):
        return self.player_api.post(f'/api/game/{game_id}/ground-truth/', {
            'items': [{'class_name': 'cell phone', 'change_type': 'REMOVED', 'count': 1}],
            'publish_to_blog': publish,
        }, format='json')

    def test_end_to_end_published(self):
        game_id = self.create()
        self.assertEqual(self.worker_api.post('/api/game/worker/claim/').status_code, 204)
        self.assertEqual(self.other_api.get(f'/api/game/{game_id}/').status_code, 404)
        self.assertEqual(self.ground_truth(game_id).status_code, 200)
        self.assertEqual(self.ground_truth(game_id).status_code, 409)
        claim = self.worker_api.post('/api/game/worker/claim/')
        self.assertEqual(claim.status_code, 200, claim.data)
        self.assertEqual(str(claim.data['id']), str(game_id))
        response = self.worker_api.get(claim.data['before_download'])
        try:
            self.assertEqual(response.status_code, 200)
        finally:
            response.close()
        self.assertEqual(self.other_api.get(claim.data['before_download']).status_code, 403)
        completion = self.worker_api.post(f'/api/game/worker/{game_id}/complete/', {
            'before_counts': {'cell phone': 1}, 'after_counts': {},
            'difference': {'added': {}, 'removed': {'cell phone': 1}},
        }, format='json')
        self.assertEqual(completion.status_code, 200, completion.data)
        self.assertEqual(completion.data['score'], 0)
        game = GameSession.objects.get(pk=game_id)
        self.assertEqual(game.status, 'COMPLETED')
        self.assertEqual(game.play_number, 1)
        self.assertEqual(Post.objects.filter(game=game).count(), 1)
        self.assertEqual(self.player_api.get(f'/api/game/{game_id}/').data['blog_post_id'], Post.objects.get(game=game).pk)

    def test_missed_change_100_points_and_private(self):
        game_id = self.create()
        self.assertEqual(self.ground_truth(game_id, publish=False).status_code, 200)
        self.worker_api.post('/api/game/worker/claim/')
        r = self.worker_api.post(f'/api/game/worker/{game_id}/complete/', {
            'before_counts': {}, 'after_counts': {}, 'difference': {'added': {}, 'removed': {}},
        }, format='json')
        self.assertEqual(r.status_code, 200)
        self.assertEqual(r.data['score'], 100)
        self.assertEqual(Post.objects.filter(game_id=game_id).count(), 0)

    def test_invalid_class_and_no_permission(self):
        game_id = self.create()
        invalid = self.player_api.post(f'/api/game/{game_id}/ground-truth/', {
            'items': [{'class_name': 'airpods', 'change_type': 'ADDED', 'count': 1}],
            'publish_to_blog': True,
        }, format='json')
        self.assertEqual(invalid.status_code, 400)
        self.assertEqual(self.other_api.post(f'/api/game/{game_id}/ground-truth/', {
            'items': [{'class_name': 'bottle', 'change_type': 'ADDED', 'count': 1}],
            'publish_to_blog': True,
        }, format='json').status_code, 404)
        self.assertEqual(APIClient().get('/api/game/').status_code, 401)
