"""RabbitMQ contract between the back-end and the demand workers.

The back-end keeps an identical copy (``RabbitMqDemandTopology``). Both sides declare the whole
topology with the same arguments when they connect, so either can start first; RabbitMQ rejects a
declaration with other arguments (``PRECONDITION_FAILED``). The formal contract is
``contract/demand-asyncapi.yaml``: the contract tests of both modules check these constants
against it, so a change starts there.

::

    back-end --demand.request--> [routewaste.demand] --> demand.requests --> worker
    worker   --demand.result---> [routewaste.demand] --> demand.results  --> back-end
    messages over their delivery limit --> [routewaste.demand.dlx]
             --> demand.requests.dead-letter / demand.results.dead-letter --> back-end
"""

EXCHANGE = "routewaste.demand"
DEAD_LETTER_EXCHANGE = "routewaste.demand.dlx"
EXCHANGE_TYPE = "direct"

REQUEST_QUEUE = "demand.requests"
RESULT_QUEUE = "demand.results"
REQUEST_DEAD_LETTER_QUEUE = "demand.requests.dead-letter"
RESULT_DEAD_LETTER_QUEUE = "demand.results.dead-letter"

REQUEST_ROUTING_KEY = "demand.request"
RESULT_ROUTING_KEY = "demand.result"
REQUEST_DEAD_LETTER_ROUTING_KEY = "demand.request.dead"
RESULT_DEAD_LETTER_ROUTING_KEY = "demand.result.dead"

REQUEST_DELIVERY_LIMIT = 3
RESULT_DELIVERY_LIMIT = 5

TYPE_REQUEST = "demand.request"
TYPE_COMPLETED = "demand.completed"
TYPE_FAILED = "demand.failed"

CONTENT_TYPE_JSON = "application/json"
CONTENT_TYPE_TEXT = "text/plain"
CONTENT_ENCODING = "UTF-8"
PERSISTENT_DELIVERY_MODE = 2

#: Major version of ``contract/demand-asyncapi.yaml`` (``info.version``).
CONTRACT_VERSION = 1
HEADER_CONTRACT_VERSION = "routewaste-contract-version"
HEADER_PLAN_ID = "routewaste-plan-id"
HEADER_DEMAND_WORKER = "routewaste-demand-worker"
HEADER_DEMAND_STARTED_AT = "routewaste-demand-started-at"
HEADER_DEMAND_FINISHED_AT = "routewaste-demand-finished-at"
BROKER_HEADER_PREFIX = "x-"

#: Longest failure reason (the back-end stores it as the failure reason of the plan).
MAX_FAILURE_LENGTH = 1000

_ARG_QUEUE_TYPE = "x-queue-type"
_ARG_DELIVERY_LIMIT = "x-delivery-limit"
_ARG_DEAD_LETTER_EXCHANGE = "x-dead-letter-exchange"
_ARG_DEAD_LETTER_ROUTING_KEY = "x-dead-letter-routing-key"
_QUEUE_TYPE_QUORUM = "quorum"


def request_queue_arguments() -> dict:
    """Durable quorum queue, dead-lettered after :data:`REQUEST_DELIVERY_LIMIT` deliveries."""
    return {
        _ARG_QUEUE_TYPE: _QUEUE_TYPE_QUORUM,
        _ARG_DELIVERY_LIMIT: REQUEST_DELIVERY_LIMIT,
        _ARG_DEAD_LETTER_EXCHANGE: DEAD_LETTER_EXCHANGE,
        _ARG_DEAD_LETTER_ROUTING_KEY: REQUEST_DEAD_LETTER_ROUTING_KEY,
    }


def result_queue_arguments() -> dict:
    """Durable quorum queue, dead-lettered after :data:`RESULT_DELIVERY_LIMIT` deliveries."""
    return {
        _ARG_QUEUE_TYPE: _QUEUE_TYPE_QUORUM,
        _ARG_DELIVERY_LIMIT: RESULT_DELIVERY_LIMIT,
        _ARG_DEAD_LETTER_EXCHANGE: DEAD_LETTER_EXCHANGE,
        _ARG_DEAD_LETTER_ROUTING_KEY: RESULT_DEAD_LETTER_ROUTING_KEY,
    }


def dead_letter_queue_arguments() -> dict:
    """Durable quorum queues."""
    return {_ARG_QUEUE_TYPE: _QUEUE_TYPE_QUORUM}


def is_supported_contract_version(value) -> bool:
    """Tells whether a :data:`HEADER_CONTRACT_VERSION` value (number, text or bytes) is supported."""
    if value is None:
        return False
    if isinstance(value, (bytes, bytearray)):
        value = value.decode(errors="replace")
    return str(value).strip() == str(CONTRACT_VERSION)


def declare(channel) -> None:
    """Declares exchanges, queues and bindings on a ``pika`` channel."""
    channel.exchange_declare(EXCHANGE, exchange_type=EXCHANGE_TYPE, durable=True, auto_delete=False)
    channel.exchange_declare(DEAD_LETTER_EXCHANGE, exchange_type=EXCHANGE_TYPE, durable=True, auto_delete=False)
    queues = (
        (REQUEST_QUEUE, request_queue_arguments(), EXCHANGE, REQUEST_ROUTING_KEY),
        (RESULT_QUEUE, result_queue_arguments(), EXCHANGE, RESULT_ROUTING_KEY),
        (REQUEST_DEAD_LETTER_QUEUE, dead_letter_queue_arguments(), DEAD_LETTER_EXCHANGE,
         REQUEST_DEAD_LETTER_ROUTING_KEY),
        (RESULT_DEAD_LETTER_QUEUE, dead_letter_queue_arguments(), DEAD_LETTER_EXCHANGE,
         RESULT_DEAD_LETTER_ROUTING_KEY),
    )
    for queue, arguments, exchange, routing_key in queues:
        channel.queue_declare(queue, durable=True, exclusive=False, auto_delete=False, arguments=arguments)
        channel.queue_bind(queue, exchange, routing_key=routing_key)
