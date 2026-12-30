"""Request handler: contract version, answers and headers, without a broker."""

from __future__ import annotations

import json

import pytest

from routewaste_demand.adapter.json_codec import decode_request
from routewaste_demand.domain.model import DemandRequestError
from routewaste_demand.domain.voronoi_demand import VoronoiDemandPredictor
from routewaste_demand.messaging import topology
from routewaste_demand.messaging.request_handler import DemandRequestHandler

from conftest import cell_centre, square_grid

PLAN_ID = "0b7c8f62-2d0f-4f43-9d3a-5f1f2c3d4e5f"
WORKER = "demand-worker-test"
NOW_NANOS = 1_798_538_944_000_000_000


def handler() -> DemandRequestHandler:
    return DemandRequestHandler(VoronoiDemandPredictor(square_grid(2, 2)), WORKER, clock=lambda: NOW_NANOS)


def request_body(**overrides) -> bytes:
    longitude, latitude = cell_centre(0, 0)
    document = {
        "radiusMeters": 500,
        "containers": [{"id": "c-1", "name": "C 1", "wasteType": "RESIDUAL", "capacityLiters": 1000,
                        "latitude": latitude, "longitude": longitude}],
    }
    document.update(overrides)
    return json.dumps(document).encode()


def request_headers(version=topology.CONTRACT_VERSION) -> dict:
    headers = {topology.HEADER_PLAN_ID: PLAN_ID, "routewaste-runner": "rabbitmq", "x-delivery-count": 1}
    if version is not None:
        headers[topology.HEADER_CONTRACT_VERSION] = version
    return headers


def test_a_valid_request_is_completed():
    outcome = handler().handle(request_body(), request_headers())

    assert outcome.message_type == topology.TYPE_COMPLETED
    assert outcome.content_type == topology.CONTENT_TYPE_JSON
    answer = json.loads(outcome.body)
    assert answer["containers"][0]["population"] == pytest.approx(400)
    assert answer["executionMetrics"]["predictMillis"] == 0


def test_answers_copy_the_request_headers_and_add_the_worker_ones():
    headers = handler().handle(request_body(), request_headers()).headers

    assert headers[topology.HEADER_PLAN_ID] == PLAN_ID
    assert headers["routewaste-runner"] == "rabbitmq"
    assert "x-delivery-count" not in headers
    assert headers[topology.HEADER_DEMAND_WORKER] == WORKER
    assert headers[topology.HEADER_DEMAND_STARTED_AT] == NOW_NANOS // 1000
    assert headers[topology.HEADER_CONTRACT_VERSION] == topology.CONTRACT_VERSION


@pytest.mark.parametrize("version", ["1", b"1", 1])
def test_the_version_may_arrive_as_text_or_number(version):
    assert handler().handle(request_body(), request_headers(version)).message_type == topology.TYPE_COMPLETED


@pytest.mark.parametrize("version, received", [(2, "2"), (None, "none")])
def test_other_contract_versions_are_rejected(version, received):
    outcome = handler().handle(request_body(), request_headers(version))

    assert outcome.message_type == topology.TYPE_FAILED
    assert outcome.content_type == topology.CONTENT_TYPE_TEXT
    assert f"unsupported contract version {received}" in outcome.body.decode()


def test_an_invalid_request_fails_with_the_reason():
    outcome = handler().handle(request_body(radiusMeters=-1), request_headers())

    assert outcome.message_type == topology.TYPE_FAILED
    assert outcome.body.decode().startswith("Demand prediction failed: radiusMeters")


def test_a_body_that_is_not_json_fails():
    outcome = handler().handle(b"{not json", request_headers())

    assert "not valid JSON" in outcome.body.decode()


def test_unexpected_errors_fail_with_a_bounded_reason():
    class BrokenPredictor:
        grid = None

        def predict(self, request):
            raise RuntimeError("x" * 5000)

    outcome = DemandRequestHandler(BrokenPredictor(), WORKER).handle(request_body(), request_headers())

    assert outcome.message_type == topology.TYPE_FAILED
    assert len(outcome.body.decode()) == topology.MAX_FAILURE_LENGTH
    assert outcome.body.decode().startswith("Demand prediction failed: RuntimeError")


@pytest.mark.parametrize("body, message", [
    ({"containers": []}, "radiusMeters is required"),
    ({"radiusMeters": "300", "containers": []}, "must be a number"),
    ({"radiusMeters": 300, "containers": {}}, "containers must be an array"),
    ({"radiusMeters": 300, "containers": []}, "at least one container"),
    ({"radiusMeters": 300, "cellSubdivisions": 1.5, "containers": []}, "cellSubdivisions must be an integer"),
    ({"radiusMeters": 300, "containers": [{"id": "a"}]}, "containers[0].capacityLiters is required"),
    ({"radiusMeters": 300, "litersPerInhabitantPerDay": {"RESIDUAL": 4}, "containers": []},
     "litersPerInhabitantPerDay must be a number"),
])
def test_the_codec_explains_invalid_requests(body, message):
    with pytest.raises(DemandRequestError) as error:
        decode_request(json.dumps(body))
    assert message in str(error.value)
