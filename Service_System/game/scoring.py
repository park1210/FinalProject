from collections import Counter


def score_game(ground_truths, difference):
    """Class/count-only grading, with optional future spatial evaluation.

    Higher score = more actual changes missed by YOLO. False positives
    are tracked separately to avoid hiding inaccuracies.
    """
    truth = Counter()
    for item in ground_truths:
        truth[(item.change_type.lower(), item.class_name)] += item.count
    if not truth:
        raise ValueError("GroundTruth cannot be empty")

    predicted = Counter()
    for side in ("added", "removed"):
        for name, count in difference.get(side, {}).items():
            predicted[(side, name)] += count

    matched = sum(min(n, predicted[k]) for k, n in truth.items())
    total = sum(truth.values())
    missed = total - matched
    false_positives = sum(max(0, n - truth[k]) for k, n in predicted.items())

    return {
        "score": round(100 * missed / total),
        "details": {
            "grading_mode": "CLASS_COUNT_ONLY",
            "truth_units": total,
            "matched_units": matched,
            "missed_units": missed,
            "false_positive_units": false_positives,
            "winner": "AI" if missed == 0 else "USER",
        },
    }
