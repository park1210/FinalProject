import argparse
import logging
import time
from pathlib import Path
from tempfile import TemporaryDirectory

from api_client import GameAPIClient, GameAPIError
from difference_analyzer import DifferenceAnalyzer
from image_detector import ImageDetector
from spatial_analyzer import compare_positions
from demo_preview import show_preview

LOGGER = logging.getLogger("game_worker")


def process_job(api, detector, job, preview=False, preview_seconds=12):
    game_id = job["id"]
    demo_id = job.get("demo_id") or game_id
    LOGGER.info("Processing %s (UUID: %s)", demo_id, game_id)
    with TemporaryDirectory(prefix="game_worker_") as temporary:
        root = Path(temporary)
        before_path = api.download(job["before_download"], root / "before.jpg")
        after_path = api.download(job["after_download"], root / "after.jpg")
        before_detections = detector.detect_details(before_path)
        after_detections = detector.detect_details(after_path)
        before_counts = detector.count_detections(before_detections)
        after_counts = detector.count_detections(after_detections)
        difference = DifferenceAnalyzer.compare(before_counts, after_counts)
        spatial = compare_positions(before_detections, after_detections)
        api.complete(
            game_id, before_counts, after_counts, difference,
            before_detections=before_detections,
            after_detections=after_detections,
            spatial_difference=spatial,
        )
        LOGGER.info("Completed %s (UUID: %s): counts=%s spatial=%s", demo_id,
                    game_id, difference, {k: len(v) for k, v in spatial.items()})
        if preview:
            # Visualization happens AFTER successful completion. A GUI failure must
            # never turn an already completed game into a failed one.
            try:
                show_preview(before_path, after_path, before_detections,
                             after_detections, demo_id, seconds=preview_seconds)
            except Exception as exc:
                LOGGER.warning("Preview unavailable for %s: %s", demo_id, exc)


def main():
    parser = argparse.ArgumentParser(description="YOLOv5 game analysis worker")
    parser.add_argument("--device", default="cpu")
    parser.add_argument("--interval", type=float, default=3.0)
    parser.add_argument("--once", action="store_true")
    parser.add_argument("--preview", action="store_true",
                        help="Show downloaded Before/After images with YOLO bounding boxes")
    parser.add_argument("--preview-seconds", type=float, default=12.0,
                        help="How long to show each game preview (default: 12)")
    args = parser.parse_args()

    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    api = GameAPIClient()
    detector = ImageDetector(device=args.device)
    LOGGER.info("Worker started")
    while True:
        try:
            job = api.claim()
        except (GameAPIError, ValueError) as exc:
            LOGGER.error("Claim failed: %s", exc)
            if args.once:
                raise
            time.sleep(max(args.interval, 1))
            continue
        if job is None:
            if args.once:
                LOGGER.info("No READY games")
                break
            time.sleep(max(args.interval, 1))
            continue
        try:
            process_job(api, detector, job, preview=args.preview,
                        preview_seconds=args.preview_seconds)
        except Exception:
            LOGGER.exception("Analysis failed for game %s", job["id"])
            try:
                api.fail(job["id"], "Edge inference failed")
            except GameAPIError:
                LOGGER.exception("Failed to report error; recovery may be required")
            if args.once:
                raise
        if args.once:
            break


if __name__ == "__main__":
    main()
