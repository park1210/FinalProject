from collections import Counter
from pathlib import Path

import torch


class ImageDetector:
    """Load pretrained YOLOv5 once and expose counts plus bounding boxes."""

    def __init__(self, device="cpu", confidence=0.25):
        self.model = torch.hub.load(
            "ultralytics/yolov5", "yolov5s",
            pretrained=True, trust_repo=True,
        )
        self.model.to(device)
        self.model.eval()
        self.model.conf = confidence

    def detect_details(self, image_path):
        image_path = Path(image_path)
        if not image_path.is_file():
            raise FileNotFoundError(f"Image not found: {image_path}")

        results = self.model(str(image_path))
        detections = []
        # xyxyn is normalized [x1, y1, x2, y2, confidence, class_id].
        for row in results.xyxyn[0].detach().cpu().tolist():
            x1, y1, x2, y2, confidence, class_id = row[:6]
            cls = int(class_id)
            detections.append({
                "class_id": cls,
                "class_name": self.model.names[cls],
                "bbox": [round(float(v), 6) for v in (x1, y1, x2, y2)],
                "confidence": round(float(confidence), 6),
            })
        return detections

    @staticmethod
    def count_detections(detections):
        return dict(Counter(d["class_name"] for d in detections))

    def detect(self, image_path):
        """Backward-compatible class count interface used by test_pair.py."""
        return self.count_detections(self.detect_details(image_path))


if __name__ == "__main__":
    import argparse
    import json

    parser = argparse.ArgumentParser()
    parser.add_argument("--image", required=True)
    parser.add_argument("--device", default="cpu")
    args = parser.parse_args()

    detector = ImageDetector(device=args.device)
    details = detector.detect_details(args.image)
    print(json.dumps({
        "detections": details,
        "counts": detector.count_detections(details),
    }, ensure_ascii=False, indent=2))
