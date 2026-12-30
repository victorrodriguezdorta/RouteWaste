package es.ull.project.adapter.messaging.rabbitmq;

import java.util.Map;

/**
 * RabbitMQ contract between the back-end and the demand worker (Python service in {@code demand/}):
 * exchanges, queues, routing keys, message types and headers.
 *
 * <p>The demand worker keeps an identical copy ({@code routewaste_demand.messaging.topology}).
 * Both sides declare the whole topology with the same arguments when they connect, so either can
 * start first; any change here must be made there too, or RabbitMQ rejects the second declaration
 * with {@code PRECONDITION_FAILED}. The formal contract is {@code contract/demand-asyncapi.yaml}:
 * the contract tests of both modules check these constants against it, so a change starts there.
 * Its version is independent of the algorithm contract.
 *
 * <pre>
 * back-end --demand.request--> [routewaste.demand] --> demand.requests --> demand worker
 * worker   --demand.result---> [routewaste.demand] --> demand.results  --> back-end
 * requests and results that exceed their delivery limit --> [routewaste.demand.dlx]
 *          --> demand.requests.dead-letter / demand.results.dead-letter --> back-end
 * </pre>
 *
 * <p>Requests carry the ticket of the algorithm execution waiting for the prediction as
 * {@code routewaste-*} headers ({@link RabbitMqAlgorithmTicketHeaders}); the worker copies them into
 * its result.
 */
public final class RabbitMqDemandTopology {

    /** Direct exchange for demand requests and results. */
    public static final String EXCHANGE = "routewaste.demand";
    /** Direct exchange that receives dead-lettered demand messages. */
    public static final String DEAD_LETTER_EXCHANGE = "routewaste.demand.dlx";

    /** Queue consumed by the demand workers. */
    public static final String REQUEST_QUEUE = "demand.requests";
    /** Queue consumed by the back-end. */
    public static final String RESULT_QUEUE = "demand.results";
    /** Requests that exceeded their delivery limit. */
    public static final String REQUEST_DEAD_LETTER_QUEUE = "demand.requests.dead-letter";
    /** Results that exceeded their delivery limit. */
    public static final String RESULT_DEAD_LETTER_QUEUE = "demand.results.dead-letter";

    /** Routing key of the requests. */
    public static final String REQUEST_ROUTING_KEY = "demand.request";
    /** Routing key of the results. */
    public static final String RESULT_ROUTING_KEY = "demand.result";
    /** Routing key of the dead-lettered requests. */
    public static final String REQUEST_DEAD_LETTER_ROUTING_KEY = "demand.request.dead";
    /** Routing key of the dead-lettered results. */
    public static final String RESULT_DEAD_LETTER_ROUTING_KEY = "demand.result.dead";

    /** Deliveries of a request before it is dead-lettered. */
    public static final int REQUEST_DELIVERY_LIMIT = 3;
    /** Deliveries of a result before it is dead-lettered. */
    public static final int RESULT_DELIVERY_LIMIT = 5;

    /** Message type: prediction request (JSON). */
    public static final String TYPE_REQUEST = "demand.request";
    /** Message type: prediction result (JSON). */
    public static final String TYPE_COMPLETED = "demand.completed";
    /** Message type: the prediction failed (plain text reason). */
    public static final String TYPE_FAILED = "demand.failed";

    /** Content type of requests and completed results. */
    public static final String CONTENT_TYPE_JSON = "application/json";

    /**
     * Version of the demand contract implemented here (major of {@code info.version} in
     * {@code contract/demand-asyncapi.yaml}). Sent in {@link #HEADER_CONTRACT_VERSION}; results with
     * another version fail their plan.
     */
    public static final int CONTRACT_VERSION = 1;
    /** Header: version of the demand contract of the message. */
    public static final String HEADER_CONTRACT_VERSION = RabbitMqAlgorithmTopology.HEADER_CONTRACT_VERSION;
    /** Header, added by the worker: worker that predicted the demand. */
    public static final String HEADER_DEMAND_WORKER = "routewaste-demand-worker";
    /** Header, added by the worker: time it picked the request up (microseconds since the epoch). */
    public static final String HEADER_DEMAND_STARTED_AT = "routewaste-demand-started-at";
    /** Header, added by the worker: time it finished the prediction (microseconds since the epoch). */
    public static final String HEADER_DEMAND_FINISHED_AT = "routewaste-demand-finished-at";

    private static final String ARG_QUEUE_TYPE = "x-queue-type";
    private static final String ARG_DELIVERY_LIMIT = "x-delivery-limit";
    private static final String ARG_DEAD_LETTER_EXCHANGE = "x-dead-letter-exchange";
    private static final String ARG_DEAD_LETTER_ROUTING_KEY = "x-dead-letter-routing-key";
    private static final String QUEUE_TYPE_QUORUM = "quorum";
    private static final String UTILITY_CLASS_INSTANTIATION = "This is a utility class and cannot be instantiated.";

    /**
     * Prevents instantiation of this utility class.
     */
    private RabbitMqDemandTopology() {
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
     * Tells whether a {@link #HEADER_CONTRACT_VERSION} value is the demand contract version the
     * back-end supports. The value may arrive as a number or as text, depending on the producer.
     *
     * @param headerValue header value (may be null)
     * @return true when it is {@link #CONTRACT_VERSION}
     */
    public static boolean isSupportedContractVersion(Object headerValue) {
        return headerValue != null
                && String.valueOf(CONTRACT_VERSION).equals(String.valueOf(headerValue).trim());
    }
}
