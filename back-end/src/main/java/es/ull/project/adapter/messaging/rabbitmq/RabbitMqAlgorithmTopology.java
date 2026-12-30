package es.ull.project.adapter.messaging.rabbitmq;

import java.util.Map;

/**
 * RabbitMQ contract between the back-end and the algorithm worker: exchanges, queues, routing
 * keys, message types and headers.
 *
 * <p>The algorithm module keeps an identical copy ({@code com.ull.worker.AlgorithmQueueTopology}).
 * Both sides declare the whole topology with the same arguments when they connect, so either can
 * start first; any change here must be made there too, or RabbitMQ rejects the second declaration
 * with {@code PRECONDITION_FAILED}. The formal contract is {@code contract/asyncapi.yaml}: the
 * contract tests of both modules ({@code MessagingContractTests} here) check these constants
 * against it, so a change starts there.
 *
 * <pre>
 * back-end --algorithm.request--> [routewaste.algorithm] --> algorithm.requests --> worker
 * worker   --algorithm.result---> [routewaste.algorithm] --> algorithm.results  --> back-end
 * requests and results that exceed their delivery limit --> [routewaste.algorithm.dlx]
 *          --> algorithm.requests.dead-letter / algorithm.results.dead-letter --> back-end
 * </pre>
 */
public final class RabbitMqAlgorithmTopology {

    /** Direct exchange for algorithm requests and results. */
    public static final String EXCHANGE = "routewaste.algorithm";
    /** Direct exchange receiving messages that exceeded their delivery limit. */
    public static final String DEAD_LETTER_EXCHANGE = "routewaste.algorithm.dlx";

    /** Queue of problems waiting for a worker. */
    public static final String REQUEST_QUEUE = "algorithm.requests";
    /** Queue of worker events (started, completed, failed) consumed by the back-end. */
    public static final String RESULT_QUEUE = "algorithm.results";
    /** Requests that no worker could finish (worker crashes, out of memory...). */
    public static final String REQUEST_DEAD_LETTER_QUEUE = "algorithm.requests.dead-letter";
    /** Results the back-end could not process. */
    public static final String RESULT_DEAD_LETTER_QUEUE = "algorithm.results.dead-letter";

    /** Routing key of requests. */
    public static final String REQUEST_ROUTING_KEY = "algorithm.request";
    /** Routing key of results. */
    public static final String RESULT_ROUTING_KEY = "algorithm.result";
    /** Routing key of dead-lettered requests. */
    public static final String REQUEST_DEAD_LETTER_ROUTING_KEY = "algorithm.request.dead";
    /** Routing key of dead-lettered results. */
    public static final String RESULT_DEAD_LETTER_ROUTING_KEY = "algorithm.result.dead";

    /** Deliveries of a request before it is dead-lettered (a crashing worker returns it). */
    public static final int REQUEST_DELIVERY_LIMIT = 3;
    /** Deliveries of a result before it is dead-lettered (the back-end could not store it). */
    public static final int RESULT_DELIVERY_LIMIT = 5;

    /** Message type of a request. */
    public static final String TYPE_REQUEST = "algorithm.request";
    /** Message type sent when a worker picks a request up. */
    public static final String TYPE_STARTED = "algorithm.started";
    /** Message type of a solved problem; the body is the solution JSON. */
    public static final String TYPE_COMPLETED = "algorithm.completed";
    /** Message type of a problem that could not be solved; the body is the error message. */
    public static final String TYPE_FAILED = "algorithm.failed";

    /** Content type of requests and completed results. */
    public static final String CONTENT_TYPE_JSON = "application/json";

    /**
     * Major version of the messaging contract ({@code contract/asyncapi.yaml}). Sent in
     * {@link #HEADER_CONTRACT_VERSION}; results with another version fail their plan.
     */
    public static final int CONTRACT_VERSION = 1;
    /** Header: major version of the contract the message follows. */
    public static final String HEADER_CONTRACT_VERSION = "routewaste-contract-version";

