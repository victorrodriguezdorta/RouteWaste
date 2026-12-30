"""Contract tests against ``contract/demand-asyncapi.yaml`` and the demand JSON Schemas.

* Topology: exchanges, queues, arguments, routing keys, message types, version and headers of
  ``routewaste_demand.messaging.topology`` are the ones of the AsyncAPI document.
* Consumer: the request example (produced by the back-end) follows the request schema.
* Producer: the prediction computed for the request example follows the result schema and is the
  committed result example. ``ROUTEWASTE_CONTRACT_REGENERATE=true`` rewrites that example.
"""

from __future__ import annotations

import json
import os

import jsonschema
import pytest
import yaml

from routewaste_demand.adapter.json_codec import decode_request, prediction_to_dict
from routewaste_demand.domain.voronoi_demand import VoronoiDemandPredictor
from routewaste_demand.messaging import topology

ASYNCAPI = "demand-asyncapi.yaml"
REQUEST_SCHEMA = "schemas/demand-request.schema.json"
RESULT_SCHEMA = "schemas/demand-result.schema.json"
REQUEST_EXAMPLE = "examples/demand-request.example.json"
RESULT_EXAMPLE = "examples/demand-result.example.json"
REGENERATE_VARIABLE = "ROUTEWASTE_CONTRACT_REGENERATE"
ENCODING = "utf-8-sig"


@pytest.fixture(scope="module")
def contract(contract_dir):
    with (contract_dir / ASYNCAPI).open(encoding=ENCODING) as stream:
        return yaml.safe_load(stream)


def read_json(contract_dir, relative):
    with (contract_dir / relative).open(encoding=ENCODING) as stream:
        return json.load(stream)


def channel(contract, name):
    return contract["channels"][name]


@pytest.mark.parametrize("name, exchange, routing_key, queue, arguments", [
    ("demandRequest", topology.EXCHANGE, topology.REQUEST_ROUTING_KEY, topology.REQUEST_QUEUE,
     topology.request_queue_arguments()),
    ("demandResult", topology.EXCHANGE, topology.RESULT_ROUTING_KEY, topology.RESULT_QUEUE,
     topology.result_queue_arguments()),
    ("demandRequestDeadLetter", topology.DEAD_LETTER_EXCHANGE, topology.REQUEST_DEAD_LETTER_ROUTING_KEY,
     topology.REQUEST_DEAD_LETTER_QUEUE, topology.dead_letter_queue_arguments()),
    ("demandResultDeadLetter", topology.DEAD_LETTER_EXCHANGE, topology.RESULT_DEAD_LETTER_ROUTING_KEY,
     topology.RESULT_DEAD_LETTER_QUEUE, topology.dead_letter_queue_arguments()),
])
def test_topology_matches_the_contract(contract, name, exchange, routing_key, queue, arguments):
    declared = channel(contract, name)
    amqp_exchange = declared["bindings"]["amqp"]["exchange"]

    assert declared["address"] == routing_key
    assert amqp_exchange["name"] == exchange
    assert amqp_exchange["type"] == topology.EXCHANGE_TYPE
    assert amqp_exchange["durable"] is True
    assert declared["x-routewaste-queue"]["name"] == queue
    assert declared["x-routewaste-queue"]["arguments"] == arguments


def test_message_types_match_the_contract(contract):
    messages = contract["components"]["messages"]

    assert messages["demandRequest"]["bindings"]["amqp"]["messageType"] == topology.TYPE_REQUEST
    assert messages["demandCompleted"]["bindings"]["amqp"]["messageType"] == topology.TYPE_COMPLETED
    assert messages["demandFailed"]["bindings"]["amqp"]["messageType"] == topology.TYPE_FAILED
    assert messages["demandCompleted"]["contentType"] == topology.CONTENT_TYPE_JSON
    assert messages["demandFailed"]["contentType"] == topology.CONTENT_TYPE_TEXT
    assert messages["demandFailed"]["payload"]["maxLength"] == topology.MAX_FAILURE_LENGTH


def test_contract_version_and_headers_match(contract):
    schemas = contract["components"]["schemas"]
    request_headers = schemas["requestHeaders"]["properties"]
    result_headers = schemas["resultHeaders"]["allOf"][1]["properties"]

    assert int(contract["info"]["version"].split(".")[0]) == topology.CONTRACT_VERSION
    assert request_headers[topology.HEADER_CONTRACT_VERSION]["const"] == topology.CONTRACT_VERSION
    assert topology.HEADER_PLAN_ID in request_headers
    for header in (topology.HEADER_DEMAND_WORKER, topology.HEADER_DEMAND_STARTED_AT,
                   topology.HEADER_DEMAND_FINISHED_AT):
        assert header in result_headers


def test_the_request_example_follows_the_request_schema(contract_dir):
    if not (contract_dir / REQUEST_EXAMPLE).exists():
        pytest.skip("The back-end has not produced the request example yet")
    example = read_json(contract_dir, REQUEST_EXAMPLE)

    jsonschema.validate(example, read_json(contract_dir, REQUEST_SCHEMA))
    assert decode_request(json.dumps(example)).containers


def test_the_prediction_of_the_example_is_the_result_example(contract_dir, tenerife_grid):
    if not (contract_dir / REQUEST_EXAMPLE).exists():
        pytest.skip("The back-end has not produced the request example yet")
    request = decode_request(json.dumps(read_json(contract_dir, REQUEST_EXAMPLE)))
    result = prediction_to_dict(VoronoiDemandPredictor(tenerife_grid).predict(request), tenerife_grid)

    jsonschema.validate(result, read_json(contract_dir, RESULT_SCHEMA))
    target = contract_dir / RESULT_EXAMPLE
    if os.environ.get(REGENERATE_VARIABLE, "").lower() == "true" or not target.exists():
        target.write_text(json.dumps(result, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    assert read_json(contract_dir, RESULT_EXAMPLE) == json.loads(json.dumps(result))
