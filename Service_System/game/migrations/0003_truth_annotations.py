from django.db import migrations, models


class Migration(migrations.Migration):
    dependencies = [('game', '0002_groundtruth_playercounter_and_more')]
    operations = [migrations.AddField(
        model_name='gamesession', name='truth_annotations',
        field=models.JSONField(default=dict, blank=True),
    )]
