package es.ull.project.application.demand;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import es.ull.project.adapter.memory.InMemoryDemandPredictionRepository;
import es.ull.project.adapter.memory.InMemoryInfrastructurePlanRepository;
import es.ull.project.adapter.memory.InMemoryPendingAlgorithmExecutionRepository;
import es.ull.project.adapter.rest.serialization.algorithm.JacksonAlgorithmExecutionPayloadSerializer;
import es.ull.project.application.repository.algorithm.AlgorithmExecutionDispatcher;
import es.ull.project.application.repository.observability.AlgorithmExecutionDescriptor;
import es.ull.project.application.service.algorithm.CreatePendingInfrastructurePlanService;
import es.ull.project.application.service.demand.CompleteDemandPredictionService;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTimeline;
import es.ull.project.application.usecase.algorithm.CompleteAlgorithmExecutionUseCase;
import es.ull.project.application.usecase.demand.DemandPredictionOutcome;
import es.ull.project.application.usecase.demand.PredictedContainerDemand;
import es.ull.project.domain.entity.DemandPrediction;
import es.ull.project.domain.entity.InfrastructurePlan;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.algorithm.AveragePickupTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.AverageTransferTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.CollectionStartTime;
import es.ull.project.domain.valueobject.algorithm.GreedyWeights;
import es.ull.project.domain.valueobject.algorithm.NumberOfDays;
import es.ull.project.domain.valueobject.cost.MaximumBudget;
import es.ull.project.domain.valueobject.demand.ContainerDemandUpdate;
import es.ull.project.domain.valueobject.demand.DailyWasteDemandLitersPerDay;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import org.mockito.Mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Tests of {@link CompleteDemandPredictionService}: applying a daily demand prediction to the
 * algorithm input of a plan (never to the containers) and dispatching its algorithm execution.
 */
@ExtendWith(MockitoExtension.class)
class CompleteDemandPredictionServiceTests {

    private static final String RUNNER_NAME = "rabbitmq";
    private static final String REQUEST_JSON = "{\"numberOfDays\":3}";
    private static final String PREDICTION_JSON = "{\"containers\":[],\"cells\":[],\"sites\":[]}";
    private static final String BROKER_DOWN = "Connection refused";
    private static final String WORKER_ERROR = "Demand prediction failed: empty grid";
    private static final String SELECTED_CONTAINERS = "selectedContainers";
    private static final String FIELD_ID = "id";
    private static final String FIELD_DAILY_DEMAND = "dailyDemandLitersPerDay";
    private static final String FIELD_LITERS_PER_DAY = "litersPerDay";
    private static final double CURRENT_DEMAND = 40.0;
    private static final double OUTSIDE_DEMAND = 25.0;
    private static final double PREDICTED_DEMAND = 55.5;
    private static final double OUTSIDE_PREDICTION = 0.0;
    private static final double DELTA = 1e-9;
    private static final int DAYS = 3;
    private static final int PICKUP_MINUTES = 10;
    private static final int TRANSFER_MINUTES = 5;
    private static final int START_HOUR = 8;
    private static final double BUDGET = 1000.0;
    private static final int FACILITIES = 1;
    private static final int VEHICLES = 1;
    private static final int CONTAINERS = 3;
    private static final int ONE_CHANGE = 1;
    private static final int TWO_APPLIED = 2;
    private static final long ACCEPTED_EPOCH_SECONDS = 1_800_000_000L;
    private static final long DEMAND_REQUESTED_MILLIS = 30L;
    private static final long RECEIVED_EPOCH_SECONDS = 1_800_000_002L;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private AlgorithmExecutionDispatcher algorithmDispatcher;

    @Mock
    private CompleteAlgorithmExecutionUseCase completeAlgorithmExecutionUseCase;

    private InMemoryInfrastructurePlanRepository infrastructurePlanRepository;
    private InMemoryPendingAlgorithmExecutionRepository pendingRepository;
    private InMemoryDemandPredictionRepository demandPredictionRepository;
    private CompleteDemandPredictionService service;
    private final UUID covered = UUID.randomUUID();
    private final UUID outside = UUID.randomUUID();
    private final UUID unchanged = UUID.randomUUID();

