package es.ull.project.application.algorithm;

import es.ull.project.adapter.observability.OpenTelemetryAlgorithmExecutionTelemetry;
import es.ull.project.application.repository.algorithm.AlgorithmExecutionPayloadSerializer;
import es.ull.project.application.repository.infrastructureplan.InfrastructurePlanExecutionNotifier;
import es.ull.project.application.service.algorithm.RunAlgorithmExecutionJobService;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionJobCommand;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionResult;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionSelection;
import es.ull.project.application.usecase.algorithm.ExecuteAlgorithmUseCase;
import es.ull.project.application.usecase.algorithm.PersistAlgorithmExecutionResultUseCase;
import es.ull.project.application.usecase.algorithm.RunAlgorithmUseCase;
import es.ull.project.domain.entity.InfrastructurePlan;
import es.ull.project.domain.enumerate.InfrastructurePlanExecutionState;
import es.ull.project.domain.enumerate.InfrastructurePlanValidityState;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.algorithm.AveragePickupTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.AverageTransferTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.CollectionStartTime;
import es.ull.project.domain.valueobject.algorithm.GreedyWeights;
import es.ull.project.domain.valueobject.algorithm.NumberOfDays;
import es.ull.project.domain.valueobject.cost.MaximumBudget;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import es.ull.project.domain.valueobject.time.PlanningPeriod;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.data.HistogramPointData;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import org.mockito.Mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RunAlgorithmExecutionJobServiceTests {

    private static final String DOCKER_FAILED_MESSAGE = "Docker failed";
    private static final String RUNNER_NAME = "test-runner";
    private static final String EXECUTION_SPAN_NAME = "algorithm.execution";
    private static final String PHASE_METRIC_NAME = "routewaste.algorithm.phase.duration";
    private static final AttributeKey<String> PHASE_KEY = AttributeKey.stringKey("phase");
    private static final AttributeKey<String> SPAN_OUTCOME_KEY = AttributeKey.stringKey("routewaste.algorithm.outcome");
    private static final String ALGORITHM_OUTPUT_WITH_METRICS =
            "{\"clusters\":[],\"dailyPlans\":[],"
                    + "\"executionMetrics\":{\"jvmStartupMillis\":120,\"readInputMillis\":3,"
                    + "\"parseMillis\":10,\"solveMillis\":250,\"serializeMillis\":7}}";

    @Mock
    private ExecuteAlgorithmUseCase executeAlgorithmUseCase;

    @Mock
    private RunAlgorithmUseCase runAlgorithmUseCase;

    @Mock
    private PersistAlgorithmExecutionResultUseCase persistAlgorithmExecutionResultUseCase;

    @Mock
    private InfrastructurePlanExecutionNotifier executionNotifier;

    @Mock
    private AlgorithmExecutionPayloadSerializer payloadSerializer;

    private RunAlgorithmExecutionJobService runAlgorithmExecutionJobService;

    private InMemorySpanExporter spanExporter;

    private InMemoryMetricReader metricReader;

    private OpenTelemetrySdk openTelemetrySdk;

    /**
     * Should create the service under test with mocked collaborators and in-memory telemetry.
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
        this.runAlgorithmExecutionJobService = new RunAlgorithmExecutionJobService(
                this.executeAlgorithmUseCase,
                this.runAlgorithmUseCase,
                this.persistAlgorithmExecutionResultUseCase,
                this.executionNotifier,
                this.payloadSerializer,
                new OpenTelemetryAlgorithmExecutionTelemetry(this.openTelemetrySdk, RUNNER_NAME));
    }

    /**
     * Should release the in-memory telemetry.
     */
    @AfterEach
    void tearDown() {
        this.openTelemetrySdk.close();
    }

    /**
     * Should complete the pending infrastructure plan when the algorithm pipeline succeeds.
     */
    @Test
    void runCompletesPendingPlanWhenPipelineSucceeds() {
        UUID planId = UUID.randomUUID();
        AlgorithmExecutionJobCommand command = new AlgorithmExecutionJobCommand(
                planId,
                List.of(new AlgorithmExecutionSelection(UUID.randomUUID(), List.of(UUID.randomUUID()))),
                List.of(UUID.randomUUID()),
                new NumberOfDays(3),
                new AveragePickupTimeMinutes(10),
                new CollectionStartTime(LocalTime.of(8, 0)),
                new AverageTransferTimeMinutes(10),
                GreedyWeights.defaultWeights(),
                new MaximumBudget(1000.0),
                new AlgorithmJsonPayload("{\"numberOfDays\":3}"));
        when(this.executeAlgorithmUseCase.execute(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new AlgorithmExecutionResult(List.of(), List.of(), new NumberOfDays(3), new AveragePickupTimeMinutes(10),
                        new CollectionStartTime(LocalTime.of(8, 0)), new AverageTransferTimeMinutes(10), GreedyWeights.defaultWeights()));
        when(this.payloadSerializer.serialize(any(), any())).thenReturn(new AlgorithmJsonPayload("{\"processed\":true}"));
        when(this.runAlgorithmUseCase.execute(any())).thenReturn(new AlgorithmJsonPayload(ALGORITHM_OUTPUT_WITH_METRICS));
        InfrastructurePlan completedPlan = new InfrastructurePlan(
                new PlanningPeriod("2026"),
                null,
                new MaximumBudget(1000.0),
                new NumberOfDays(3),
                new AveragePickupTimeMinutes(10),
                null,
                InfrastructurePlanValidityState.VALID,
                InfrastructurePlanExecutionState.COMPLETED);
        when(this.persistAlgorithmExecutionResultUseCase.complete(
                any(), any(), any(), any(), any(), any())).thenReturn(completedPlan);
        this.runAlgorithmExecutionJobService.run(command);
        ArgumentCaptor<UUID> planIdCaptor = ArgumentCaptor.forClass(UUID.class);
        verify(this.persistAlgorithmExecutionResultUseCase).complete(
                planIdCaptor.capture(),
                any(AlgorithmJsonPayload.class),
                eq(new NumberOfDays(3)),
                eq(new AveragePickupTimeMinutes(10)),
                eq(new MaximumBudget(1000.0)),
                eq(command.executionRequestJson()));
        assertEquals(planId, planIdCaptor.getValue());
        SpanData executionSpan = this.findExecutionSpan();
        assertEquals("completed", executionSpan.getAttributes().get(SPAN_OUTCOME_KEY));
        assertEquals(250L, executionSpan.getAttributes()
                .get(AttributeKey.longKey("routewaste.algorithm.reported.solveMillis")));
        Set<String> recordedPhases = this.recordedPhases();
        assertTrue(recordedPhases.containsAll(Set.of(
                "resolve-entities", "serialize-payload", "run-algorithm", "persist-result",
                "algorithm-jvm-startup", "algorithm-read-input", "algorithm-parse",
                "algorithm-solve", "algorithm-serialize")));
    }

    /**
     * Returns the algorithm execution span exported by the in-memory exporter.
     *
     * @return execution span
     */
    private SpanData findExecutionSpan() {
        return this.spanExporter.getFinishedSpanItems().stream()
                .filter(span -> EXECUTION_SPAN_NAME.equals(span.getName()))
                .findFirst()
                .orElseThrow();
    }

    /**
     * Returns the phases recorded in the phase duration histogram.
     *
     * @return recorded phase names
     */
    private Set<String> recordedPhases() {
        return this.metricReader.collectAllMetrics().stream()
                .filter(metric -> PHASE_METRIC_NAME.equals(metric.getName()))
                .map(MetricData::getHistogramData)
                .flatMap(histogram -> histogram.getPoints().stream())
                .map(HistogramPointData::getAttributes)
                .map(attributes -> attributes.get(PHASE_KEY))
                .collect(Collectors.toSet());
    }

    /**
     * Should mark the pending infrastructure plan as failed when the runner throws.
     */
    @Test
    void runMarksPlanFailedWhenRunnerThrows() {
        UUID planId = UUID.randomUUID();
        AlgorithmExecutionJobCommand command = new AlgorithmExecutionJobCommand(
                planId,
                List.of(new AlgorithmExecutionSelection(UUID.randomUUID(), List.of(UUID.randomUUID()))),
                List.of(UUID.randomUUID()),
                new NumberOfDays(1),
                new AveragePickupTimeMinutes(5),
                new CollectionStartTime(LocalTime.of(8, 0)),
                new AverageTransferTimeMinutes(10),
                GreedyWeights.defaultWeights(),
                new MaximumBudget(500.0),
                null);
        when(this.executeAlgorithmUseCase.execute(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new AlgorithmExecutionResult(List.of(), List.of(), new NumberOfDays(1), new AveragePickupTimeMinutes(5),
                        new CollectionStartTime(LocalTime.of(8, 0)), new AverageTransferTimeMinutes(10), GreedyWeights.defaultWeights()));
        when(this.payloadSerializer.serialize(any(), any())).thenReturn(new AlgorithmJsonPayload("{\"processed\":true}"));
        when(this.runAlgorithmUseCase.execute(any())).thenThrow(new RuntimeException(DOCKER_FAILED_MESSAGE));
        InfrastructurePlan failedPlan = new InfrastructurePlan(
                new PlanningPeriod("2026"),
                null,
                new MaximumBudget(500.0),
                new NumberOfDays(1),
                new AveragePickupTimeMinutes(5),
                null,
                InfrastructurePlanValidityState.VALID,
                InfrastructurePlanExecutionState.COMPLETED);
        failedPlan.markExecutionFailed(DOCKER_FAILED_MESSAGE);
        InfrastructurePlanFailureReason failureReason = new InfrastructurePlanFailureReason(DOCKER_FAILED_MESSAGE);
        when(this.persistAlgorithmExecutionResultUseCase.markExecutionFailed(planId, failureReason))
                .thenReturn(failedPlan);
        this.runAlgorithmExecutionJobService.run(command);
        verify(this.persistAlgorithmExecutionResultUseCase).markExecutionFailed(planId, failureReason);
        verify(this.executionNotifier).notifyPlanUpdated(
                eq(failedPlan.getId()), eq(InfrastructurePlanExecutionState.FAILED), eq(failureReason));
        assertEquals("failed", this.findExecutionSpan().getAttributes().get(SPAN_OUTCOME_KEY));
    }
}
