"""Validate untrusted worker JSON before saving location candidates."""

from collections import Counter
from .coco import COCO_CLASSES


def _valid_box(box):
    return (
        isinstance(box, list) and len(box) == 4
        and all(type(x) in (int, float) and 0 <= x <= 1 for x in box)
        and box[0] < box[2] and box[1] < box[3]
    )


def valid_detections(items, counts):
    if not isinstance(items, list) or len(items) > 1000:
        return False
    for item in items:
        if not isinstance(item, dict):
            return False
        class_id = item.get("class_id")
        confidence = item.get("confidence")
        if (
            type(class_id) is not int or not 0 <= class_id < len(COCO_CLASSES)
            or item.get("class_name") != COCO_CLASSES[class_id]
            or not _valid_box(item.get("bbox"))
            or type(confidence) not in (float, int) or not 0 <= confidence <= 1
        ):
            return False
    return dict(Counter(x["class_name"] for x in items)) == {k: v for k, v in counts.items() if v > 0}


def valid_spatial_result(result, before, after):
    if not isinstance(result, dict) or set(result) != {"added", "removed", "matched"}:
        return False
    if not all(isinstance(result[k], list) for k in result):
        return False
    if len(result["added"]) > len(after) or len(result["removed"]) > len(before):
        return False
    matched_before, matched_after = set(), set()
    for entry in result["matched"]:
        if not isinstance(entry, dict):
            return False
        bi, ai = entry.get("before_index"), entry.get("after_index")
        if type(bi) is not int or type(ai) is not int or not (0 <= bi < len(before)) or not (0 <= ai < len(after)):
            return False
        if bi in matched_before or ai in matched_after or before[bi]["class_id"] != after[ai]["class_id"]:
            return False
        matched_before.add(bi); matched_after.add(ai)
    expected_added = [x for i, x in enumerate(after) if i not in matched_after]
    expected_removed = [x for i, x in enumerate(before) if i not in matched_before]
    return result["added"] == expected_added and result["removed"] == expected_removed
