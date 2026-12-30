package es.ull.project.application.algorithm;

import es.ull.project.adapter.memory.InMemoryInfrastructurePlanRepository;
import es.ull.project.adapter.observability.OpenTelemetryAlgorithmExecutionTelemetry;
import es.ull.project.application.repository.infrastructureplan.InfrastructurePlanExecutionNotifier;
import es.ull.project.application.repository.observability.AlgorithmExecutionDescriptor;
import es.ull.project.application.repository.observability.AlgorithmExecutionPhase;
import es.ull.project.application.service.algorithm.CompleteAlgorithmExecutionService;
import es.ull.project.application.service.algorithm.CreatePendingInfrastructurePlanService;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTimeline;
import es.ull.project.application.usecase.algorithm.PersistAlgorithmExecutionResultUseCase;
import es.ull.project.domain.entity.InfrastructurePlan;
import es.ull.project.domain.enumerate.InfrastructurePlanExecutionState;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.algorithm.AveragePickupTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.AverageTransferTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.CollectionStartTime;
import es.ull.project.domain.valueobject.algorithm.GreedyWeights;
import es.ull.project.domain.valueobject.algorithm.NumberOfDays;
import es.ull.project.domain.valueobject.cost.MaximumBudget;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import org.mockito.Mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CompleteAlgorithmExecutionServiceTests {

    private static final String RUNNER_NAME = "rabbitmq";
    private static final String PHASE_METRIC_NAME = "routewaste.algorithm.phase.duration";
    private static final String EXECUTION_METRIC_NAME = "routewaste.algorithm.execution.duration";
    private static final String EXECUTION_SPAN_NAME = "algorithm.execution";
    private static final AttributeKey<String> PHASE_KEY = AttributeKey.stringKey("phase");
    private static final AttributeKey<String> RUNNER_KEY = AttributeKey.stringKey("runner");
    private static final AttributeKey<String> OUTCOME_KEY = AttributeKey.stringKey("outcome");
    private static final String OUTCOME_COMPLETED = "completed";
    private static final String OUTCOME_FAILED = "failed";
    private static final String ALGORITHM_OUTPUT =
            "{\"clusters\":[],\"dailyPlans\":[],\"executionMetrics\":{\"parseMillis\":4,\"solveMillis\":25,\"serializeMillis\":3}}";
    private static final String WORKER_ERROR = "Algorithm execution failed: bad problem";
    private static final String MONGO_DOWN = "MongoDB is down";
    private static final String REQUEST_JSON = "{\"numberOfDays\":3}";
    private static final int DAYS = 3;
    private static final int PICKUP_MINUTES = 10;
    private static final int TRANSFER_MINUTES = 5;
    private static final int START_HOUR = 8;
    private static final double BUDGET = 1000.0;
    private static final int FACILITIES = 1;
    private static final int VEHICLES = 2;
    private static final int CONTAINERS = 30;
    private static final long RECEIVED_EPOCH_SECONDS = 1_800_000_010L;
    private static final long ACCEPTED_SECONDS_BEFORE = 10L;
    private static final long RESOLVE_MILLIS = 20L;
    private static final long SERIALIZE_MILLIS = 5L;
    private static final long CREATE_PLAN_MILLIS = 15L;
    private static final long QUEUE_WAIT_MILLIS = 3_000L;
    private static final long RUN_MILLIS = 60L;
    private static final long DEMAND_REQUESTED_AFTER_SERIALIZE_MILLIS = 5L;
    private static final double MILLIS_PER_SECOND = 1000.0;
    private static final double SECONDS_DELTA = 1e-9;

    @Mock
    private PersistAlgorithmExecutionResultUseCase persistAlgorithmExecutionResultUseCase;

    @Mock
    private InfrastructurePlanExecutionNotifier executionNotifier;

    private InMemoryInfrastructurePlanRepository infrastructurePlanRepository;

    private InMemorySpanExporter spanExporter;

    private InMemoryMetricReader metricReader;

    private OpenTelemetrySdk openTelemetrySdk;

    private CompleteAlgorithmExecutionService service;

    /**
     * Should build the service over an in-memory plan store and in-memory telemetry.
     */
    @BeforeEach
    void setUp() {
        this.infrastructurePlanRepository = new InMemoryInfrastructurePlanRepository();
        this.spanExporter = InMemorySpanExporter.create();
        this.metricReader = InMemoryMetricReader.create();
        this.openTelemetrySdk = OpenTelemetrySdk.builder()
                .setTracerProvider(SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(this.spanExporter))
                        .build())
                .setMeterProvider(SdkMeterProvider.builder().registerMetricReader(this.metricReader).build())
                .build();
        this.service = new CompleteAlgorithmExecutionService(
                this.persistAlgorithmExecutionResultUseCase,
                this.infrastructurePlanRepository,
                this.executionNotifier,
                new OpenTelemetryAlgorithmExecutionTelemetry(this.openTelemetrySdk),
                Clock.fixed(Instant.ofEpochSecond(RECEIVED_EPOCH_SECONDS), ZoneOffset.UTC));
    }

    /**
     * Should release the in-memory telemetry.
     */
    @AfterEach
    void tearDown() {
        this.openTelemetrySdk.close();
    }

    /**
     * Should move a queued plan to RUNNING once, and ignore later start events.
     */
    @Test
    void markStartedMovesAQueuedPlanToRunningOnce() {
        InfrastructurePlan plan = this.queuedPlan();

        assertTrue(this.service.markStarted(plan.getId()));
        assertFalse(this.service.markStarted(plan.getId()));
        assertFalse(this.service.markStarted(UUID.randomUUID()));

        assertEquals(InfrastructurePlanExecutionState.RUNNING,
                this.infrastructurePlanRepository.findById(plan.getId()).orElseThrow().getExecutionState());
        verify(this.executionNotifier).notifyPlanUpdated(plan.getId(), InfrastructurePlanExecutionState.RUNNING, null);
    }

    /**
     * Should store the solution with the parameters of the plan, notify it and record every phase.
     */
    @Test
    void completeStoresTheResultAndRecordsThePhases() {
        InfrastructurePlan plan = this.queuedPlan();
        when(this.persistAlgorithmExecutionResultUseCase.complete(any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> this.completed(plan));

        this.service.complete(this.ticket(plan.getId()), new AlgorithmJsonPayload(ALGORITHM_OUTPUT));

        verify(this.persistAlgorithmExecutionResultUseCase).complete(
                eq(plan.getId()),
                eq(new AlgorithmJsonPayload(ALGORITHM_OUTPUT)),
                eq(new NumberOfDays(DAYS)),
                eq(new AveragePickupTimeMinutes(PICKUP_MINUTES)),
                eq(new MaximumBudget(BUDGET)),
                eq(new AlgorithmJsonPayload(REQUEST_JSON)));
        verify(this.executionNotifier).notifyPlanUpdated(plan.getId(), InfrastructurePlanExecutionState.COMPLETED, null);
        Map<String, Double> phases = this.phaseSums();
        assertEquals(Set.of(
                AlgorithmExecutionPhase.RESOLVE_ENTITIES.getName(),
                AlgorithmExecutionPhase.SERIALIZE_PAYLOAD.getName(),
                AlgorithmExecutionPhase.CREATE_PLAN.getName(),
                AlgorithmExecutionPhase.QUEUE_WAIT.getName(),
                AlgorithmExecutionPhase.RUN_ALGORITHM.getName(),
                AlgorithmExecutionPhase.DELIVER_RESULT.getName(),
                AlgorithmExecutionPhase.PERSIST_RESULT.getName(),
                AlgorithmExecutionPhase.ALGORITHM_PARSE.getName(),
                AlgorithmExecutionPhase.ALGORITHM_SOLVE.getName(),
                AlgorithmExecutionPhase.ALGORITHM_SERIALIZE.getName()), phases.keySet());
        assertEquals(QUEUE_WAIT_MILLIS / 1000.0, phases.get(AlgorithmExecutionPhase.QUEUE_WAIT.getName()), 1e-9);
        assertEquals(RUN_MILLIS / 1000.0, phases.get(AlgorithmExecutionPhase.RUN_ALGORITHM.getName()), 1e-9);
        HistogramPointData execution = this.points(EXECUTION_METRIC_NAME).get(0);
        assertEquals(RUNNER_NAME, execution.getAttributes().get(RUNNER_KEY));
        assertEquals(OUTCOME_COMPLETED, execution.getAttributes().get(OUTCOME_KEY));
        SpanData span = this.spanExporter.getFinishedSpanItems().stream()
                .filter(candidate -> EXECUTION_SPAN_NAME.equals(candidate.getName()))
                .findFirst()
                .orElseThrow();
        assertEquals(this.acceptedAt(), Instant.ofEpochSecond(0L, span.getStartEpochNanos()));
    }

    /**
     * Should split the time between the plan creation and the dispatch of the algorithm into
     * create-plan and predict-demand when the execution predicted the daily demand first.
     */
    @Test
    void completeRecordsThePredictDemandPhase() {
        InfrastructurePlan plan = this.queuedPlan();
        when(this.persistAlgorithmExecutionResultUseCase.complete(any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> this.completed(plan));
        AlgorithmExecutionTicket ticket = this.ticket(plan.getId());
        AlgorithmExecutionTimeline timeline = ticket.timeline();
        Instant demandRequestedAt = timeline.payloadSerializedAt().plusMillis(DEMAND_REQUESTED_AFTER_SERIALIZE_MILLIS);

        this.service.complete(ticket.withTimeline(timeline.withDemandRequestedAt(demandRequestedAt)),
                new AlgorithmJsonPayload(ALGORITHM_OUTPUT));

        Map<String, Double> phases = this.phaseSums();
        assertEquals(DEMAND_REQUESTED_AFTER_SERIALIZE_MILLIS / MILLIS_PER_SECOND,
                phases.get(AlgorithmExecutionPhase.CREATE_PLAN.getName()), SECONDS_DELTA);
        assertEquals((CREATE_PLAN_MILLIS - DEMAND_REQUESTED_AFTER_SERIALIZE_MILLIS) / MILLIS_PER_SECOND,
                phases.get(AlgorithmExecutionPhase.PREDICT_DEMAND.getName()), SECONDS_DELTA);
    }

    /**
     * Should ignore results of deleted plans and of plans that are no longer in progress.
     */
    @Test
    void completeIgnoresDeletedAndFinishedPlans() {
        InfrastructurePlan finished = this.queuedPlan();
        finished.markExecutionCompleted();
        this.infrastructurePlanRepository.save(finished);

        this.service.complete(this.ticket(UUID.randomUUID()), new AlgorithmJsonPayload(ALGORITHM_OUTPUT));
        this.service.complete(this.ticket(finished.getId()), new AlgorithmJsonPayload(ALGORITHM_OUTPUT));
        this.service.fail(this.ticket(finished.getId()), new InfrastructurePlanFailureReason(WORKER_ERROR));

        verifyNoInteractions(this.persistAlgorithmExecutionResultUseCase, this.executionNotifier);
        assertTrue(this.points(EXECUTION_METRIC_NAME).isEmpty());
    }

    /**
     * Should fail the plan when the solution cannot be stored.
     */
    @Test
    void completeFailsThePlanWhenTheResultCannotBeStored() {
        InfrastructurePlan plan = this.queuedPlan();
        when(this.persistAlgorithmExecutionResultUseCase.complete(any(), any(), any(), any(), any(), any()))
                .thenThrow(new IllegalArgumentException(MONGO_DOWN));
        when(this.persistAlgorithmExecutionResultUseCase.markExecutionFailed(any(), any()))
                .thenAnswer(invocation -> this.failed(plan, invocation.getArgument(1)));

        this.service.complete(this.ticket(plan.getId()), new AlgorithmJsonPayload(ALGORITHM_OUTPUT));

        ArgumentCaptor<InfrastructurePlanFailureReason> reason = ArgumentCaptor.forClass(InfrastructurePlanFailureReason.class);
        verify(this.persistAlgorithmExecutionResultUseCase).markExecutionFailed(eq(plan.getId()), reason.capture());
        assertTrue(reason.getValue().getValue().endsWith(MONGO_DOWN));
        verify(this.executionNotifier).notifyPlanUpdated(eq(plan.getId()), eq(InfrastructurePlanExecutionState.FAILED), any());
        assertEquals(OUTCOME_FAILED, this.points(EXECUTION_METRIC_NAME).get(0).getAttributes().get(OUTCOME_KEY));
    }

    /**
     * Should propagate the error when not even the failure can be stored, so the runner retries.
     */
    @Test
    void completePropagatesWhenNothingCanBeStored() {
        InfrastructurePlan plan = this.queuedPlan();
        when(this.persistAlgorithmExecutionResultUseCase.complete(any(), any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException(MONGO_DOWN));
        when(this.persistAlgorithmExecutionResultUseCase.markExecutionFailed(any(), any()))
                .thenThrow(new IllegalStateException(MONGO_DOWN));

        assertThrows(IllegalStateException.class,
                () -> this.service.complete(this.ticket(plan.getId()), new AlgorithmJsonPayload(ALGORITHM_OUTPUT)));
        verify(this.executionNotifier, never()).notifyPlanUpdated(any(), any(), any());
    }

    /**
     * Should fail the plan with the reason reported by the runner.
     */
    @Test
    void failMarksThePlanAsFailed() {
        InfrastructurePlan plan = this.queuedPlan();
        InfrastructurePlanFailureReason reason = new InfrastructurePlanFailureReason(WORKER_ERROR);
        when(this.persistAlgorithmExecutionResultUseCase.markExecutionFailed(plan.getId(), reason))
                .thenAnswer(invocation -> this.failed(plan, reason));

        this.service.fail(this.ticket(plan.getId()), reason);

        verify(this.executionNotifier).notifyPlanUpdated(plan.getId(), InfrastructurePlanExecutionState.FAILED, reason);
        assertEquals(OUTCOME_FAILED, this.points(EXECUTION_METRIC_NAME).get(0).getAttributes().get(OUTCOME_KEY));
        assertTrue(this.phaseSums().containsKey(AlgorithmExecutionPhase.QUEUE_WAIT.getName()));
    }

    /**
     * Should reject missing arguments.
     */
    @Test
    void rejectsMissingArguments() {
        AlgorithmExecutionTicket ticket = this.ticket(UUID.randomUUID());
        assertThrows(IllegalArgumentException.class, () -> this.service.complete(null, new AlgorithmJsonPayload(ALGORITHM_OUTPUT)));
        assertThrows(IllegalArgumentException.class, () -> this.service.complete(ticket, null));
        assertThrows(IllegalArgumentException.class, () -> this.service.fail(null, new InfrastructurePlanFailureReason(WORKER_ERROR)));
        assertThrows(IllegalArgumentException.class, () -> this.service.fail(ticket, null));
        assertFalse(this.service.markStarted(null));
        verify(this.executionNotifier, never()).notifyPlanUpdated(any(), any(), isNull());
    }

    private InfrastructurePlan queuedPlan() {
        return new CreatePendingInfrastructurePlanService(this.infrastructurePlanRepository).createPending(
                new NumberOfDays(DAYS),
                new AveragePickupTimeMinutes(PICKUP_MINUTES),
                new CollectionStartTime(LocalTime.of(START_HOUR, 0)),
                new AverageTransferTimeMinutes(TRANSFER_MINUTES),
                GreedyWeights.defaultWeights(),
                new MaximumBudget(BUDGET),
                new AlgorithmJsonPayload(REQUEST_JSON), null);
    }

    private InfrastructurePlan completed(InfrastructurePlan plan) {
        plan.markExecutionCompleted();
        return this.infrastructurePlanRepository.save(plan);
    }

    private InfrastructurePlan failed(InfrastructurePlan plan, InfrastructurePlanFailureReason reason) {
        plan.markExecutionFailed(reason.getValue());
        return this.infrastructurePlanRepository.save(plan);
    }

    private Instant acceptedAt() {
        return Instant.ofEpochSecond(RECEIVED_EPOCH_SECONDS - ACCEPTED_SECONDS_BEFORE);
    }

    private AlgorithmExecutionTicket ticket(UUID planId) {
        Instant accepted = this.acceptedAt();
        Instant resolved = accepted.plusMillis(RESOLVE_MILLIS);
        Instant serialized = resolved.plusMillis(SERIALIZE_MILLIS);
        Instant dispatched = serialized.plusMillis(CREATE_PLAN_MILLIS);
        Instant started = dispatched.plusMillis(QUEUE_WAIT_MILLIS);
        Instant finished = started.plusMillis(RUN_MILLIS);
        return new AlgorithmExecutionTicket(
                new AlgorithmExecutionDescriptor(planId, RUNNER_NAME, FACILITIES, VEHICLES, CONTAINERS, DAYS),
                new AlgorithmExecutionTimeline(accepted, resolved, serialized, dispatched, started, finished));
    }

    private Map<String, Double> phaseSums() {
        return this.points(PHASE_METRIC_NAME).stream()
                .collect(Collectors.toMap(point -> point.getAttributes().get(PHASE_KEY), HistogramPointData::getSum));
    }

    private List<HistogramPointData> points(String metricName) {
        return this.metricReader.collectAllMetrics().stream()
                .filter(metric -> metricName.equals(metric.getName()))
                .map(MetricData::getHistogramData)
                .flatMap(histogram -> histogram.getPoints().stream())
                .map(HistogramPointData.class::cast)
                .toList();
    }
}
