package es.ull.project.adapter.observability;

import es.ull.project.application.repository.observability.AlgorithmExecutionDescriptor;
import es.ull.project.application.repository.observability.AlgorithmExecutionObservation;
import es.ull.project.application.repository.observability.AlgorithmExecutionTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.metrics.DoubleHistogram;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import java.util.List;

/**
 * OpenTelemetry adapter for algorithm execution telemetry.
 *
 * <p>Each execution produces an {@code algorithm.execution} span with one child span per phase,
 * and two histograms (in seconds) exported to Prometheus as
 * {@code routewaste_algorithm_execution_duration_seconds} and
 * {@code routewaste_algorithm_phase_duration_seconds}, labelled by {@code runner},
 * {@code outcome} and {@code phase}.
 *
 * <p>The {@link OpenTelemetry} instance is the one installed by the OpenTelemetry Java agent; without
 * the agent it is a no-op and nothing is exported.
 */
public class OpenTelemetryAlgorithmExecutionTelemetry implements AlgorithmExecutionTelemetry {

    static final String INSTRUMENTATION_SCOPE = "es.ull.project.algorithm";
    static final String EXECUTION_SPAN_NAME = "algorithm.execution";
    static final String PHASE_SPAN_PREFIX = "algorithm.";
    static final String EXECUTION_DURATION_METRIC = "routewaste.algorithm.execution.duration";
    static final String PHASE_DURATION_METRIC = "routewaste.algorithm.phase.duration";
    static final String OUTCOME_COMPLETED = "completed";
    static final String OUTCOME_FAILED = "failed";

    static final AttributeKey<String> METRIC_RUNNER = AttributeKey.stringKey("runner");
    static final AttributeKey<String> METRIC_OUTCOME = AttributeKey.stringKey("outcome");
    static final AttributeKey<String> METRIC_PHASE = AttributeKey.stringKey("phase");

    static final AttributeKey<String> SPAN_PLAN_ID = AttributeKey.stringKey("routewaste.plan.id");
    static final AttributeKey<String> SPAN_RUNNER = AttributeKey.stringKey("routewaste.algorithm.runner");
    static final AttributeKey<String> SPAN_OUTCOME = AttributeKey.stringKey("routewaste.algorithm.outcome");
    static final AttributeKey<String> SPAN_PHASE = AttributeKey.stringKey("routewaste.algorithm.phase");
    static final AttributeKey<Long> SPAN_FACILITIES = AttributeKey.longKey("routewaste.algorithm.facilities");
    static final AttributeKey<Long> SPAN_VEHICLES = AttributeKey.longKey("routewaste.algorithm.vehicles");
    static final AttributeKey<Long> SPAN_CONTAINERS = AttributeKey.longKey("routewaste.algorithm.containers");
    static final AttributeKey<Long> SPAN_DAYS = AttributeKey.longKey("routewaste.algorithm.days");
    static final String SPAN_REPORTED_PHASE_PREFIX = "routewaste.algorithm.reported.";

    private static final String UNIT_SECONDS = "s";
    private static final String EXECUTION_DURATION_DESCRIPTION =
            "Total duration of an algorithm execution job, from entity resolution to persistence";
    private static final String PHASE_DURATION_DESCRIPTION =
            "Duration of each phase of an algorithm execution job";
    private static final String ERROR_OPEN_TELEMETRY_NOT_DEFINED = "OpenTelemetry instance is not defined";
    private static final String ERROR_RUNNER_NAME_NOT_DEFINED = "Algorithm runner name is not defined";

    /**
     * Histogram bucket boundaries in seconds, from a few milliseconds (phases) to minutes (big runs).
     */
    private static final List<Double> DURATION_BUCKETS_SECONDS = List.of(
            0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 0.75, 1.0, 1.5, 2.0, 3.0, 5.0, 7.5,
            10.0, 15.0, 30.0, 60.0, 120.0, 300.0);

    private final Tracer tracer;
    private final DoubleHistogram executionDuration;
    private final DoubleHistogram phaseDuration;
    private final String runnerName;

    /**
     * Creates the telemetry adapter.
     *
     * @param openTelemetry OpenTelemetry instance (agent-provided or no-op)
     * @param runnerName    name of the algorithm runner in use, recorded with every measurement
     */
    public OpenTelemetryAlgorithmExecutionTelemetry(OpenTelemetry openTelemetry, String runnerName) {
        if (openTelemetry == null) {
            throw new IllegalArgumentException(ERROR_OPEN_TELEMETRY_NOT_DEFINED);
        }
        if (runnerName == null || runnerName.isBlank()) {
            throw new IllegalArgumentException(ERROR_RUNNER_NAME_NOT_DEFINED);
        }
        this.tracer = openTelemetry.getTracer(INSTRUMENTATION_SCOPE);
        Meter meter = openTelemetry.getMeter(INSTRUMENTATION_SCOPE);
        this.executionDuration = meter.histogramBuilder(EXECUTION_DURATION_METRIC)
                .setDescription(EXECUTION_DURATION_DESCRIPTION)
                .setUnit(UNIT_SECONDS)
                .setExplicitBucketBoundariesAdvice(DURATION_BUCKETS_SECONDS)
                .build();
        this.phaseDuration = meter.histogramBuilder(PHASE_DURATION_METRIC)
                .setDescription(PHASE_DURATION_DESCRIPTION)
                .setUnit(UNIT_SECONDS)
                .setExplicitBucketBoundariesAdvice(DURATION_BUCKETS_SECONDS)
                .build();
        this.runnerName = runnerName.trim();
    }

    /**
     * Starts the execution span, makes it current and returns the observation that ends it.
     *
     * @param descriptor size of the problem being solved
     * @return observation to close when the execution ends
     */
    @Override
    public AlgorithmExecutionObservation startExecution(AlgorithmExecutionDescriptor descriptor) {
        Span span = this.tracer.spanBuilder(EXECUTION_SPAN_NAME)
                .setAttribute(SPAN_RUNNER, this.runnerName)
                .setAttribute(SPAN_PLAN_ID, String.valueOf(descriptor.planId()))
                .setAttribute(SPAN_FACILITIES, (long) descriptor.facilityCount())
                .setAttribute(SPAN_VEHICLES, (long) descriptor.vehicleCount())
                .setAttribute(SPAN_CONTAINERS, (long) descriptor.containerCount())
                .setAttribute(SPAN_DAYS, (long) descriptor.numberOfDays())
                .startSpan();
        return new OpenTelemetryAlgorithmExecutionObservation(
                this.tracer, this.executionDuration, this.phaseDuration, this.runnerName, span);
    }
}
