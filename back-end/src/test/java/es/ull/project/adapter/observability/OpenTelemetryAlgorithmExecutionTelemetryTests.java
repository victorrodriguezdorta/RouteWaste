package es.ull.project.adapter.observability;

import es.ull.project.application.repository.observability.AlgorithmExecutionDescriptor;
import es.ull.project.application.repository.observability.AlgorithmExecutionObservation;
import es.ull.project.application.repository.observability.AlgorithmExecutionPhase;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.data.HistogramPointData;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OpenTelemetryAlgorithmExecutionTelemetryTests {

    private static final String RUNNER_NAME = "docker-image";
    private static final String PHASE_RESULT = "result";
    private static final String PHASE_FAILURE_MESSAGE = "phase failed";
    private static final int FACILITIES = 2;
    private static final int VEHICLES = 3;
    private static final int CONTAINERS = 40;
    private static final int DAYS = 7;
    private static final long REPORTED_SOLVE_MILLIS = 1500L;
    private static final long ACCEPTED_SECONDS_AGO = 5L;
    private static final long QUEUE_WAIT_MILLIS = 800L;
    private static final double QUEUE_WAIT_SECONDS = 0.8;
    private static final double SECONDS_DELTA = 1e-9;
    private static final String UNKNOWN_RUNNER = "unknown";

    private InMemorySpanExporter spanExporter;

    private InMemoryMetricReader metricReader;

    private OpenTelemetrySdk openTelemetrySdk;

    private OpenTelemetryAlgorithmExecutionTelemetry telemetry;

    /**
     * Should create the adapter over an in-memory OpenTelemetry SDK.
     */
    @BeforeEach
    void setUp() {
        this.spanExporter = InMemorySpanExporter.create();
        this.metricReader = InMemoryMetricReader.create();
        this.openTelemetrySdk = OpenTelemetrySdk.builder()
                .setTracerProvider(SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(this.spanExporter))
                        .build())
                .setMeterProvider(SdkMeterProvider.builder().registerMetricReader(this.metricReader).build())
                .build();
        this.telemetry = new OpenTelemetryAlgorithmExecutionTelemetry(this.openTelemetrySdk);
    }

    /**
     * Should release the in-memory SDK.
     */
    @AfterEach
    void tearDown() {
        this.openTelemetrySdk.close();
    }

    /**
     * Should reject a missing OpenTelemetry instance.
     */
    @Test
    void constructorRejectsMissingArguments() {
        assertThrows(IllegalArgumentException.class, () -> new OpenTelemetryAlgorithmExecutionTelemetry(null));
    }

    /**
     * Should start the execution span at the acceptance time and measure the total from it.
     */
    @Test
    void executionStartsAtTheAcceptanceTime() {
        Instant acceptedAt = Instant.now().minusSeconds(ACCEPTED_SECONDS_AGO);
        this.telemetry.startExecution(this.descriptor(UUID.randomUUID()), acceptedAt).close();
        SpanData execution = this.span(OpenTelemetryAlgorithmExecutionTelemetry.EXECUTION_SPAN_NAME);
        assertEquals(acceptedAt, Instant.ofEpochSecond(0L, execution.getStartEpochNanos()));
        assertTrue(this.points(OpenTelemetryAlgorithmExecutionTelemetry.EXECUTION_DURATION_METRIC).get(0).getSum()
                >= ACCEPTED_SECONDS_AGO);
    }

    /**
     * Should record a phase that already happened as a child span with its real start and end.
     */
    @Test
    void recordedPhaseKeepsItsTimestamps() {
        Instant start = Instant.now().minusSeconds(ACCEPTED_SECONDS_AGO);
        Instant end = start.plusMillis(QUEUE_WAIT_MILLIS);
        try (AlgorithmExecutionObservation observation =
                this.telemetry.startExecution(this.descriptor(UUID.randomUUID()), start)) {
            observation.recordPhase(AlgorithmExecutionPhase.QUEUE_WAIT, start, end);
            observation.recordPhase(AlgorithmExecutionPhase.DELIVER_RESULT, end, start);
            observation.recordPhase(AlgorithmExecutionPhase.RUN_ALGORITHM, null, end);
        }
        SpanData execution = this.span(OpenTelemetryAlgorithmExecutionTelemetry.EXECUTION_SPAN_NAME);
        SpanData queueWait = this.span(OpenTelemetryAlgorithmExecutionTelemetry.PHASE_SPAN_PREFIX
                + AlgorithmExecutionPhase.QUEUE_WAIT.getName());
        assertEquals(execution.getSpanId(), queueWait.getParentSpanId());
        assertEquals(start, Instant.ofEpochSecond(0L, queueWait.getStartEpochNanos()));
        assertEquals(end, Instant.ofEpochSecond(0L, queueWait.getEndEpochNanos()));
        List<HistogramPointData> phasePoints = this.points(OpenTelemetryAlgorithmExecutionTelemetry.PHASE_DURATION_METRIC);
        assertEquals(1, phasePoints.size());
        assertEquals(QUEUE_WAIT_SECONDS, phasePoints.get(0).getSum(), SECONDS_DELTA);
    }

    /**
     * Should label executions without runner name as unknown.
     */
    @Test
    void missingRunnerNameIsRecordedAsUnknown() {
        this.telemetry.startExecution(
                new AlgorithmExecutionDescriptor(UUID.randomUUID(), null, FACILITIES, VEHICLES, CONTAINERS, DAYS),
                Instant.now()).close();
        assertEquals(UNKNOWN_RUNNER, this.span(OpenTelemetryAlgorithmExecutionTelemetry.EXECUTION_SPAN_NAME)
                .getAttributes().get(OpenTelemetryAlgorithmExecutionTelemetry.SPAN_RUNNER));
    }

    /**
     * Should create phase spans as children of the execution span and record both histograms.
     */
    @Test
    void completedExecutionRecordsSpansAndMetrics() {
        UUID planId = UUID.randomUUID();
        try (AlgorithmExecutionObservation observation = this.telemetry.startExecution(this.descriptor(planId), Instant.now())) {
            String result = observation.observePhase(AlgorithmExecutionPhase.RUN_ALGORITHM, () -> PHASE_RESULT);
            assertEquals(PHASE_RESULT, result);
            observation.recordReportedPhase(AlgorithmExecutionPhase.ALGORITHM_SOLVE,
                    Duration.ofMillis(REPORTED_SOLVE_MILLIS));
        }
        SpanData execution = this.span(OpenTelemetryAlgorithmExecutionTelemetry.EXECUTION_SPAN_NAME);
        SpanData phase = this.span(OpenTelemetryAlgorithmExecutionTelemetry.PHASE_SPAN_PREFIX
                + AlgorithmExecutionPhase.RUN_ALGORITHM.getName());
        assertEquals(execution.getSpanId(), phase.getParentSpanId());
        assertEquals(planId.toString(),
                execution.getAttributes().get(OpenTelemetryAlgorithmExecutionTelemetry.SPAN_PLAN_ID));
        assertEquals(RUNNER_NAME,
                execution.getAttributes().get(OpenTelemetryAlgorithmExecutionTelemetry.SPAN_RUNNER));
        assertEquals((long) CONTAINERS,
                execution.getAttributes().get(OpenTelemetryAlgorithmExecutionTelemetry.SPAN_CONTAINERS));
        assertEquals(REPORTED_SOLVE_MILLIS, execution.getAttributes().get(AttributeKey.longKey(
                OpenTelemetryAlgorithmExecutionTelemetry.SPAN_REPORTED_PHASE_PREFIX
                        + AlgorithmExecutionPhase.ALGORITHM_SOLVE.getReportedKey())));
        List<HistogramPointData> executionPoints =
                this.points(OpenTelemetryAlgorithmExecutionTelemetry.EXECUTION_DURATION_METRIC);
        assertEquals(1, executionPoints.size());
        assertEquals(OpenTelemetryAlgorithmExecutionTelemetry.OUTCOME_COMPLETED, executionPoints.get(0)
                .getAttributes().get(OpenTelemetryAlgorithmExecutionTelemetry.METRIC_OUTCOME));
        assertEquals(RUNNER_NAME, executionPoints.get(0)
                .getAttributes().get(OpenTelemetryAlgorithmExecutionTelemetry.METRIC_RUNNER));
        List<HistogramPointData> phasePoints =
                this.points(OpenTelemetryAlgorithmExecutionTelemetry.PHASE_DURATION_METRIC);
        assertEquals(2, phasePoints.size());
    }

    /**
     * Should rethrow a failing phase and record the phase and the execution as failed.
     */
    @Test
    void failedPhaseIsRethrownAndRecordedAsFailed() {
        RuntimeException failure = new IllegalStateException(PHASE_FAILURE_MESSAGE);
        try (AlgorithmExecutionObservation observation =
                this.telemetry.startExecution(this.descriptor(UUID.randomUUID()), Instant.now())) {
            RuntimeException thrown = assertThrows(RuntimeException.class,
                    () -> observation.observePhase(AlgorithmExecutionPhase.PERSIST_RESULT, () -> {
                        throw failure;
                    }));
            assertEquals(failure, thrown);
            observation.markFailed(thrown);
        }
        SpanData phase = this.span(OpenTelemetryAlgorithmExecutionTelemetry.PHASE_SPAN_PREFIX
                + AlgorithmExecutionPhase.PERSIST_RESULT.getName());
        SpanData execution = this.span(OpenTelemetryAlgorithmExecutionTelemetry.EXECUTION_SPAN_NAME);
        assertEquals(StatusCode.ERROR, phase.getStatus().getStatusCode());
        assertEquals(StatusCode.ERROR, execution.getStatus().getStatusCode());
        assertEquals(OpenTelemetryAlgorithmExecutionTelemetry.OUTCOME_FAILED,
                execution.getAttributes().get(OpenTelemetryAlgorithmExecutionTelemetry.SPAN_OUTCOME));
        assertEquals(OpenTelemetryAlgorithmExecutionTelemetry.OUTCOME_FAILED,
                this.points(OpenTelemetryAlgorithmExecutionTelemetry.PHASE_DURATION_METRIC).get(0)
                        .getAttributes().get(OpenTelemetryAlgorithmExecutionTelemetry.METRIC_OUTCOME));
    }

    /**
     * Should record the execution only once when closed twice.
     */
    @Test
    void closeIsIdempotent() {
        AlgorithmExecutionObservation observation =
                this.telemetry.startExecution(this.descriptor(UUID.randomUUID()), Instant.now());
        observation.close();
        observation.close();
        assertEquals(1, this.spanExporter.getFinishedSpanItems().size());
        assertEquals(1L, this.points(OpenTelemetryAlgorithmExecutionTelemetry.EXECUTION_DURATION_METRIC)
                .get(0).getCount());
    }

    /**
     * Builds a problem size descriptor.
     *
     * @param planId plan identifier
     * @return descriptor
     */
    private AlgorithmExecutionDescriptor descriptor(UUID planId) {
        return new AlgorithmExecutionDescriptor(planId, RUNNER_NAME, FACILITIES, VEHICLES, CONTAINERS, DAYS);
    }

    /**
     * Returns the finished span with the given name.
     *
     * @param name span name
     * @return span data
     */
    private SpanData span(String name) {
        return this.spanExporter.getFinishedSpanItems().stream()
                .filter(span -> name.equals(span.getName()))
                .findFirst()
                .orElseThrow();
    }

    /**
     * Returns the histogram points of the given metric.
     *
     * @param metricName metric name
     * @return histogram points
     */
    private List<HistogramPointData> points(String metricName) {
        return this.metricReader.collectAllMetrics().stream()
                .filter(metric -> metricName.equals(metric.getName()))
                .map(MetricData::getHistogramData)
                .flatMap(histogram -> histogram.getPoints().stream())
                .map(HistogramPointData.class::cast)
                .toList();
    }
}
