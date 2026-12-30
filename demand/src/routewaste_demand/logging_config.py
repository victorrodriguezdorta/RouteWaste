"""Logging to stderr as text or JSON, with the plan being processed in every record."""

from __future__ import annotations

import contextlib
import contextvars
import json
import logging
import sys
from datetime import datetime, timezone

_PLAN_ID = contextvars.ContextVar("plan_id", default=None)
TEXT_FORMAT = "%(asctime)s %(levelname)-5s [%(name)s] plan=%(plan_id)s worker=%(worker)s %(message)s"
NO_PLAN = "-"


class _ContextFilter(logging.Filter):
    def __init__(self, worker: str) -> None:
        super().__init__()
        self.worker = worker

    def filter(self, record: logging.LogRecord) -> bool:
        record.plan_id = _PLAN_ID.get() or NO_PLAN
        record.worker = self.worker
        return True


class _JsonFormatter(logging.Formatter):
    def format(self, record: logging.LogRecord) -> str:
        document = {
            "timestamp": datetime.fromtimestamp(record.created, tz=timezone.utc).isoformat(),
            "level": record.levelname,
            "logger": record.name,
            "message": record.getMessage(),
            "worker": getattr(record, "worker", None),
        }
        plan_id = getattr(record, "plan_id", NO_PLAN)
        if plan_id != NO_PLAN:
            document["planId"] = plan_id
        if record.exc_info:
            document["exception"] = self.formatException(record.exc_info)
        return json.dumps(document, ensure_ascii=False)


def configure_logging(log_format: str, worker: str, level: int = logging.INFO) -> None:
    """Sends the logs to stderr (stdout stays for the JSON of the command-line tool)."""
    handler = logging.StreamHandler(sys.stderr)
    handler.addFilter(_ContextFilter(worker))
    handler.setFormatter(_JsonFormatter() if log_format == "json" else logging.Formatter(TEXT_FORMAT))
    root = logging.getLogger()
    root.handlers[:] = [handler]
    root.setLevel(level)
    logging.getLogger("pika").setLevel(logging.WARNING)


@contextlib.contextmanager
def plan_context(plan_id):
    """Adds the plan to the records logged inside the block."""
    if isinstance(plan_id, (bytes, bytearray)):
        plan_id = plan_id.decode(errors="replace")
    token = _PLAN_ID.set(plan_id)
    try:
        yield
    finally:
        _PLAN_ID.reset(token)