    /**
     * Builds the service with in-memory repositories, the real payload serializer and a mocked runner.
     */
    @BeforeEach
    void setUp() {
        this.infrastructurePlanRepository = new InMemoryInfrastructurePlanRepository();
        this.pendingRepository = new InMemoryPendingAlgorithmExecutionRepository();
        this.demandPredictionRepository = new InMemoryDemandPredictionRepository();
        this.service = new CompleteDemandPredictionService(
                this.infrastructurePlanRepository,
                this.pendingRepository,
                this.demandPredictionRepository,
                new JacksonAlgorithmExecutionPayloadSerializer(this.objectMapper),
                this.algorithmDispatcher,
                this.completeAlgorithmExecutionUseCase,
                Clock.fixed(Instant.ofEpochSecond(RECEIVED_EPOCH_SECONDS), ZoneOffset.UTC));
    }

    /**
     * Should store the prediction with the demand each container had in the request, give the
     * covered containers their predicted demand in the algorithm input only, keep the request
     * demand of the others and dispatch the algorithm.
     */
    @Test
    void completeAppliesThePredictionToTheExecutionAndDispatchesTheAlgorithm() throws Exception {
        InfrastructurePlan plan = this.waitingPlan();

        this.service.complete(this.ticket(plan.getId()), this.outcome());

        DemandPrediction prediction = this.demandPredictionRepository.findByInfrastructurePlanId(plan.getId())
                .orElseThrow();
        assertEquals(CONTAINERS, prediction.getContainerUpdates().size());
        assertEquals(ONE_CHANGE, prediction.countChangedContainers());
        assertEquals(TWO_APPLIED, prediction.countAppliedContainers());
        assertEquals(new AlgorithmJsonPayload(PREDICTION_JSON), prediction.getResult());
        ContainerDemandUpdate outsideUpdate = this.updateOf(prediction, this.outside);
        assertEquals(OUTSIDE_DEMAND, outsideUpdate.getPreviousDemand().getLitersPerDay(), DELTA);
        assertFalse(outsideUpdate.isApplied());
        ArgumentCaptor<AlgorithmExecutionTicket> ticket = ArgumentCaptor.forClass(AlgorithmExecutionTicket.class);
        ArgumentCaptor<AlgorithmJsonPayload> payload = ArgumentCaptor.forClass(AlgorithmJsonPayload.class);
        verify(this.algorithmDispatcher).dispatch(ticket.capture(), payload.capture());
        assertEquals(Instant.ofEpochSecond(RECEIVED_EPOCH_SECONDS), ticket.getValue().timeline().dispatchedAt());
        assertEquals(this.demandRequestedAt(), ticket.getValue().timeline().demandRequestedAt());
        JsonNode containers = this.objectMapper.readTree(payload.getValue().getJson()).get(SELECTED_CONTAINERS);
        assertEquals(PREDICTED_DEMAND, this.payloadDemand(containers, this.covered), DELTA);
        assertEquals(OUTSIDE_DEMAND, this.payloadDemand(containers, this.outside), DELTA);
        assertEquals(CURRENT_DEMAND, this.payloadDemand(containers, this.unchanged), DELTA);
        assertTrue(this.pendingRepository.findByInfrastructurePlanId(plan.getId()).isEmpty());
    }

    /**
     * Should skip the predicted containers that are not in the algorithm input of the execution.
     */
    @Test
    void containersOutsideTheRequestAreSkipped() {
        InfrastructurePlan plan = this.waitingPlan();
        DemandPredictionOutcome outcome = new DemandPredictionOutcome(List.of(
                new PredictedContainerDemand(this.covered, new DailyWasteDemandLitersPerDay(PREDICTED_DEMAND), false),
                new PredictedContainerDemand(UUID.randomUUID(), new DailyWasteDemandLitersPerDay(PREDICTED_DEMAND), false)),
                new AlgorithmJsonPayload(PREDICTION_JSON));

        this.service.complete(this.ticket(plan.getId()), outcome);

        DemandPrediction prediction = this.demandPredictionRepository.findByInfrastructurePlanId(plan.getId())
                .orElseThrow();
        assertEquals(ONE_CHANGE, prediction.getContainerUpdates().size());
        assertEquals(this.covered, prediction.getContainerUpdates().get(0).getContainerId());
        verify(this.algorithmDispatcher).dispatch(any(), any());
    }