    /** Header: plan being computed. */
    public static final String HEADER_PLAN_ID = "routewaste-plan-id";
    /** Header: runner name, recorded with the telemetry. */
    public static final String HEADER_RUNNER = "routewaste-runner";
    /** Header: number of selected facilities. */
    public static final String HEADER_FACILITIES = "routewaste-facilities";
    /** Header: number of selected vehicles. */
    public static final String HEADER_VEHICLES = "routewaste-vehicles";
    /** Header: number of selected containers. */
    public static final String HEADER_CONTAINERS = "routewaste-containers";
    /** Header: number of simulated days. */
    public static final String HEADER_DAYS = "routewaste-days";
    /** Header: time the request was accepted (microseconds since the epoch). */
    public static final String HEADER_ACCEPTED_AT = "routewaste-accepted-at";
    /** Header: time the entities were resolved (microseconds since the epoch). */
    public static final String HEADER_ENTITIES_RESOLVED_AT = "routewaste-entities-resolved-at";
    /** Header: time the payload was serialized (microseconds since the epoch). */
    public static final String HEADER_PAYLOAD_SERIALIZED_AT = "routewaste-payload-serialized-at";
    /** Header: time the request was published (microseconds since the epoch). */
    public static final String HEADER_DISPATCHED_AT = "routewaste-dispatched-at";
    /**
     * Header, only when the execution predicted the daily demand first: time the demand prediction
     * was requested (microseconds since the epoch).
     */
    public static final String HEADER_DEMAND_REQUESTED_AT = "routewaste-demand-requested-at";
    /** Header, added by the worker: time it picked the request up (microseconds since the epoch). */
    public static final String HEADER_ALGORITHM_STARTED_AT = "routewaste-algorithm-started-at";
    /** Header, added by the worker: time it finished solving (microseconds since the epoch). */
    public static final String HEADER_ALGORITHM_FINISHED_AT = "routewaste-algorithm-finished-at";
    /** Header, added by the worker: worker that processed the request. */
    public static final String HEADER_WORKER = "routewaste-worker";

    private static final String ARG_QUEUE_TYPE = "x-queue-type";
    private static final String ARG_DELIVERY_LIMIT = "x-delivery-limit";
    private static final String ARG_DEAD_LETTER_EXCHANGE = "x-dead-letter-exchange";
    private static final String ARG_DEAD_LETTER_ROUTING_KEY = "x-dead-letter-routing-key";
    private static final String QUEUE_TYPE_QUORUM = "quorum";
    private static final String UTILITY_CLASS_INSTANTIATION = "This is a utility class and cannot be instantiated.";

    /**
     * Prevents instantiation of this utility class.
     */
    private RabbitMqAlgorithmTopology() {
        throw new UnsupportedOperationException(UTILITY_CLASS_INSTANTIATION);
    }

    /**
     * Arguments of the request queue: durable quorum queue, dead-lettered after
     * {@link #REQUEST_DELIVERY_LIMIT} deliveries.
     *
     * @return queue arguments
     */
    public static Map<String, Object> requestQueueArguments() {
        return Map.of(
                ARG_QUEUE_TYPE, QUEUE_TYPE_QUORUM,
                ARG_DELIVERY_LIMIT, REQUEST_DELIVERY_LIMIT,
                ARG_DEAD_LETTER_EXCHANGE, DEAD_LETTER_EXCHANGE,
                ARG_DEAD_LETTER_ROUTING_KEY, REQUEST_DEAD_LETTER_ROUTING_KEY);
    }

    /**
     * Arguments of the result queue: durable quorum queue, dead-lettered after
     * {@link #RESULT_DELIVERY_LIMIT} deliveries.
     *
     * @return queue arguments
     */
    public static Map<String, Object> resultQueueArguments() {
        return Map.of(
                ARG_QUEUE_TYPE, QUEUE_TYPE_QUORUM,
                ARG_DELIVERY_LIMIT, RESULT_DELIVERY_LIMIT,
                ARG_DEAD_LETTER_EXCHANGE, DEAD_LETTER_EXCHANGE,
                ARG_DEAD_LETTER_ROUTING_KEY, RESULT_DEAD_LETTER_ROUTING_KEY);
    }

    /**
     * Arguments of the dead-letter queues: durable quorum queues.
     *
     * @return queue arguments
     */
    public static Map<String, Object> deadLetterQueueArguments() {
        return Map.of(ARG_QUEUE_TYPE, QUEUE_TYPE_QUORUM);
    }

    /**
     * Tells whether a {@link #HEADER_CONTRACT_VERSION} value is the version the back-end
     * supports. The value may arrive as a number or as text, depending on the producer.
     *
     * @param headerValue header value (may be null)
     * @return true when it is {@link #CONTRACT_VERSION}
     */
    public static boolean isSupportedContractVersion(Object headerValue) {
        return headerValue != null
                && String.valueOf(CONTRACT_VERSION).equals(String.valueOf(headerValue).trim());
    }
}
