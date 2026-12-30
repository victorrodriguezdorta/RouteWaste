package es.ull.project.adapter.observability;

import es.ull.project.application.repository.observability.AlgorithmExecutionObservation;
import es.ull.project.application.repository.observability.AlgorithmExecutionPhase;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.DoubleHistogram;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;

/**
 * Observation of one algorithm execution backed by an OpenTelemetry span.
 *
 * <p>The execution span starts when the request was accepted, which may be long before this
 * observation is created (the result of a queued execution arrives on another thread). It is
 * current on the creating thread until {@link #close()}, so spans created meanwhile (phases, and
 * MongoDB spans from the Java agent) become its children.
 */
class OpenTelemetryAlgorithmExecutionObservation implements AlgorithmExecutionObservation {

    private static final double NANOS_PER_SECOND = 1_000_000_000.0;
    private static final double MILLIS_PER_SECOND = 1_000.0;
    private static final long NO_DURATION = 0L;

    private final Tracer tracer;
    private final DoubleHistogram executionDuration;
    private final DoubleHistogram phaseDuration;
    private final String runnerName;
    private final Span span;
    private final Scope scope;
    private final Instant startedAt;
    private boolean failed;
    private boolean closed;

    /**
     * Creates the observation and makes the execution span current.
     *
     * @param tracer            tracer used for phase spans
     * @param executionDuration histogram of total execution durations
     * @param phaseDuration     histogram of phase durations
     * @param runnerName        algorithm runner in use
     * @param span              started execution span
     * @param startedAt         time the execution request was accepted (start of the span)
     */
    OpenTelemetryAlgorithmExecutionObservation(
            Tracer tracer,
            DoubleHistogram executionDuration,
            DoubleHistogram phaseDuration,
            String runnerName,
            Span span,
            Instant startedAt) {
        this.tracer = tracer;
        this.executionDuration = executionDuration;
        this.phaseDuration = phaseDuration;
        this.runnerName = runnerName;
        this.span = span;
        this.scope = span.makeCurrent();
        this.startedAt = startedAt;
    }

    /**
     * Runs the operation inside a phase span and records its duration.
     *
     * @param phase     phase being measured
     * @param operation operation to run
     * @param <T>       result type
     * @return the operation result
     */
    @Override
    public <T> T observePhase(AlgorithmExecutionPhase phase, Supplier<T> operation) {
        Span phaseSpan = this.tracer.spanBuilder(OpenTelemetryAlgorithmExecutionTelemetry.PHASE_SPAN_PREFIX + phase.getName())
                .setAttribute(OpenTelemetryAlgorithmExecutionTelemetry.SPAN_PHASE, phase.getName())
                .startSpan();
        long phaseStartNanos = System.nanoTime();
        String outcome = OpenTelemetryAlgorithmExecutionTelemetry.OUTCOME_FAILED;
        try (Scope ignored = phaseSpan.makeCurrent()) {
            T result = operation.get();
            outcome = OpenTelemetryAlgorithmExecutionTelemetry.OUTCOME_COMPLETED;
            return result;
        } catch (RuntimeException exception) {
            phaseSpan.recordException(exception);
            phaseSpan.setStatus(StatusCode.ERROR);
            throw exception;
        } finally {
            double seconds = (System.nanoTime() - phaseStartNanos) / NANOS_PER_SECOND;
            this.phaseDuration.record(seconds, this.phaseAttributes(phase, outcome));
            phaseSpan.setAttribute(OpenTelemetryAlgorithmExecutionTelemetry.SPAN_OUTCOME, outcome);
            phaseSpan.end();
        }
    }

    /**
     * Records a phase that already happened as a child span with its real start and end, and as a
     * metric. Ignored when the end is before the start (clock skew between hosts).
     *
     * @param phase phase being recorded
     * @param start time the phase started
     * @param end   time the phase ended
     */
    @Override
    public void recordPhase(AlgorithmExecutionPhase phase, Instant start, Instant end) {
        if (phase == null || start == null || end == null || end.isBefore(start)) {
            return;
        }
        double seconds = Duration.between(start, end).toNanos() / NANOS_PER_SECOND;
        this.phaseDuration.record(seconds,
                this.phaseAttributes(phase, OpenTelemetryAlgorithmExecutionTelemetry.OUTCOME_COMPLETED));
        this.tracer.spanBuilder(OpenTelemetryAlgorithmExecutionTelemetry.PHASE_SPAN_PREFIX + phase.getName())
                .setStartTimestamp(start)
                .setAttribute(OpenTelemetryAlgorithmExecutionTelemetry.SPAN_PHASE, phase.getName())
                .setAttribute(OpenTelemetryAlgorithmExecutionTelemetry.SPAN_OUTCOME,
                        OpenTelemetryAlgorithmExecutionTelemetry.OUTCOME_COMPLETED)
                .startSpan()
                .end(end);
    }

    /**
     * Records a phase measured by the algorithm process, as a metric and as an attribute of the
     * execution span (e.g. {@code routewaste.algorithm.reported.solveMillis}).
     *
     * @param phase    phase reported by the algorithm
     * @param duration measured duration
     */
    @Override
    public void recordReportedPhase(AlgorithmExecutionPhase phase, Duration duration) {
        if (phase == null || !phase.isReportedByAlgorithm() || duration == null || duration.isNegative()) {
            return;
        }
        double seconds = duration.toMillis() / MILLIS_PER_SECOND;
        this.phaseDuration.record(seconds,
                this.phaseAttributes(phase, OpenTelemetryAlgorithmExecutionTelemetry.OUTCOME_COMPLETED));
        this.span.setAttribute(
                OpenTelemetryAlgorithmExecutionTelemetry.SPAN_REPORTED_PHASE_PREFIX + phase.getReportedKey(),
                duration.toMillis());
    }

    /**
     * Marks the execution as failed and records the cause on the execution span.
     *
     * @param cause failure that stopped the execution
     */
    @Override
    public void markFailed(Throwable cause) {
        this.failed = true;
        if (cause != null) {
            this.span.recordException(cause);
        }
        this.span.setStatus(StatusCode.ERROR);
    }

    /**
     * Records the total duration and outcome, then ends the execution span.
     */
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        String outcome = this.failed
                ? OpenTelemetryAlgorithmExecutionTelemetry.OUTCOME_FAILED
                : OpenTelemetryAlgorithmExecutionTelemetry.OUTCOME_COMPLETED;
        Duration total = Duration.between(this.startedAt, Instant.now());
        double seconds = Math.max(total.toNanos(), NO_DURATION) / NANOS_PER_SECOND;
        this.executionDuration.record(seconds, Attributes.of(
                OpenTelemetryAlgorithmExecutionTelemetry.METRIC_RUNNER, this.runnerName,
                OpenTelemetryAlgorithmExecutionTelemetry.METRIC_OUTCOME, outcome));
        this.span.setAttribute(OpenTelemetryAlgorithmExecutionTelemetry.SPAN_OUTCOME, outcome);
        this.scope.close();
        this.span.end();
    }

    /**
     * Builds the metric attributes of a phase measurement.
     *
     * @param phase   measured phase
     * @param outcome phase outcome
     * @return metric attributes
     */
    private Attributes phaseAttributes(AlgorithmExecutionPhase phase, String outcome) {
        return Attributes.of(
                OpenTelemetryAlgorithmExecutionTelemetry.METRIC_RUNNER, this.runnerName,
                OpenTelemetryAlgorithmExecutionTelemetry.METRIC_PHASE, phase.getName(),
                OpenTelemetryAlgorithmExecutionTelemetry.METRIC_OUTCOME, outcome);
    }
}
