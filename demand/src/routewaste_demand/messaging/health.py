"""HTTP health endpoints for the Docker healthcheck: ``/health/live`` and ``/health/ready``."""

from __future__ import annotations

import logging
import threading
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

LOGGER = logging.getLogger(__name__)
LIVE_PATH = "/health/live"
READY_PATH = "/health/ready"
BIND_ADDRESS = "0.0.0.0"
CONTENT_TYPE = "application/json"
UP = b'{"status":"UP"}'
DOWN = b'{"status":"DOWN"}'


class WorkerHealth:
    """Readiness flag shared by the worker and the health server."""

    def __init__(self) -> None:
        self._ready = threading.Event()

    @property
    def ready(self) -> bool:
        """True while the worker is connected and consuming requests."""
        return self._ready.is_set()

    def mark_ready(self) -> None:
        """The worker is consuming."""
        self._ready.set()

    def mark_not_ready(self) -> None:
        """The worker lost the broker or is stopping."""
        self._ready.clear()


class HealthServer:
    """Small HTTP server running in a daemon thread."""

    def __init__(self, health: WorkerHealth, port: int) -> None:
        self.health = health
        self.port = port
        self._server: ThreadingHTTPServer | None = None

    def start(self) -> None:
        """Starts serving in the background."""
        health = self.health

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self) -> None:  # noqa: N802 - http.server API
                if self.path == LIVE_PATH:
                    self._answer(HTTPStatus.OK, UP)
                elif self.path == READY_PATH:
                    ready = health.ready
                    self._answer(HTTPStatus.OK if ready else HTTPStatus.SERVICE_UNAVAILABLE, UP if ready else DOWN)
                else:
                    self._answer(HTTPStatus.NOT_FOUND, DOWN)

            def _answer(self, status: HTTPStatus, body: bytes) -> None:
                self.send_response(status)
                self.send_header("Content-Type", CONTENT_TYPE)
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, format: str, *args) -> None:  # noqa: A002 - http.server API
                return

        self._server = ThreadingHTTPServer((BIND_ADDRESS, self.port), Handler)
        thread = threading.Thread(target=self._server.serve_forever, name="health", daemon=True)
        thread.start()
        LOGGER.info("Health endpoints on port %d", self.port)

    def stop(self) -> None:
        """Stops the server."""
        if self._server is not None:
            self._server.shutdown()
            self._server = None
