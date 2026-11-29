"""Conservative before/after bounding-box matching for a fixed camera.

Output contains *candidates*, not confirmed real-world object changes.
The game score remains class/count-based until spatial grading is validated.
"""

from math import hypot


def _center(box):
    x1, y1, x2, y2 = box
    return ((x1 + x2) / 2, (y1 + y2) / 2)


def _iou(a, b):
    x1 = max(a[0], b[0]); y1 = max(a[1], b[1])
    x2 = min(a[2], b[2]); y2 = min(a[3], b[3])
    intersection = max(0.0, x2 - x1) * max(0.0, y2 - y1)
    aa = (a[2] - a[0]) * (a[3] - a[1])
    bb = (b[2] - b[0]) * (b[3] - b[1])
    union = aa + bb - intersection
    return intersection / union if union > 0 else 0.0


def _valid(item):
    if not isinstance(item, dict):
        return False
    box = item.get("bbox")
    return (
        isinstance(item.get("class_name"), str)
        and bool(item["class_name"])
        and isinstance(item.get("class_id"), int)
        and 0 <= item["class_id"] <= 79
        and isinstance(box, list) and len(box) == 4
        and all(type(v) in (int, float) and 0 <= v <= 1 for v in box)
        and box[0] < box[2] and box[1] < box[3]
        and type(item.get("confidence")) in (int, float)
        and 0 <= item["confidence"] <= 1
    )


def compare_positions(before, after, iou_threshold=0.3, distance_threshold=0.10):
    """Greedily match same-class detections by overlap/center distance.

    Remaining BEFORE detections are REMOVED candidates; remaining AFTER
    detections are ADDED candidates. Each detection can match at most once.
    """
    if not all(_valid(d) for d in before + after):
        raise ValueError("Invalid normalized detection payload")

    candidates = []
    for bi, b in enumerate(before):
        for ai, a in enumerate(after):
            if b["class_id"] != a["class_id"]:
                continue
            overlap = _iou(b["bbox"], a["bbox"])
            bc, ac = _center(b["bbox"]), _center(a["bbox"])
            distance = hypot(bc[0] - ac[0], bc[1] - ac[1])
            if overlap >= iou_threshold or distance <= distance_threshold:
                candidates.append((overlap, -distance, bi, ai))

    used_before, used_after = set(), set()
    matched = []
    for overlap, negative_distance, bi, ai in sorted(candidates, reverse=True):
        if bi in used_before or ai in used_after:
            continue
        used_before.add(bi); used_after.add(ai)
        matched.append({"before_index": bi, "after_index": ai,
                        "iou": round(overlap, 4),
                        "center_distance": round(-negative_distance, 4)})

    removed = [before[i] for i in range(len(before)) if i not in used_before]
    added = [after[i] for i in range(len(after)) if i not in used_after]
    return {"added": added, "removed": removed, "matched": matched}
