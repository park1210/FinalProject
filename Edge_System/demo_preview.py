"""Optional Windows demo viewer for the actual images analysed by the worker.

Opens only when `game_worker.py --preview` is used. Requires GUI OpenCV.
Displays actual downloaded images and the real YOLO bounding-box results.
"""

from pathlib import Path


def show_preview(before_path, after_path, before_detections, after_detections,
                 demo_id, seconds=12):
    try:
        import cv2
        import numpy as np
    except ImportError as exc:
        raise RuntimeError('Preview requires: pip install opencv-python') from exc

    def panel(path, detections, heading):
        image = cv2.imread(str(Path(path)))
        if image is None:
            raise RuntimeError(f'Cannot read preview image: {path}')
        height, width = image.shape[:2]
        for item in detections:
            box = item.get('bbox')
            if not isinstance(box, list) or len(box) != 4:
                continue
            x1, y1, x2, y2 = box
            p1 = (int(x1 * width), int(y1 * height))
            p2 = (int(x2 * width), int(y2 * height))
            cv2.rectangle(image, p1, p2, (0, 220, 40), 3)
            name = str(item.get('class_name', 'object'))
            confidence = float(item.get('confidence', 0.0))
            label = f'{name} {confidence:.2f}'
            label_y = max(18, p1[1] - 7)
            cv2.putText(image, label, (max(0, p1[0]), label_y),
                        cv2.FONT_HERSHEY_SIMPLEX, .65, (0, 0, 0), 4, cv2.LINE_AA)
            cv2.putText(image, label, (max(0, p1[0]), label_y),
                        cv2.FONT_HERSHEY_SIMPLEX, .65, (0, 255, 255), 2, cv2.LINE_AA)
        scale = min(560.0 / width, 650.0 / height, 1.0)
        image = cv2.resize(image, (max(1, int(width * scale)),
                                   max(1, int(height * scale))))
        header = np.full((54, image.shape[1], 3), (31, 37, 53), dtype=np.uint8)
        cv2.putText(header, heading, (12, 34), cv2.FONT_HERSHEY_SIMPLEX,
                    .8, (255, 255, 255), 2, cv2.LINE_AA)
        return np.vstack((header, image))

    left = panel(before_path, before_detections, 'BEFORE - YOLOv5')
    right = panel(after_path, after_detections, 'AFTER - YOLOv5')
    height = max(left.shape[0], right.shape[0])

    def pad(image):
        return cv2.copyMakeBorder(image, 0, height - image.shape[0], 0, 0,
                                  cv2.BORDER_CONSTANT, value=(31, 37, 53))

    separator = np.full((height, 10, 3), (80, 80, 80), dtype=np.uint8)
    content = np.hstack((pad(left), separator, pad(right)))
    banner = np.full((65, content.shape[1], 3), (31, 37, 53), dtype=np.uint8)
    cv2.putText(banner, f'Beat the YOLO | {demo_id}', (14, 42),
                cv2.FONT_HERSHEY_SIMPLEX, 1.0, (0, 245, 255), 2, cv2.LINE_AA)
    canvas = np.vstack((banner, content))
    name = f'Beat the YOLO | {demo_id}'
    try:
        cv2.imshow(name, canvas)
        cv2.waitKey(max(1, int(seconds * 1000)))
    finally:
        cv2.destroyWindow(name)
