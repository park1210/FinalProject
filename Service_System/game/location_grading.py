"""Location-aware, conservative game grading. Boxes are normalized xyxy."""
from collections import Counter
from math import hypot

MATCH_IOU = 0.30
MATCH_DISTANCE = 0.10
HIT_IOU = 0.30


def iou(a, b):
    ix1, iy1 = max(a[0], b[0]), max(a[1], b[1])
    ix2, iy2 = min(a[2], b[2]), min(a[3], b[3])
    intersection = max(0, ix2 - ix1) * max(0, iy2 - iy1)
    aa = (a[2] - a[0]) * (a[3] - a[1]); bb = (b[2] - b[0]) * (b[3] - b[1])
    union = aa + bb - intersection
    return intersection / union if union else 0


def distance(a, b):
    return hypot((a[0]+a[2]-b[0]-b[2])/2, (a[1]+a[3]-b[1]-b[3])/2)


def spatial_changes(before, after):
    """One-to-one same-class matching. Unmatched locations are REMOVE/ADD.

    Large moves are intentionally represented as REMOVE(old)+ADD(new), not
    identity-tracked MOVED. Fixed camera/aligned photos are prerequisites.
    """
    edges = []
    for i, b in enumerate(before):
        for j, a in enumerate(after):
            if b['class_name'] != a['class_name']:
                continue
            overlap, dist = iou(b['bbox'], a['bbox']), distance(b['bbox'], a['bbox'])
            if overlap >= MATCH_IOU or dist <= MATCH_DISTANCE:
                edges.append((overlap, -dist, i, j))
    used_b, used_a = set(), set()
    for _, _, i, j in sorted(edges, reverse=True):
        if i not in used_b and j not in used_a:
            used_b.add(i); used_a.add(j)
    return {
        'removed': [b for i, b in enumerate(before) if i not in used_b],
        'added': [a for i, a in enumerate(after) if i not in used_a],
    }


def location_score(annotation, prediction):
    truth = spatial_changes(annotation['before'], annotation['after'])
    predicted = {'added': prediction['added'], 'removed': prediction['removed']}
    truth_items = [(side, item) for side in ('added', 'removed') for item in truth[side]]
    predicted_items = [(side, item) for side in ('added', 'removed') for item in predicted[side]]
    possible = []
    for ti, (ts, t) in enumerate(truth_items):
        for pi, (ps, p) in enumerate(predicted_items):
            if ts != ps or t['class_name'] != p['class_name']:
                continue
            overlap = iou(t['bbox'], p['bbox'])
            if overlap >= HIT_IOU:
                possible.append((overlap, ti, pi))
    used_t, used_p = set(), set()
    for _, ti, pi in sorted(possible, reverse=True):
        if ti not in used_t and pi not in used_p:
            used_t.add(ti); used_p.add(pi)
    total = len(truth_items)
    if total == 0:
        raise ValueError('No location changes in ground truth')
    missed = total - len(used_t)
    return {
        'score': round(100 * missed / total),
        'details': {
            'grading_mode': 'SPATIAL_BBOX_V1',
            'truth_units': total, 'matched_units': len(used_t),
            'missed_units': missed, 'false_positive_units': len(predicted_items)-len(used_p),
            'winner': 'AI' if missed == 0 else 'USER',
            'truth_changes': truth,
            'match_iou_threshold': HIT_IOU,
            'note': 'Large movements count as removal at old location plus addition at new location.'
        }
    }


def counts_from_changes(changes):
    return {side: dict(Counter(x['class_name'] for x in changes[side])) for side in ('added', 'removed')}