    /**
     * Should keep the demand before the first delivery and not dispatch the algorithm twice when
     * the result is delivered again.
     */
    @Test
    void duplicateResultDoesNotDispatchTwice() {
        InfrastructurePlan plan = this.waitingPlan();

        this.service.complete(this.ticket(plan.getId()), this.outcome());
        this.service.complete(this.ticket(plan.getId()), this.outcome());

        verify(this.algorithmDispatcher, times(1)).dispatch(any(), any());
        DemandPrediction prediction = this.demandPredictionRepository.findByInfrastructurePlanId(plan.getId())
                .orElseThrow();
        assertEquals(CURRENT_DEMAND, prediction.getContainerUpdates().get(0).getPreviousDemand().getLitersPerDay(), DELTA);
    }

    /**
     * Should ignore predictions of deleted plans and of plans that are no longer queued.
     */
    @Test
    void completeIgnoresPlansThatNoLongerWait() {
        InfrastructurePlan running = this.waitingPlan();
        running.markExecutionRunning();
        this.infrastructurePlanRepository.save(running);

        this.service.complete(this.ticket(UUID.randomUUID()), this.outcome());
        this.service.complete(this.ticket(running.getId()), this.outcome());

        verifyNoInteractions(this.algorithmDispatcher, this.completeAlgorithmExecutionUseCase);
        assertFalse(this.demandPredictionRepository.findByInfrastructurePlanId(running.getId()).isPresent());
        assertTrue(this.pendingRepository.findByInfrastructurePlanId(running.getId()).isEmpty());
    }

    /**
     * Should fail the plan and discard its input when the algorithm runner rejects it.
     */
    @Test
    void dispatchFailureFailsThePlan() {
        InfrastructurePlan plan = this.waitingPlan();
        doThrow(new IllegalStateException(BROKER_DOWN)).when(this.algorithmDispatcher).dispatch(any(), any());

        this.service.complete(this.ticket(plan.getId()), this.outcome());

        ArgumentCaptor<InfrastructurePlanFailureReason> reason = ArgumentCaptor.forClass(InfrastructurePlanFailureReason.class);
        verify(this.completeAlgorithmExecutionUseCase).fail(any(), reason.capture());
        assertTrue(reason.getValue().getValue().endsWith(BROKER_DOWN));
        assertTrue(this.pendingRepository.findByInfrastructurePlanId(plan.getId()).isEmpty());
    }

    /**
     * Should fail the waiting plan with the reason of the demand worker.
     */
    @Test
    void failFailsTheWaitingPlan() {
        InfrastructurePlan plan = this.waitingPlan();
        AlgorithmExecutionTicket ticket = this.ticket(plan.getId());

        this.service.fail(ticket, new InfrastructurePlanFailureReason(WORKER_ERROR));

        ArgumentCaptor<InfrastructurePlanFailureReason> reason = ArgumentCaptor.forClass(InfrastructurePlanFailureReason.class);
        verify(this.completeAlgorithmExecutionUseCase).fail(eq(ticket), reason.capture());
        assertTrue(reason.getValue().getValue().endsWith(WORKER_ERROR));
        assertTrue(this.pendingRepository.findByInfrastructurePlanId(plan.getId()).isEmpty());
        verify(this.algorithmDispatcher, never()).dispatch(any(), any());
    }

    /**
     * Should ignore failures of plans that no longer wait for their prediction.
     */
    @Test
    void failIgnoresPlansThatNoLongerWait() {
        this.service.fail(this.ticket(UUID.randomUUID()), new InfrastructurePlanFailureReason(WORKER_ERROR));

        verifyNoInteractions(this.completeAlgorithmExecutionUseCase);
    }

