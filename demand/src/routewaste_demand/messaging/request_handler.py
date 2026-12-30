"""Turns one ``demand.request`` into its ``demand.completed`` or ``demand.failed`` answer.

It knows nothing about the broker, so it is tested without one (``tests/test_request_handler.py``).
"""

from __future__ import annotations

import logging
import time
from dataclasses import dataclass
from typing import Callable, Mapping

from ..adapter.json_codec import decode_request, encode_prediction
from ..domain.model import DemandRequestError
from ..domain.voronoi_demand import VoronoiDemandPredictor
from . import topology

LOGGER = logging.getLogger(__name__)
NANOS_PER_MICRO = 1_000
NANOS_PER_MILLI = 1_000_000
ELLIPSIS = "..."

UNSUPPORTED_VERSION = (
    "Demand prediction failed: unsupported contract version {received} "
    "(this worker supports version {supported})"
)
MISSING_VERSION = "none"
INVALID_REQUEST = "Demand prediction failed: {reason}"
UNEXPECTED_ERROR = "Demand prediction failed: {kind}: {reason}"


@dataclass(frozen=True)
class HandlerOutcome:
    """Message to publish on ``demand.results``."""

    message_type: str
    body: bytes
    content_type: str
    headers: dict


class DemandRequestHandler:
    """Checks the contract version, predicts the demand and builds the answer."""

    def __init__(
        self,
        predictor: VoronoiDemandPredictor,
        worker_name: str,
        clock: Callable[[], int] = time.time_ns,
    ) -> None:
        self.predictor = predictor
        self.worker_name = worker_name
        self.clock = clock

    def handle(self, body: bytes, headers: Mapping | None) -> HandlerOutcome:
        """Answers one request. Never raises: every error becomes a ``demand.failed`` message."""
        request_headers = dict(headers or {})
        started_at = self.clock()
        version = request_headers.get(topology.HEADER_CONTRACT_VERSION)
        if not topology.is_supported_contract_version(version):
            received = MISSING_VERSION if version is None else str(version).strip()
            LOGGER.warning("Rejecting demand request with contract version %s", received)
            return self._failed(request_headers, started_at, UNSUPPORTED_VERSION.format(
                received=received, supported=topology.CONTRACT_VERSION))
        try:
            request = decode_request(body)
            prediction = self.predictor.predict(request)
            finished_at = self.clock()
            answer = encode_prediction(
                prediction, self.predictor.grid, (finished_at - started_at) // NANOS_PER_MILLI
            )
        except DemandRequestError as error:
            LOGGER.warning("Invalid demand request: %s", error)
            return self._failed(request_headers, started_at, INVALID_REQUEST.format(reason=error))
        except Exception as error:  # noqa: BLE001 - any error must reach the back-end as a failure
            LOGGER.exception("Demand prediction failed")
            return self._failed(request_headers, started_at, UNEXPECTED_ERROR.format(
                kind=type(error).__name__, reason=error))
        LOGGER.info(
            "Demand predicted for %d containers in %d ms (%d bytes)",
            len(prediction.containers), (finished_at - started_at) // NANOS_PER_MILLI, len(answer),
        )
        return HandlerOutcome(
            message_type=topology.TYPE_COMPLETED,
            body=answer,
            content_type=topology.CONTENT_TYPE_JSON,
            headers=self._result_headers(request_headers, started_at, finished_at),
        )

    def _failed(self, request_headers: dict, started_at: int, reason: str) -> HandlerOutcome:
        if len(reason) > topology.MAX_FAILURE_LENGTH:
            reason = reason[: topology.MAX_FAILURE_LENGTH - len(ELLIPSIS)] + ELLIPSIS
        return HandlerOutcome(
            message_type=topology.TYPE_FAILED,
            body=reason.encode(topology.CONTENT_ENCODING),
            content_type=topology.CONTENT_TYPE_TEXT,
            headers=self._result_headers(request_headers, started_at, self.clock()),
        )

    def _result_headers(self, request_headers: dict, started_at: int, finished_at: int) -> dict:
        """Request headers (except the broker ones), so the back-end keeps no state, plus ours."""
        headers = {
            name: value
            for name, value in request_headers.items()
            if not str(name).startswith(topology.BROKER_HEADER_PREFIX)
        }
        headers[topology.HEADER_CONTRACT_VERSION] = topology.CONTRACT_VERSION
        headers[topology.HEADER_DEMAND_WORKER] = self.worker_name
        headers[topology.HEADER_DEMAND_STARTED_AT] = started_at // NANOS_PER_MICRO
        headers[topology.HEADER_DEMAND_FINISHED_AT] = finished_at // NANOS_PER_MICRO
        return headers
