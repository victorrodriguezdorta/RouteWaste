package com.ull.worker;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.DoubleHistogram;
import io.opentelemetry.api.metrics.LongCounter;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;

/**
 * Traces and metrics of the worker, through the OpenTelemetry API.
 *
 * <p>With the OpenTelemetry Java agent attached ({@code npm run start:observability}) the agent
 * also traces the RabbitMQ consume and publish operations and continues the trace of the
 * back-end request ({@code traceparent} header), so one trace goes from {@code POST
 * /algorithms/execute} through the queue to the worker and back. Without the agent,
 * {@code GlobalOpenTelemetry} is a no-op and this class records nothing.
 *
 * <ul>
 *   <li>Span {@value #SOLVE_SPAN_NAME}: one per request, around the algorithm.</li>
 *   <li>Counter {@value #EXECUTIONS_METRIC}: requests handled, by outcome.</li>
 *   <li>Histogram {@value #SOLVE_DURATION_METRIC} (seconds): solving time, by outcome.</li>
 * </ul>
 */
public final class WorkerTelemetry {

  /** Outcome of a solved request. */
  public static final String OUTCOME_COMPLETED = "completed";
  /** Outcome of a request the algorithm could not solve. */
  public static final String OUTCOME_FAILED = "failed";
  /** Outcome of a request that exceeded the time limit. */
  public static final String OUTCOME_TIMED_OUT = "timed_out";
  /** Outcome of a request with an unsupported contract version. */
  public static final String OUTCOME_REJECTED = "rejected";

  static final String INSTRUMENTATION_SCOPE = "com.ull.worker";
  static final String SOLVE_SPAN_NAME = "algorithm.solve";
  static final String EXECUTIONS_METRIC = "routewaste.worker.executions";
  static final String SOLVE_DURATION_METRIC = "routewaste.worker.solve.duration";
  static final AttributeKey<String> PLAN_ID = AttributeKey.stringKey("routewaste.plan.id");
  static final AttributeKey<String> WORKER = AttributeKey.stringKey("routewaste.worker");
  static final AttributeKey<String> OUTCOME = AttributeKey.stringKey("routewaste.worker.outcome");
  static final AttributeKey<Long> CONTRACT_VERSION =
      AttributeKey.longKey("routewaste.contract.version");

  private static final String UNIT_SECONDS = "s";
  private static final String UNIT_EXECUTIONS = "{execution}";
  private static final String EXECUTIONS_DESCRIPTION = "Algorithm requests handled by the worker";
  private static final String SOLVE_DURATION_DESCRIPTION = "Time the worker spent solving a request";
  private static final double NANOS_PER_SECOND = 1_000_000_000.0;
  private static final String ERROR_OPEN_TELEMETRY_NOT_DEFINED = "OpenTelemetry instance is not defined";
  private static final String ERROR_WORKER_NAME_NOT_DEFINED = "The worker name is not defined";

  private final Tracer tracer;
  private final LongCounter executions;
  private final DoubleHistogram solveDuration;
  private final String workerName;

  /**
   * Creates the telemetry.
   *
   * @param openTelemetry OpenTelemetry instance (normally {@code GlobalOpenTelemetry.get()})
   * @param workerName    name of this worker, added to every signal
   */
  public WorkerTelemetry(OpenTelemetry openTelemetry, String workerName) {
    if (openTelemetry == null) {
      throw new IllegalArgumentException(ERROR_OPEN_TELEMETRY_NOT_DEFINED);
    }
    if (workerName == null || workerName.isBlank()) {
      throw new IllegalArgumentException(ERROR_WORKER_NAME_NOT_DEFINED);
    }
    Meter meter = openTelemetry.getMeter(INSTRUMENTATION_SCOPE);
    this.tracer = openTelemetry.getTracer(INSTRUMENTATION_SCOPE);
    this.executions = meter.counterBuilder(EXECUTIONS_METRIC)
        .setDescription(EXECUTIONS_DESCRIPTION)
        .setUnit(UNIT_EXECUTIONS)
        .build();
    this.solveDuration = meter.histogramBuilder(SOLVE_DURATION_METRIC)
        .setDescription(SOLVE_DURATION_DESCRIPTION)
        .setUnit(UNIT_SECONDS)
        .build();
    this.workerName = workerName.trim();
  }

  /**
   * Returns telemetry that records nothing (tests, command-line runner).
   *
   * @param workerName name of the worker
   * @return no-op telemetry
   */
  public static WorkerTelemetry noop(String workerName) {
    return new WorkerTelemetry(OpenTelemetry.noop(), workerName);
  }

  /**
   * Starts the span of one request and makes it current.
   *
   * @param planId plan the request belongs to
   * @return the running execution, to be finished with {@link Execution#finish(String, Throwable)}
   */
  public Execution start(String planId) {
    Span span = this.tracer.spanBuilder(SOLVE_SPAN_NAME)
        .setSpanKind(SpanKind.INTERNAL)
        .setAttribute(PLAN_ID, String.valueOf(planId))
        .setAttribute(WORKER, this.workerName)
        .setAttribute(CONTRACT_VERSION, (long) AlgorithmQueueTopology.CONTRACT_VERSION)
        .startSpan();
    return new Execution(span, span.makeCurrent(), System.nanoTime());
  }

  /**
   * Records a request rejected before solving it (unsupported contract version).
   */
  public void recordRejected() {
    this.executions.add(1, this.outcomeAttributes(OUTCOME_REJECTED));
  }

  /**
   * Builds the metric attributes of an outcome.
   *
   * @param outcome outcome
   * @return attributes
   */
  private Attributes outcomeAttributes(String outcome) {
    return Attributes.of(OUTCOME, outcome, WORKER, this.workerName);
  }

  /**
   * A request being solved: its span and its start time.
   */
  public final class Execution {

    private final Span span;
    private final Scope scope;
    private final long startNanos;

    /**
     * Creates the execution.
     *
     * @param span       span of the request
     * @param scope      scope that made the span current
     * @param startNanos start time ({@link System#nanoTime()})
     */
    private Execution(Span span, Scope scope, long startNanos) {
      this.span = span;
      this.scope = scope;
      this.startNanos = startNanos;
    }

    /**
     * Ends the span and records the metrics.
     *
     * @param outcome one of the {@code OUTCOME_*} constants
     * @param error   failure, or null when the request was solved
     */
    public void finish(String outcome, Throwable error) {
      double seconds = (System.nanoTime() - this.startNanos) / NANOS_PER_SECOND;
      Attributes attributes = WorkerTelemetry.this.outcomeAttributes(outcome);
      WorkerTelemetry.this.executions.add(1, attributes);
      WorkerTelemetry.this.solveDuration.record(seconds, attributes);
      this.span.setAttribute(OUTCOME, outcome);
      if (error != null) {
        this.span.recordException(error);
        this.span.setStatus(StatusCode.ERROR, error.getMessage());
      }
      this.scope.close();
      this.span.end();
    }
  }
}
