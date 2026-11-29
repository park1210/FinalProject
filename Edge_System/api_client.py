import os
from pathlib import Path
from urllib.parse import urljoin, urlparse

import requests
from dotenv import load_dotenv

load_dotenv(Path(__file__).resolve().parent / ".env", override=False)


class GameAPIError(RuntimeError):
    pass


class GameAPIClient:
    def __init__(self, base_url=None, token=None, timeout=30):
        self.base_url = (base_url or os.getenv("GAME_API_BASE_URL", "http://127.0.0.1:8000")).rstrip("/") + "/"
        self.token = token or os.getenv("GAME_WORKER_TOKEN")
        if not self.token:
            raise ValueError("GAME_WORKER_TOKEN is required")
        self.timeout = timeout
        self.session = requests.Session()
        self.session.headers.update({"Authorization": f"Token {self.token}"})

    def _url(self, path):
        parsed = urlparse(path)
        if parsed.scheme or parsed.netloc or not path.startswith("/api/game/worker/"):
            raise GameAPIError("Invalid worker API path")
        return urljoin(self.base_url, path.lstrip("/"))

    def _request(self, method, path, **kwargs):
        try:
            response = self.session.request(method, self._url(path), timeout=self.timeout, **kwargs)
            response.raise_for_status()
            return response
        except requests.RequestException as exc:
            raise GameAPIError(f"API request failed: {exc}") from exc

    def claim(self):
        with self._request("POST", "/api/game/worker/claim/") as response:
            return None if response.status_code == 204 else response.json()

    def download(self, relative_url, target_path):
        path = Path(target_path)
        path.parent.mkdir(parents=True, exist_ok=True)
        try:
            with self._request("GET", relative_url, stream=True) as response:
                with path.open("wb") as output:
                    for chunk in response.iter_content(chunk_size=65536):
                        if chunk:
                            output.write(chunk)
        except Exception:
            path.unlink(missing_ok=True)
            raise
        return path

    def complete(self, game_id, before_counts, after_counts, difference,
                 before_detections=None, after_detections=None, spatial_difference=None):
        data = {
            "before_counts": before_counts, "after_counts": after_counts,
            "difference": difference,
        }
        if before_detections is not None:
            data["before_detections"] = before_detections
        if after_detections is not None:
            data["after_detections"] = after_detections
        if spatial_difference is not None:
            data["spatial_difference"] = spatial_difference
        with self._request("POST", f"/api/game/worker/{game_id}/complete/", json=data) as response:
            return response.json()

    def fail(self, game_id, message="Analysis failed"):
        with self._request("POST", f"/api/game/worker/{game_id}/fail/", json={"error_message": message}) as response:
            return response.json()
