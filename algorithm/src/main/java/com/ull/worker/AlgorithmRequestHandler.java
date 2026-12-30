package com.ull.worker;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Solves one algorithm request and publishes what happened, independently of RabbitMQ.
 *
 * <p>For every request it publishes a {@link AlgorithmQueueTopology#TYPE_STARTED} event as soon as
 * it starts, then either {@link AlgorithmQueueTopology#TYPE_COMPLETED} with the solution JSON or
 * {@link AlgorithmQueueTopology#TYPE_FAILED} with the error message. Results carry the request
 * headers (plan descriptor, back-end timings, trace context) plus the worker timings, so the
 * back-end can measure the whole execution without keeping any state while it waits.
 *
 * <p>A problem that cannot be solved is reported as failed instead of being retried: the
 * algorithm is deterministic, so a retry would fail again. The same happens when the request
 * follows a contract version this worker does not support
 * ({@link AlgorithmQueueTopology#HEADER_CONTRACT_VERSION}) or when the solver exceeds its time
 * limit ({@link AlgorithmTimeoutException}).
 */
public final class AlgorithmRequestHandler {

  /**
   * Publishes one message produced while handling a request.
   */
  @FunctionalInterface
  public interface ResultPublisher {

    /**
     * Publishes a result message.
     *
     * @param type        message type ({@link AlgorithmQueueTopology#TYPE_STARTED}...)
     * @param headers     message headers
     * @param contentType body content type
     * @param body        message body
     * @throws IOException when the message cannot be published
     */
    void publish(String type, Map<String, Object> headers, String contentType, byte[] body)
        throws IOException;
  }

  private static final Logger logger = LoggerFactory.getLogger(AlgorithmRequestHandler.class);
  private static final byte[] EMPTY_BODY = new byte[0];
  private static final int MAX_FAILURE_MESSAGE_LENGTH = 1000;
  private static final int FIRST_CHARACTER_INDEX = 0;
  private static final String FAILURE_PREFIX = "Algorithm execution failed: ";
  private static final String UNSUPPORTED_VERSION_PREFIX = "unsupported contract version ";
  private static final String UNSUPPORTED_VERSION_SUFFIX = " (this worker supports version ";
  private static final String UNSUPPORTED_VERSION_END = ")";
  private static final String MISSING_VERSION = "none";
  private static final String ERROR_SOLVER_NOT_DEFINED = "The algorithm solver is not defined";
  private static final String ERROR_CLOCK_NOT_DEFINED = "The worker clock is not defined";
  private static final String ERROR_WORKER_NAME_NOT_DEFINED = "The worker name is not defined";
  private static final String ERROR_PUBLISHER_NOT_DEFINED = "The result publisher is not defined";

  private final Function<String, JSONObject> solver;
  private final Supplier<Instant> clock;
  private final String workerName;
  private final WorkerTelemetry telemetry;

  /**
   * Creates the handler without telemetry.
   *
   * @param solver     function that solves a problem JSON (normally {@code AlgorithmPipeline::solve})
   * @param clock      source of the current time
   * @param workerName name of this worker, added to every result
   */
  public AlgorithmRequestHandler(
      Function<String, JSONObject> solver, Supplier<Instant> clock, String workerName) {
    this(solver, clock, workerName, null);
  }

  /**
   * Creates the handler.
   *
   * @param solver     function that solves a problem JSON (normally a {@link TimeLimitedSolver})
   * @param clock      source of the current time
   * @param workerName name of this worker, added to every result
   * @param telemetry  spans and metrics of each request; null records nothing
   */
  public AlgorithmRequestHandler(
      Function<String, JSONObject> solver, Supplier<Instant> clock, String workerName,
      WorkerTelemetry telemetry) {
    if (solver == null) {
      throw new IllegalArgumentException(ERROR_SOLVER_NOT_DEFINED);
    }
    if (clock == null) {
      throw new IllegalArgumentException(ERROR_CLOCK_NOT_DEFINED);
    }
    if (workerName == null || workerName.isBlank()) {
      throw new IllegalArgumentException(ERROR_WORKER_NAME_NOT_DEFINED);
    }
    this.solver = solver;
    this.clock = clock;
    this.workerName = workerName.trim();
    this.telemetry = telemetry != null ? telemetry : WorkerTelemetry.noop(this.workerName);
  }

  /**
   * Handles one request.
   *
   * @param planId         plan the request belongs to (for logging)
   * @param requestHeaders headers of the request message (may be null)
   * @param body           problem JSON
   * @param publisher      publisher of the result messages
   * @throws IOException when a result cannot be published; the request must then be returned to
   *                     the queue so that it is delivered again
   */
  public void handle(
      String planId, Map<String, Object> requestHeaders, byte[] body, ResultPublisher publisher)
      throws IOException {
    if (publisher == null) {
      throw new IllegalArgumentException(ERROR_PUBLISHER_NOT_DEFINED);
    }
    Map<String, Object> headers = copyApplicationHeaders(requestHeaders);
    headers.put(AlgorithmQueueTopology.HEADER_WORKER, this.workerName);
    headers.put(AlgorithmQueueTopology.HEADER_CONTRACT_VERSION, AlgorithmQueueTopology.CONTRACT_VERSION);
    headers.put(AlgorithmQueueTopology.HEADER_ALGORITHM_STARTED_AT, this.nowMicros());
    Object requestedVersion = requestHeaders == null
        ? null : requestHeaders.get(AlgorithmQueueTopology.HEADER_CONTRACT_VERSION);
    if (!AlgorithmQueueTopology.isSupportedContractVersion(requestedVersion)) {
      this.reject(planId, requestedVersion, headers, publisher);
      return;
    }
    logger.info("Algorithm request received: planId={}, {} bytes", planId, body == null ? 0 : body.length);
    publisher.publish(AlgorithmQueueTopology.TYPE_STARTED, new HashMap<>(headers),
        AlgorithmQueueTopology.CONTENT_TYPE_TEXT, EMPTY_BODY);
    JSONObject solution = null;
    RuntimeException failure = null;
    WorkerTelemetry.Execution execution = this.telemetry.start(planId);
    try {
      String problemJson = body == null ? "" : new String(body, StandardCharsets.UTF_8);
      solution = this.solver.apply(problemJson);
    } catch (RuntimeException exception) {
      failure = exception;
    } catch (Error error) {
      execution.finish(WorkerTelemetry.OUTCOME_FAILED, error);
      throw error;
    }
    execution.finish(outcomeOf(failure), failure);
    String type;
    String contentType;
    byte[] resultBody;
    if (failure == null) {
      type = AlgorithmQueueTopology.TYPE_COMPLETED;
      contentType = AlgorithmQueueTopology.CONTENT_TYPE_JSON;
      resultBody = solution.toString().getBytes(StandardCharsets.UTF_8);
    } else {
      logger.warn("Algorithm request failed: planId={}", planId, failure);
      type = AlgorithmQueueTopology.TYPE_FAILED;
      contentType = AlgorithmQueueTopology.CONTENT_TYPE_TEXT;
      resultBody = failureMessage(failure).getBytes(StandardCharsets.UTF_8);
    }
    headers.put(AlgorithmQueueTopology.HEADER_ALGORITHM_FINISHED_AT, this.nowMicros());
    publisher.publish(type, headers, contentType, resultBody);
    logger.info("Algorithm request finished: planId={}, result={}, {} bytes", planId, type, resultBody.length);
  }

  /**
   * Answers a request whose contract version this worker does not support with
   * {@link AlgorithmQueueTopology#TYPE_FAILED}, without solving it.
   *
   * @param planId           plan the request belongs to
   * @param requestedVersion contract version of the request (may be null)
   * @param headers          result headers
   * @param publisher        publisher of the result
   * @throws IOException when the result cannot be published
   */
  private void reject(
      String planId, Object requestedVersion, Map<String, Object> headers, ResultPublisher publisher)
      throws IOException {
    String message = FAILURE_PREFIX + UNSUPPORTED_VERSION_PREFIX
        + (requestedVersion == null ? MISSING_VERSION : String.valueOf(requestedVersion).trim())
        + UNSUPPORTED_VERSION_SUFFIX + AlgorithmQueueTopology.CONTRACT_VERSION + UNSUPPORTED_VERSION_END;
    logger.warn("Algorithm request rejected: planId={}, {}", planId, message);
    this.telemetry.recordRejected();
    headers.put(AlgorithmQueueTopology.HEADER_ALGORITHM_FINISHED_AT, this.nowMicros());
    publisher.publish(AlgorithmQueueTopology.TYPE_FAILED, headers, AlgorithmQueueTopology.CONTENT_TYPE_TEXT,
        message.getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Returns the telemetry outcome of a request.
   *
   * @param failure failure of the solver, or null when it solved the problem
   * @return outcome
   */
  static String outcomeOf(RuntimeException failure) {
    if (failure == null) {
      return WorkerTelemetry.OUTCOME_COMPLETED;
    }
    return failure instanceof AlgorithmTimeoutException
        ? WorkerTelemetry.OUTCOME_TIMED_OUT
        : WorkerTelemetry.OUTCOME_FAILED;
  }

  /**
   * Copies the application headers of a request, leaving out broker-managed ones.
   *
   * @param requestHeaders request headers (may be null)
   * @return mutable copy
   */
  static Map<String, Object> copyApplicationHeaders(Map<String, Object> requestHeaders) {
    Map<String, Object> headers = new HashMap<>();
    if (requestHeaders == null) {
      return headers;
    }
    for (Map.Entry<String, Object> entry : requestHeaders.entrySet()) {
      if (entry.getKey() != null
          && entry.getValue() != null
          && !entry.getKey().startsWith(AlgorithmQueueTopology.BROKER_HEADER_PREFIX)) {
        headers.put(entry.getKey(), entry.getValue());
      }
    }
    return headers;
  }

  /**
   * Builds the failure message sent to the back-end, shown to the user as the failure reason.
   *
   * @param exception failure
   * @return message no longer than {@value #MAX_FAILURE_MESSAGE_LENGTH} characters
   */
  static String failureMessage(RuntimeException exception) {
    Throwable cause = exception;
    while (cause.getCause() != null && cause.getMessage() == null) {
      cause = cause.getCause();
    }
    String detail = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
    String message = FAILURE_PREFIX + detail;
    return message.length() > MAX_FAILURE_MESSAGE_LENGTH
        ? message.substring(FIRST_CHARACTER_INDEX, MAX_FAILURE_MESSAGE_LENGTH)
        : message;
  }

  /**
   * Returns the current time in microseconds since the epoch.
   *
   * @return current time
   */
  private long nowMicros() {
    return ChronoUnit.MICROS.between(Instant.EPOCH, this.clock.get());
  }
}
