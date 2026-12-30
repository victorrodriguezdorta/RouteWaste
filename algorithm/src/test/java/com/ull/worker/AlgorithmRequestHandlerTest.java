package com.ull.worker;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class AlgorithmRequestHandlerTest {

  private static final String PLAN_ID = "1c4f0c51-3b1e-4a35-9d2b-6c1f2f0a9e10";
  private static final String WORKER_NAME = "worker-1";
  private static final String PROBLEM = "{\"problem\":true}";
  private static final String HEADER_ACCEPTED_AT = "routewaste-accepted-at";
  private static final String HEADER_TRACEPARENT = "traceparent";
  private static final String HEADER_DELIVERY_COUNT = "x-delivery-count";
  private static final String TRACEPARENT = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
  private static final long ACCEPTED_AT_MICROS = 1_000L;
  private static final long STARTED_AT_SECONDS = 100L;
  private static final long FINISHED_AT_SECONDS = 101L;
  private static final long MICROS_PER_SECOND = 1_000_000L;
  private static final String SOLUTION_FIELD = "solved";
  private static final String FAILURE = "boom";
  private static final int EXPECTED_MESSAGES = 2;
  private static final int STARTED_INDEX = 0;
  private static final int RESULT_INDEX = 1;
  private static final int MAX_FAILURE_LENGTH = 1000;
  private static final char FILLER = 'a';
  private static final int SINGLE_MESSAGE = 1;
  private static final int FIRST_INDEX = 0;
  private static final int UNSUPPORTED_VERSION = 2;
  private static final String TEXT_VERSION = "1";
  private static final String UNSUPPORTED_VERSION_TEXT = "unsupported contract version 2";
  private static final String MISSING_VERSION_TEXT = "unsupported contract version none";
  private static final long TIMEOUT_SECONDS = 600L;
  private static final String TIME_LIMIT_TEXT = "the time limit of 600 seconds was exceeded";

  private record Published(String type, Map<String, Object> headers, String contentType, byte[] body) {
  }

  private final List<Published> published = new ArrayList<>();

  private final AlgorithmRequestHandler.ResultPublisher publisher =
      (type, headers, contentType, body) -> this.published.add(new Published(type, headers, contentType, body));

  private static Map<String, Object> requestHeaders() {
    return Map.of(
        AlgorithmQueueTopology.HEADER_CONTRACT_VERSION, AlgorithmQueueTopology.CONTRACT_VERSION,
        HEADER_ACCEPTED_AT, ACCEPTED_AT_MICROS,
        HEADER_TRACEPARENT, TRACEPARENT,
        HEADER_DELIVERY_COUNT, 1L);
  }

  private static Map<String, Object> versionOnlyHeaders() {
    return Map.of(AlgorithmQueueTopology.HEADER_CONTRACT_VERSION, AlgorithmQueueTopology.CONTRACT_VERSION);
  }

  private static java.util.function.Supplier<Instant> clock() {
    Deque<Instant> instants = new ArrayDeque<>(List.of(
        Instant.ofEpochSecond(STARTED_AT_SECONDS), Instant.ofEpochSecond(FINISHED_AT_SECONDS)));
    return instants::poll;
  }

  @Test
  void publishesStartedThenCompletedWithTheSolution() throws IOException {
    AlgorithmRequestHandler handler = new AlgorithmRequestHandler(
        json -> new JSONObject().put(SOLUTION_FIELD, json.equals(PROBLEM)), clock(), WORKER_NAME);

    handler.handle(PLAN_ID, requestHeaders(), PROBLEM.getBytes(StandardCharsets.UTF_8), this.publisher);

    assertEquals(EXPECTED_MESSAGES, this.published.size());
    Published started = this.published.get(STARTED_INDEX);
    assertEquals(AlgorithmQueueTopology.TYPE_STARTED, started.type());
    assertEquals(STARTED_AT_SECONDS * MICROS_PER_SECOND,
        started.headers().get(AlgorithmQueueTopology.HEADER_ALGORITHM_STARTED_AT));
    assertFalse(started.headers().containsKey(AlgorithmQueueTopology.HEADER_ALGORITHM_FINISHED_AT));
    Published completed = this.published.get(RESULT_INDEX);
    assertEquals(AlgorithmQueueTopology.TYPE_COMPLETED, completed.type());
    assertEquals(AlgorithmQueueTopology.CONTENT_TYPE_JSON, completed.contentType());
    assertTrue(new JSONObject(new String(completed.body(), StandardCharsets.UTF_8)).getBoolean(SOLUTION_FIELD));
    assertEquals(FINISHED_AT_SECONDS * MICROS_PER_SECOND,
        completed.headers().get(AlgorithmQueueTopology.HEADER_ALGORITHM_FINISHED_AT));
    assertEquals(WORKER_NAME, completed.headers().get(AlgorithmQueueTopology.HEADER_WORKER));
    assertEquals(AlgorithmQueueTopology.CONTRACT_VERSION,
        completed.headers().get(AlgorithmQueueTopology.HEADER_CONTRACT_VERSION));
  }

  @Test
  void acceptsTheContractVersionAsText() throws IOException {
    AlgorithmRequestHandler handler =
        new AlgorithmRequestHandler(json -> new JSONObject(), clock(), WORKER_NAME);

    handler.handle(PLAN_ID, Map.of(AlgorithmQueueTopology.HEADER_CONTRACT_VERSION, TEXT_VERSION),
        PROBLEM.getBytes(StandardCharsets.UTF_8), this.publisher);

    assertEquals(AlgorithmQueueTopology.TYPE_COMPLETED, this.published.get(RESULT_INDEX).type());
  }

  @Test
  void rejectsAnUnsupportedContractVersionWithoutSolving() throws IOException {
    List<String> solved = new ArrayList<>();
    AlgorithmRequestHandler handler = new AlgorithmRequestHandler(json -> {
      solved.add(json);
      return new JSONObject();
    }, clock(), WORKER_NAME);

    handler.handle(PLAN_ID, Map.of(AlgorithmQueueTopology.HEADER_CONTRACT_VERSION, UNSUPPORTED_VERSION),
        PROBLEM.getBytes(StandardCharsets.UTF_8), this.publisher);

    assertTrue(solved.isEmpty());
    assertEquals(SINGLE_MESSAGE, this.published.size());
    Published failed = this.published.get(FIRST_INDEX);
    assertEquals(AlgorithmQueueTopology.TYPE_FAILED, failed.type());
    assertTrue(new String(failed.body(), StandardCharsets.UTF_8).contains(UNSUPPORTED_VERSION_TEXT));
    assertEquals(AlgorithmQueueTopology.CONTRACT_VERSION,
        failed.headers().get(AlgorithmQueueTopology.HEADER_CONTRACT_VERSION));
  }

  @Test
  void rejectsARequestWithoutContractVersion() throws IOException {
    AlgorithmRequestHandler handler =
        new AlgorithmRequestHandler(json -> new JSONObject(), clock(), WORKER_NAME);

    handler.handle(PLAN_ID, null, PROBLEM.getBytes(StandardCharsets.UTF_8), this.publisher);

    assertEquals(SINGLE_MESSAGE, this.published.size());
    assertTrue(new String(this.published.get(FIRST_INDEX).body(), StandardCharsets.UTF_8)
        .contains(MISSING_VERSION_TEXT));
  }

  @Test
  void reportsATimeoutAsFailed() throws IOException {
    AlgorithmRequestHandler handler = new AlgorithmRequestHandler(json -> {
      throw new AlgorithmTimeoutException(Duration.ofSeconds(TIMEOUT_SECONDS));
    }, clock(), WORKER_NAME);

    handler.handle(PLAN_ID, versionOnlyHeaders(), PROBLEM.getBytes(StandardCharsets.UTF_8), this.publisher);

    Published failed = this.published.get(RESULT_INDEX);
    assertEquals(AlgorithmQueueTopology.TYPE_FAILED, failed.type());
    assertTrue(new String(failed.body(), StandardCharsets.UTF_8).endsWith(TIME_LIMIT_TEXT));
  }

  @Test
  void classifiesTheOutcomeOfEachRequest() {
    assertEquals(WorkerTelemetry.OUTCOME_COMPLETED, AlgorithmRequestHandler.outcomeOf(null));
    assertEquals(WorkerTelemetry.OUTCOME_FAILED,
        AlgorithmRequestHandler.outcomeOf(new IllegalStateException(FAILURE)));
    assertEquals(WorkerTelemetry.OUTCOME_TIMED_OUT, AlgorithmRequestHandler.outcomeOf(
        new AlgorithmTimeoutException(Duration.ofSeconds(TIMEOUT_SECONDS))));
  }

  @Test
  void copiesApplicationHeadersButNotBrokerHeaders() throws IOException {
    AlgorithmRequestHandler handler =
        new AlgorithmRequestHandler(json -> new JSONObject(), clock(), WORKER_NAME);

    handler.handle(PLAN_ID, requestHeaders(), PROBLEM.getBytes(StandardCharsets.UTF_8), this.publisher);

    Map<String, Object> resultHeaders = this.published.get(RESULT_INDEX).headers();
    assertEquals(ACCEPTED_AT_MICROS, resultHeaders.get(HEADER_ACCEPTED_AT));
    assertEquals(TRACEPARENT, resultHeaders.get(HEADER_TRACEPARENT));
    assertFalse(resultHeaders.containsKey(HEADER_DELIVERY_COUNT));
  }

  @Test
  void publishesFailedWhenTheAlgorithmThrows() throws IOException {
    AlgorithmRequestHandler handler = new AlgorithmRequestHandler(json -> {
      throw new IllegalStateException(FAILURE);
    }, clock(), WORKER_NAME);

    handler.handle(PLAN_ID, versionOnlyHeaders(), PROBLEM.getBytes(StandardCharsets.UTF_8), this.publisher);

    Published failed = this.published.get(RESULT_INDEX);
    assertEquals(AlgorithmQueueTopology.TYPE_FAILED, failed.type());
    assertEquals(AlgorithmQueueTopology.CONTENT_TYPE_TEXT, failed.contentType());
    assertTrue(new String(failed.body(), StandardCharsets.UTF_8).endsWith(FAILURE));
  }

  @Test
  void propagatesPublishingErrorsSoTheRequestIsDeliveredAgain() {
    AlgorithmRequestHandler handler =
        new AlgorithmRequestHandler(json -> new JSONObject(), clock(), WORKER_NAME);

    assertThrows(IOException.class, () -> handler.handle(PLAN_ID, versionOnlyHeaders(), new byte[0],
        (type, headers, contentType, body) -> {
          throw new IOException(FAILURE);
        }));
  }

  @Test
  void startedMessageHasAnEmptyBody() throws IOException {
    AlgorithmRequestHandler handler =
        new AlgorithmRequestHandler(json -> new JSONObject(), clock(), WORKER_NAME);

    handler.handle(PLAN_ID, versionOnlyHeaders(), PROBLEM.getBytes(StandardCharsets.UTF_8), this.publisher);

    assertArrayEquals(new byte[0], this.published.get(STARTED_INDEX).body());
  }

  @Test
  void failureMessagesAreTruncatedAndUseTheRootCause() {
    String longMessage = String.valueOf(FILLER).repeat(MAX_FAILURE_LENGTH * 2);

    String truncated = AlgorithmRequestHandler.failureMessage(new IllegalStateException(longMessage));
    String fromCause = AlgorithmRequestHandler.failureMessage(
        new RuntimeException((String) null, new IllegalArgumentException(FAILURE)));

    assertEquals(MAX_FAILURE_LENGTH, truncated.length());
    assertTrue(fromCause.endsWith(FAILURE));
  }

  @Test
  void rejectsMissingCollaborators() {
    assertThrows(IllegalArgumentException.class, () -> new AlgorithmRequestHandler(null, Instant::now, WORKER_NAME));
    assertThrows(IllegalArgumentException.class,
        () -> new AlgorithmRequestHandler(json -> new JSONObject(), null, WORKER_NAME));
    assertThrows(IllegalArgumentException.class,
        () -> new AlgorithmRequestHandler(json -> new JSONObject(), Instant::now, " "));
  }
}
