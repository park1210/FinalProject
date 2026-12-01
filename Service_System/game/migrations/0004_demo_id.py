from django.db import migrations, models


def backfill_demo_ids(apps, schema_editor):
    GameSession = apps.get_model('game', 'GameSession')
    # These are demonstration labels, never authoritative identifiers.
    for game in GameSession.objects.filter(demo_id='', play_number__isnull=False).iterator():
        game.demo_id = f'BTY-5460-{game.play_number:03d}'
        game.save(update_fields=['demo_id'])


def clear_backfill(apps, schema_editor):
    # Do not remove labels on rollback: data can be preserved safely.
    pass


class Migration(migrations.Migration):
    dependencies = [('game', '0003_truth_annotations')]
    operations = [
        migrations.AddField(
            model_name='gamesession',
            name='demo_id',
            field=models.CharField(max_length=40, blank=True, default=''),
        ),
        migrations.RunPython(backfill_demo_ids, clear_backfill),
    ]
