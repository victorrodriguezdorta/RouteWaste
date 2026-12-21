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
import java.util.function.Supplier;

/**
 * Observation of one algorithm execution backed by an OpenTelemetry span.
 *
 * <p>The execution span is current on the creating thread until {@link #close()}, so spans created
 * meanwhile (phases, and MongoDB or HTTP spans from the Java agent) become its children.
 */
class OpenTelemetryAlgorithmExecutionObservation implements AlgorithmExecutionObservation {

    private static final double NANOS_PER_SECOND = 1_000_000_000.0;
    private static final double MILLIS_PER_SECOND = 1_000.0;

    private final Tracer tracer;
    private final DoubleHistogram executionDuration;
    private final DoubleHistogram phaseDuration;
    private final String runnerName;
    private final Span span;
    private final Scope scope;
    private final long startNanos;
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
     */
    OpenTelemetryAlgorithmExecutionObservation(
            Tracer tracer,
            DoubleHistogram executionDuration,
            DoubleHistogram phaseDuration,
            String runnerName,
            Span span) {
        this.tracer = tracer;
        this.executionDuration = executionDuration;
        this.phaseDuration = phaseDuration;
        this.runnerName = runnerName;
        this.span = span;
        this.scope = span.makeCurrent();
        this.startNanos = System.nanoTime();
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
        double seconds = (System.nanoTime() - this.startNanos) / NANOS_PER_SECOND;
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
