"""Long-lived RabbitMQ consumer of ``demand.requests``.

Same guarantees as the algorithm worker: prefetch 1, persistent messages, publisher confirms and a
manual acknowledgement only after the answer is confirmed by the broker. If the worker dies while
predicting, RabbitMQ delivers the request again; after the delivery limit of the quorum queue it is
dead-lettered and the back-end fails the plan.
"""

from __future__ import annotations

import logging
import threading

import pika
from pika.exceptions import AMQPChannelError, AMQPConnectionError, NackError, UnroutableError

from ..logging_config import plan_context
from ..settings import WorkerSettings
from . import topology
from .health import WorkerHealth
from .request_handler import DemandRequestHandler

LOGGER = logging.getLogger(__name__)
HEARTBEAT_SECONDS = 60
BLOCKED_CONNECTION_TIMEOUT_SECONDS = 300
INITIAL_RECONNECT_DELAY_SECONDS = 1.0
MAX_RECONNECT_DELAY_SECONDS = 30.0
BACKOFF_FACTOR = 2.0


class DemandWorker:
    """Consumes requests until :meth:`stop` is called, reconnecting when the broker goes away."""

    def __init__(self, settings: WorkerSettings, handler: DemandRequestHandler, health: WorkerHealth) -> None:
        self.settings = settings
        self.handler = handler
        self.health = health
        self._stopping = threading.Event()
        self._connection: pika.BlockingConnection | None = None
        self._channel = None

    def run(self) -> None:
        """Consumes until stopped."""
        delay = INITIAL_RECONNECT_DELAY_SECONDS
        while not self._stopping.is_set():
            try:
                self._consume()
                delay = INITIAL_RECONNECT_DELAY_SECONDS
            except (AMQPConnectionError, AMQPChannelError, ConnectionError, OSError) as error:
                self.health.mark_not_ready()
                if self._stopping.is_set():
                    break
                LOGGER.warning("RabbitMQ unavailable (%s); retrying in %.0f s", error, delay)
                self._stopping.wait(delay)
                delay = min(delay * BACKOFF_FACTOR, MAX_RECONNECT_DELAY_SECONDS)
            finally:
                self._close()
        self.health.mark_not_ready()
        LOGGER.info("Demand worker stopped")

    def stop(self) -> None:
        """Asks the consumer loop to finish (safe from signal handlers and other threads)."""
        self._stopping.set()
        connection, channel = self._connection, self._channel
        if connection is not None and channel is not None and connection.is_open:
            try:
                connection.add_callback_threadsafe(channel.stop_consuming)
            except Exception:  # noqa: BLE001 - the connection may already be closing
                LOGGER.debug("Could not schedule stop_consuming", exc_info=True)

    def _consume(self) -> None:
        settings = self.settings
        parameters = pika.ConnectionParameters(
            host=settings.rabbitmq_host,
            port=settings.rabbitmq_port,
            virtual_host=settings.rabbitmq_virtual_host,
            credentials=pika.PlainCredentials(settings.rabbitmq_username, settings.rabbitmq_password),
            heartbeat=HEARTBEAT_SECONDS,
            blocked_connection_timeout=BLOCKED_CONNECTION_TIMEOUT_SECONDS,
            client_properties={"connection_name": f"demand-worker-{settings.worker_name}"},
        )
        self._connection = pika.BlockingConnection(parameters)
        self._channel = self._connection.channel()
        topology.declare(self._channel)
        self._channel.confirm_delivery()
        self._channel.basic_qos(prefetch_count=settings.prefetch)
        self._channel.basic_consume(topology.REQUEST_QUEUE, self._on_request, auto_ack=False)
        self.health.mark_ready()
        LOGGER.info("Consuming %s on %s:%d", topology.REQUEST_QUEUE, settings.rabbitmq_host, settings.rabbitmq_port)
        if not self._stopping.is_set():
            self._channel.start_consuming()

    def _on_request(self, channel, method, properties, body: bytes) -> None:
        headers = properties.headers or {}
        plan_id = properties.correlation_id or headers.get(topology.HEADER_PLAN_ID)
        with plan_context(plan_id):
            LOGGER.info("Demand request received (%d bytes, redelivered=%s)", len(body), method.redelivered)
            outcome = self.handler.handle(body, headers)
            answer = pika.BasicProperties(
                content_type=outcome.content_type,
                content_encoding=topology.CONTENT_ENCODING,
                delivery_mode=topology.PERSISTENT_DELIVERY_MODE,
                correlation_id=properties.correlation_id,
                message_id=properties.message_id,
                type=outcome.message_type,
                headers=outcome.headers,
            )
            try:
                channel.basic_publish(
                    topology.EXCHANGE, topology.RESULT_ROUTING_KEY, outcome.body, answer, mandatory=True
                )
            except (NackError, UnroutableError) as error:
                LOGGER.error("The broker did not accept the answer (%s); returning the request", error)
                channel.basic_nack(method.delivery_tag, requeue=True)
                return
            channel.basic_ack(method.delivery_tag)
            LOGGER.info("Answer %s published", outcome.message_type)

    def _close(self) -> None:
        connection = self._connection
        self._connection = None
        self._channel = None
        if connection is not None and connection.is_open:
            try:
                connection.close()
            except Exception:  # noqa: BLE001 - closing a broken connection
                LOGGER.debug("Error closing the RabbitMQ connection", exc_info=True)
