from django.test import SimpleTestCase
from .location_grading import spatial_changes, location_score


def obj(name, box):
    return {'class_name': name, 'bbox': box}


class LocationScoringTests(SimpleTestCase):
    def test_added_and_removed_automatically(self):
        before = [obj('cell phone', [0.1,0.1,0.2,0.3])]
        after = [obj('bottle', [0.6,0.2,0.8,0.7])]
        changed = spatial_changes(before, after)
        self.assertEqual(len(changed['added']), 1)
        self.assertEqual(len(changed['removed']), 1)

    def test_moved_is_remove_plus_add(self):
        before = [obj('cell phone', [0.1,0.1,0.2,0.3])]
        after = [obj('cell phone', [0.7,0.1,0.8,0.3])]
        self.assertEqual(len(spatial_changes(before,after)['added']), 1)
        self.assertEqual(len(spatial_changes(before,after)['removed']), 1)

    def test_unchanged_is_not_a_change(self):
        before = [obj('chair', [0.2,0.1,0.5,0.7])]
        changed = spatial_changes(before,before)
        self.assertFalse(changed['added'])
        self.assertFalse(changed['removed'])

    def test_missed_change_scores_100(self):
        annotations={'before':[obj('cell phone', [0.1,0.1,0.3,0.4])], 'after':[]}
        scored=location_score(annotations,{'added':[], 'removed':[]})
        self.assertEqual(scored['score'],100)
        self.assertEqual(scored['details']['grading_mode'],'SPATIAL_BBOX_V1')

    def test_correct_change_scores_zero(self):
        box=[0.1,0.1,0.3,0.4]
        annotations={'before':[obj('cell phone',box)], 'after':[]}
        scored=location_score(annotations,{'added':[], 'removed':[obj('cell phone',box)]})
        self.assertEqual(scored['score'],0)

    def test_wrong_location_is_miss(self):
        annotations={'before':[obj('cell phone',[0.1,0.1,0.3,0.3])], 'after':[]}
        scored=location_score(annotations,{'added':[], 'removed':[obj('cell phone',[0.7,0.7,0.9,0.9])]})
        self.assertEqual(scored['score'],100)
        self.assertEqual(scored['details']['false_positive_units'],1)

from io import BytesIO
from tempfile import TemporaryDirectory
from django.contrib.auth import get_user_model
from django.core.files.uploadedfile import SimpleUploadedFile
from django.test import TestCase, override_settings
from PIL import Image
from rest_framework.authtoken.models import Token
from rest_framework.test import APIClient
from .coco import COCO_CLASSES
from .models import GameSession, GroundTruth


def photo(name):
    data=BytesIO()
    Image.new('RGB',(24,24),'white').save(data,format='PNG')
    return SimpleUploadedFile(name,data.getvalue(),content_type='image/png')


class BoxAPIIntegrationTests(TestCase):
    def setUp(self):
        folder=TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        override=override_settings(MEDIA_ROOT=folder.name)
        override.enable()
        self.addCleanup(override.disable)
        User=get_user_model()
        self.owner=User.objects.create_user(username='boxowner',password='unused')
        self.worker=User.objects.create_user(username='boxworker',password='unused',is_staff=True)
        self.player_api=APIClient()
        self.worker_api=APIClient()
        self.player_api.credentials(HTTP_AUTHORIZATION='Token '+Token.objects.create(user=self.owner).key)
        self.worker_api.credentials(HTTP_AUTHORIZATION='Token '+Token.objects.create(user=self.worker).key)

    def create(self):
        r=self.player_api.post('/api/game/',{'before_image':photo('before.png'),'after_image':photo('after.png')},format='multipart')
        self.assertEqual(r.status_code,201,r.data)
        return r.data['id']

    def test_box_submission_scored_with_worker_boxes(self):
        id=self.create()
        bbox=[0.1,0.2,0.3,0.6]
        res=self.player_api.post(f'/api/game/{id}/ground-truth/boxes/',{
            'before':[{'class_name':'bottle','bbox':bbox}],
            'after':[], 'publish_to_blog':False,
        },format='json')
        self.assertEqual(res.status_code,200,res.data)
        self.assertEqual(res.data['change_summary']['removed'],{'bottle':1})
        self.assertEqual(GroundTruth.objects.filter(game_id=id).count(),1)
        self.assertEqual(self.player_api.post(f'/api/game/{id}/ground-truth/boxes/',{
            'before':[{'class_name':'bottle','bbox':bbox}], 'after':[], 'publish_to_blog':False,
        },format='json').status_code,409)
        claimed=self.worker_api.post('/api/game/worker/claim/')
        self.assertEqual(claimed.status_code,200,claimed.data)
        detected={'class_name':'bottle','class_id':COCO_CLASSES.index('bottle'),
                  'bbox':bbox,'confidence':0.9}
        done=self.worker_api.post(f'/api/game/worker/{id}/complete/',{
            'before_counts':{'bottle':1},'after_counts':{},
            'difference':{'added':{},'removed':{'bottle':1}},
            'before_detections':[detected],'after_detections':[],
            'spatial_difference':{'added':[],'removed':[detected],'matched':[]},
        },format='json')
        self.assertEqual(done.status_code,200,done.data)
        self.assertEqual(done.data['score'],0)
        self.assertEqual(done.data['score_details']['grading_mode'],'SPATIAL_BBOX_V1')
        self.assertEqual(GameSession.objects.get(pk=id).truth_annotations['before'][0]['class_name'],'bottle')

    def test_box_validation_no_change_and_permission(self):
        id=self.create()
        bbox={'class_name':'bottle','bbox':[0.1,0.1,0.3,0.3]}
        bad=self.player_api.post(f'/api/game/{id}/ground-truth/boxes/',{
            'before':[bbox], 'after':[bbox], 'publish_to_blog':False,
        },format='json')
        self.assertEqual(bad.status_code,400)
        anonymous=APIClient().post(f'/api/game/{id}/ground-truth/boxes/',{
            'before':[bbox],'after':[],'publish_to_blog':False,
        },format='json')
        self.assertEqual(anonymous.status_code,401)