    /**
     * Should reject missing arguments.
     */
    @Test
    void rejectsMissingArguments() {
        AlgorithmExecutionTicket ticket = this.ticket(UUID.randomUUID());
        assertThrows(IllegalArgumentException.class, () -> this.service.complete(null, this.outcome()));
        assertThrows(IllegalArgumentException.class, () -> this.service.complete(ticket, null));
        assertThrows(IllegalArgumentException.class,
                () -> this.service.fail(null, new InfrastructurePlanFailureReason(WORKER_ERROR)));
        assertThrows(IllegalArgumentException.class, () -> this.service.fail(ticket, null));
        assertFalse(this.demandPredictionRepository.findByInfrastructurePlanId(ticket.planId()).isPresent());
    }

    private InfrastructurePlan waitingPlan() {
        InfrastructurePlan plan = new CreatePendingInfrastructurePlanService(this.infrastructurePlanRepository).createPending(
                new NumberOfDays(DAYS),
                new AveragePickupTimeMinutes(PICKUP_MINUTES),
                new CollectionStartTime(LocalTime.of(START_HOUR, 0)),
                new AverageTransferTimeMinutes(TRANSFER_MINUTES),
                GreedyWeights.defaultWeights(),
                new MaximumBudget(BUDGET),
                new AlgorithmJsonPayload(REQUEST_JSON), null);
        this.pendingRepository.save(plan.getId(), this.pendingPayload());
        return plan;
    }

    private AlgorithmJsonPayload pendingPayload() {
        StringBuilder json = new StringBuilder("{\"" + SELECTED_CONTAINERS + "\":[");
        List<UUID> containers = List.of(this.covered, this.outside, this.unchanged);
        List<Double> demands = List.of(CURRENT_DEMAND, OUTSIDE_DEMAND, CURRENT_DEMAND);
        for (int index = 0; index < containers.size(); index++) {
            if (index > 0) {
                json.append(',');
            }
            json.append("{\"").append(FIELD_ID).append("\":\"").append(containers.get(index))
                    .append("\",\"").append(FIELD_DAILY_DEMAND).append("\":{\"").append(FIELD_LITERS_PER_DAY)
                    .append("\":").append(demands.get(index)).append("}}");
        }
        return new AlgorithmJsonPayload(json.append("]}").toString());
    }

    private DemandPredictionOutcome outcome() {
        return new DemandPredictionOutcome(List.of(
                new PredictedContainerDemand(this.covered, new DailyWasteDemandLitersPerDay(PREDICTED_DEMAND), false),
                new PredictedContainerDemand(this.outside, new DailyWasteDemandLitersPerDay(OUTSIDE_PREDICTION), true),
                new PredictedContainerDemand(this.unchanged, new DailyWasteDemandLitersPerDay(CURRENT_DEMAND), false)),
                new AlgorithmJsonPayload(PREDICTION_JSON));
    }

    private Instant demandRequestedAt() {
        return Instant.ofEpochSecond(ACCEPTED_EPOCH_SECONDS).plusMillis(DEMAND_REQUESTED_MILLIS);
    }

    private AlgorithmExecutionTicket ticket(UUID planId) {
        return new AlgorithmExecutionTicket(
                new AlgorithmExecutionDescriptor(planId, RUNNER_NAME, FACILITIES, VEHICLES, CONTAINERS, DAYS),
                AlgorithmExecutionTimeline.acceptedAt(Instant.ofEpochSecond(ACCEPTED_EPOCH_SECONDS))
                        .withDemandRequestedAt(this.demandRequestedAt()));
    }

    private ContainerDemandUpdate updateOf(DemandPrediction prediction, UUID containerId) {
        return prediction.getContainerUpdates().stream()
                .filter(update -> update.getContainerId().equals(containerId))
                .findFirst()
                .orElseThrow();
    }

    private double payloadDemand(JsonNode containers, UUID containerId) {
        for (JsonNode node : containers) {
            if (containerId.toString().equals(node.get(FIELD_ID).asText())) {
                return node.get(FIELD_DAILY_DEMAND).get(FIELD_LITERS_PER_DAY).asDouble();
            }
        }
        throw new AssertionError(containerId);
    }
}
