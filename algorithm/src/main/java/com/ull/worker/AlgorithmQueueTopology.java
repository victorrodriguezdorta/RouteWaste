package com.ull.worker;

import java.util.Map;

/**
 * RabbitMQ contract shared by the back-end and the algorithm worker: exchanges, queues, routing
 * keys, message types and headers.
 *
 * <p>The back-end keeps an identical copy ({@code RabbitMqAlgorithmTopology}). Both sides declare
 * the whole topology with the same arguments when they connect, so either can start first; any
 * change here must be made there too, or RabbitMQ rejects the second declaration with
 * {@code PRECONDITION_FAILED}.
 *
 * <p>The source of truth is the contract in {@code contract/} at the repository root
 * ({@code asyncapi.yaml} and the JSON Schemas of the bodies). {@code MessagingContractTest}
 * compares these constants with it, and the back-end has equivalent tests: change the contract
 * first, then both copies.
 *
 * <pre>
 * back-end --algorithm.request--> [routewaste.algorithm] --> algorithm.requests --> worker
 * worker   --algorithm.result---> [routewaste.algorithm] --> algorithm.results  --> back-end
 * requests and results that exceed their delivery limit --> [routewaste.algorithm.dlx]
 *          --> algorithm.requests.dead-letter / algorithm.results.dead-letter --> back-end
 * </pre>
 */
public final class AlgorithmQueueTopology {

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
  /** Content type of failure messages. */
  public static final String CONTENT_TYPE_TEXT = "text/plain";

  /**
   * Major version of the messaging contract ({@code contract/asyncapi.yaml}). Sent in
   * {@link #HEADER_CONTRACT_VERSION}; requests with another version are rejected.
   */
  public static final int CONTRACT_VERSION = 1;
  /** Header: major version of the contract the message follows. */
  public static final String HEADER_CONTRACT_VERSION = "routewaste-contract-version";
  /** Header: time the worker picked the request up (microseconds since the epoch). */
  public static final String HEADER_ALGORITHM_STARTED_AT = "routewaste-algorithm-started-at";
  /** Header: time the worker finished solving (microseconds since the epoch). */
  public static final String HEADER_ALGORITHM_FINISHED_AT = "routewaste-algorithm-finished-at";
  /** Header: worker that processed the request (container host name). */
  public static final String HEADER_WORKER = "routewaste-worker";
  /** Prefix of broker-managed headers (x-delivery-count, x-death...) not copied to results. */
  public static final String BROKER_HEADER_PREFIX = "x-";

  private static final String ARG_QUEUE_TYPE = "x-queue-type";
  private static final String ARG_DELIVERY_LIMIT = "x-delivery-limit";
  private static final String ARG_DEAD_LETTER_EXCHANGE = "x-dead-letter-exchange";
  private static final String ARG_DEAD_LETTER_ROUTING_KEY = "x-dead-letter-routing-key";
  private static final String QUEUE_TYPE_QUORUM = "quorum";
  private static final String UTILITY_CLASS_INSTANTIATION =
      "This is a utility class and cannot be instantiated.";

  /**
   * Prevents instantiation of this utility class.
   */
  private AlgorithmQueueTopology() {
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
   * Tells whether a {@link #HEADER_CONTRACT_VERSION} value is the version this worker supports.
   * The value may arrive as a number or as text, depending on the producer.
   *
   * @param headerValue header value (may be null)
   * @return true when it is {@link #CONTRACT_VERSION}
   */
  public static boolean isSupportedContractVersion(Object headerValue) {
    return headerValue != null
        && String.valueOf(CONTRACT_VERSION).equals(String.valueOf(headerValue).trim());
  }
}
