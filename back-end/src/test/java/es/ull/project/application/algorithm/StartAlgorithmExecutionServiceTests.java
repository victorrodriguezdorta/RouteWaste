package es.ull.project.application.algorithm;

import es.ull.project.adapter.memory.InMemoryInfrastructurePlanRepository;
import es.ull.project.adapter.memory.InMemoryPendingAlgorithmExecutionRepository;
import es.ull.project.application.exception.AlgorithmDispatchException;
import es.ull.project.application.repository.algorithm.AlgorithmExecutionDispatcher;
import es.ull.project.application.repository.algorithm.AlgorithmExecutionPayloadSerializer;
import es.ull.project.application.repository.demand.DemandPredictionDispatcher;
import es.ull.project.application.repository.infrastructureplan.InfrastructurePlanExecutionNotifier;
import es.ull.project.application.service.algorithm.CreatePendingInfrastructurePlanService;
import es.ull.project.application.service.algorithm.StartAlgorithmExecutionService;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionResult;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionSelection;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.ExecuteAlgorithmUseCase;
import es.ull.project.application.usecase.algorithm.PersistAlgorithmExecutionResultUseCase;
import es.ull.project.application.usecase.algorithm.StartAlgorithmExecutionCommand;
import es.ull.project.application.usecase.demand.DemandPredictionRequest;
import es.ull.project.domain.entity.Container;
import es.ull.project.domain.entity.InfrastructurePlan;
import es.ull.project.domain.enumerate.InfrastructurePlanExecutionState;
import es.ull.project.domain.enumerate.WasteType;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.algorithm.AveragePickupTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.AverageTransferTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.CollectionStartTime;
import es.ull.project.domain.valueobject.algorithm.GreedyWeights;
import es.ull.project.domain.valueobject.algorithm.MaxDailyDistanceKilometers;
import es.ull.project.domain.valueobject.algorithm.NumberOfDays;
import es.ull.project.domain.valueobject.capacity.ContainerCapacityLiters;
import es.ull.project.domain.valueobject.cost.MaximumBudget;
import es.ull.project.domain.valueobject.demand.DailyWasteDemandLitersPerDay;
import es.ull.project.domain.valueobject.demand.DemandPredictionParameters;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import es.ull.project.domain.valueobject.location.Location;
import es.ull.project.domain.valueobject.name.Name;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.LocalTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import org.mockito.Mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StartAlgorithmExecutionServiceTests {

    private static final String RUNNER_NAME = "rabbitmq";
    private static final String PAYLOAD = "{\"facilitiesWithVehicles\":[]}";
    private static final String REQUEST_JSON = "{\"numberOfDays\":3}";
    private static final String BROKER_DOWN = "Connection refused";
    private static final String INVALID_REQUEST = "facilitiesWithVehicles is required";
    private static final int DAYS = 3;
    private static final int PICKUP_MINUTES = 10;
    private static final int TRANSFER_MINUTES = 5;
    private static final int START_HOUR = 8;
    private static final double BUDGET = 1000.0;
    private static final double MAX_DAILY_DISTANCE_KILOMETERS = 19.0;
    private static final int TWO_VEHICLES = 2;
    private static final int ONE_FACILITY = 1;
    private static final int THREE_CONTAINERS = 3;
    private static final long CLOCK_STEP_MILLIS = 10L;
    private static final long START_EPOCH_SECONDS = 1_800_000_000L;
    private static final double RADIUS_METERS = 300.0;
    private static final String CONTAINER_NAME = "demand-container";
    private static final double LATITUDE = 28.4874;
    private static final double LONGITUDE = -16.3159;
    private static final String ADDRESS = "Calle Demanda 1";
    private static final String GIS_REFERENCE = "GIS-DEMAND-1";
    private static final double CONTAINER_LITERS = 1000.0;
    private static final double DEMAND_LITERS = 40.0;

    @Mock
    private ExecuteAlgorithmUseCase executeAlgorithmUseCase;

    @Mock
    private AlgorithmExecutionPayloadSerializer payloadSerializer;

    @Mock
    private PersistAlgorithmExecutionResultUseCase persistAlgorithmExecutionResultUseCase;

    @Mock
    private AlgorithmExecutionDispatcher dispatcher;

    @Mock
    private DemandPredictionDispatcher demandPredictionDispatcher;

    @Mock
    private InfrastructurePlanExecutionNotifier executionNotifier;

    private InMemoryInfrastructurePlanRepository infrastructurePlanRepository;

    private InMemoryPendingAlgorithmExecutionRepository pendingRepository;

    private StartAlgorithmExecutionService service;

    /**
     * Clock that moves forward on every read, so each milestone gets a later time.
     */
    private static final class SteppingClock extends Clock {

        private Instant current = Instant.ofEpochSecond(START_EPOCH_SECONDS);

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            this.current = this.current.plusMillis(CLOCK_STEP_MILLIS);
            return this.current;
        }
    }

    /**
     * Should build the service with a real in-memory plan store and mocked runner.
     */
    @BeforeEach
    void setUp() {
        this.infrastructurePlanRepository = new InMemoryInfrastructurePlanRepository();
        this.pendingRepository = new InMemoryPendingAlgorithmExecutionRepository();
        this.service = new StartAlgorithmExecutionService(
                this.executeAlgorithmUseCase,
                this.payloadSerializer,
                new CreatePendingInfrastructurePlanService(this.infrastructurePlanRepository),
                this.persistAlgorithmExecutionResultUseCase,
                this.dispatcher,
                this.demandPredictionDispatcher,
                this.pendingRepository,
                this.executionNotifier,
                new SteppingClock());
    }

    /**
     * Should resolve the entities once, store a QUEUED plan, notify it and dispatch the execution.
     */
    @Test
    void startQueuesThePlanAndDispatchesTheExecution() {
        this.givenAValidRequest();

        InfrastructurePlan plan = this.service.start(this.command());

        assertEquals(InfrastructurePlanExecutionState.QUEUED, plan.getExecutionState());
        assertTrue(this.infrastructurePlanRepository.findById(plan.getId()).isPresent());
        assertEquals(new MaxDailyDistanceKilometers(MAX_DAILY_DISTANCE_KILOMETERS),
                plan.getMaxDailyDistanceKilometers().orElseThrow());
        verify(this.payloadSerializer)
                .serialize(any(), any(), eq(new MaxDailyDistanceKilometers(MAX_DAILY_DISTANCE_KILOMETERS)));
        verify(this.executeAlgorithmUseCase, times(1)).execute(any(), any(), any(), any(), any(), any(), any());
        verify(this.executionNotifier).notifyPlanUpdated(plan.getId(), InfrastructurePlanExecutionState.QUEUED, null);
        ArgumentCaptor<AlgorithmExecutionTicket> ticket = ArgumentCaptor.forClass(AlgorithmExecutionTicket.class);
        verify(this.dispatcher).dispatch(ticket.capture(), eq(new AlgorithmJsonPayload(PAYLOAD)));
        AlgorithmExecutionTicket dispatched = ticket.getValue();
        assertEquals(plan.getId(), dispatched.planId());
        assertEquals(RUNNER_NAME, dispatched.descriptor().runnerName());
        assertEquals(ONE_FACILITY, dispatched.descriptor().facilityCount());
        assertEquals(TWO_VEHICLES, dispatched.descriptor().vehicleCount());
        assertEquals(THREE_CONTAINERS, dispatched.descriptor().containerCount());
        assertEquals(DAYS, dispatched.descriptor().numberOfDays());
        assertTrue(dispatched.timeline().acceptedAt().isBefore(dispatched.timeline().entitiesResolvedAt()));
        assertTrue(dispatched.timeline().entitiesResolvedAt().isBefore(dispatched.timeline().payloadSerializedAt()));
        assertTrue(dispatched.timeline().payloadSerializedAt().isBefore(dispatched.timeline().dispatchedAt()));
        assertNull(dispatched.timeline().demandRequestedAt());
        verify(this.demandPredictionDispatcher, never()).dispatch(any(), any());
    }

    /**
     * Should keep the algorithm input and request the demand prediction instead of dispatching the
     * algorithm when the request asks for it; the plan stays QUEUED.
     */
    @Test
    void demandPredictionKeepsTheAlgorithmInputAndRequestsThePrediction() {
        Container container = this.container();
        this.givenAValidRequest(List.of(container));
        DemandPredictionParameters parameters = new DemandPredictionParameters(RADIUS_METERS);

        InfrastructurePlan plan = this.service.start(this.command(parameters));

        assertEquals(InfrastructurePlanExecutionState.QUEUED, plan.getExecutionState());
        verify(this.dispatcher, never()).dispatch(any(), any());
        assertEquals(new AlgorithmJsonPayload(PAYLOAD),
                this.pendingRepository.findByInfrastructurePlanId(plan.getId()).orElseThrow());
        ArgumentCaptor<AlgorithmExecutionTicket> ticket = ArgumentCaptor.forClass(AlgorithmExecutionTicket.class);
        ArgumentCaptor<DemandPredictionRequest> request = ArgumentCaptor.forClass(DemandPredictionRequest.class);
        verify(this.demandPredictionDispatcher).dispatch(ticket.capture(), request.capture());
        assertEquals(plan.getId(), ticket.getValue().planId());
        assertEquals(RUNNER_NAME, ticket.getValue().descriptor().runnerName());
        assertNull(ticket.getValue().timeline().dispatchedAt());
        assertTrue(ticket.getValue().timeline().payloadSerializedAt()
                .isBefore(ticket.getValue().timeline().demandRequestedAt()));
        assertEquals(List.of(container), request.getValue().containers());
        assertEquals(parameters, request.getValue().parameters());
    }

    /**
     * Should fail the plan, discard the algorithm input and report the service as unavailable when
     * the demand prediction cannot be requested.
     */
    @Test
    void demandDispatchFailureFailsThePlanAndDiscardsTheInput() {
        this.givenAValidRequest(List.of(this.container()));
        doThrow(new IllegalStateException(BROKER_DOWN)).when(this.demandPredictionDispatcher).dispatch(any(), any());
        when(this.persistAlgorithmExecutionResultUseCase.markExecutionFailed(any(), any()))
                .thenAnswer(invocation -> {
                    InfrastructurePlan plan = this.infrastructurePlanRepository
                            .findById(invocation.getArgument(0)).orElseThrow();
                    plan.markExecutionFailed(((InfrastructurePlanFailureReason) invocation.getArgument(1)).getValue());
                    return plan;
                });

        assertThrows(AlgorithmDispatchException.class,
                () -> this.service.start(this.command(new DemandPredictionParameters(RADIUS_METERS))));

        InfrastructurePlan plan = this.infrastructurePlanRepository.findAll().get(0);
        assertEquals(InfrastructurePlanExecutionState.FAILED, plan.getExecutionState());
        assertTrue(this.pendingRepository.findByInfrastructurePlanId(plan.getId()).isEmpty());
        verify(this.dispatcher, never()).dispatch(any(), any());
    }

    /**
     * Should reject an invalid request before creating any plan.
     */
    @Test
    void invalidRequestCreatesNoPlan() {
        when(this.executeAlgorithmUseCase.execute(any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new NoSuchElementException(INVALID_REQUEST));

        assertThrows(NoSuchElementException.class, () -> this.service.start(this.command()));

        assertTrue(this.infrastructurePlanRepository.findAll().isEmpty());
        verify(this.dispatcher, never()).dispatch(any(), any());
    }

    /**
     * Should fail the plan and report the runner as unavailable when the dispatch fails.
     */
    @Test
    void dispatchFailureFailsThePlan() {
        this.givenAValidRequest();
        doThrow(new IllegalStateException(BROKER_DOWN)).when(this.dispatcher).dispatch(any(), any());
        when(this.persistAlgorithmExecutionResultUseCase.markExecutionFailed(any(), any()))
                .thenAnswer(invocation -> {
                    InfrastructurePlan plan = this.infrastructurePlanRepository
                            .findById(invocation.getArgument(0)).orElseThrow();
                    plan.markExecutionFailed(((InfrastructurePlanFailureReason) invocation.getArgument(1)).getValue());
                    return plan;
                });

        assertThrows(AlgorithmDispatchException.class, () -> this.service.start(this.command()));

        ArgumentCaptor<InfrastructurePlanFailureReason> reason = ArgumentCaptor.forClass(InfrastructurePlanFailureReason.class);
        verify(this.persistAlgorithmExecutionResultUseCase).markExecutionFailed(any(), reason.capture());
        assertTrue(reason.getValue().getValue().endsWith(BROKER_DOWN));
        verify(this.executionNotifier).notifyPlanUpdated(any(), eq(InfrastructurePlanExecutionState.FAILED), any());
        verify(this.executionNotifier).notifyPlanUpdated(any(), eq(InfrastructurePlanExecutionState.QUEUED), isNull());
    }

    /**
     * Should reject a missing command.
     */
    @Test
    void startRejectsAMissingCommand() {
        assertThrows(IllegalArgumentException.class, () -> this.service.start(null));
    }

    private void givenAValidRequest() {
        this.givenAValidRequest(List.of());
    }

    private void givenAValidRequest(List<Container> containers) {
        when(this.executeAlgorithmUseCase.execute(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new AlgorithmExecutionResult(List.of(), containers, new NumberOfDays(DAYS),
                        new AveragePickupTimeMinutes(PICKUP_MINUTES), new CollectionStartTime(LocalTime.of(START_HOUR, 0)),
                        new AverageTransferTimeMinutes(TRANSFER_MINUTES), GreedyWeights.defaultWeights()));
        when(this.payloadSerializer.serialize(any(), any(), any())).thenReturn(new AlgorithmJsonPayload(PAYLOAD));
        when(this.dispatcher.getRunnerName()).thenReturn(RUNNER_NAME);
    }

    private Container container() {
        return new Container(new Name(CONTAINER_NAME), new Location(LATITUDE, LONGITUDE, ADDRESS, GIS_REFERENCE),
                WasteType.ORGANIC, new ContainerCapacityLiters(CONTAINER_LITERS),
                new DailyWasteDemandLitersPerDay(DEMAND_LITERS));
    }

    private StartAlgorithmExecutionCommand command(DemandPredictionParameters demandPrediction) {
        StartAlgorithmExecutionCommand base = this.command();
        return new StartAlgorithmExecutionCommand(base.facilitiesWithVehicles(), base.selectedContainerIds(),
                base.numberOfDays(), base.averagePickupTimeMinutes(), base.collectionStartTime(),
                base.averageTransferTimeMinutes(), base.greedyWeights(), base.maxBudget(), base.executionRequestJson(),
                demandPrediction, base.maxDailyDistanceKilometers());
    }

    private StartAlgorithmExecutionCommand command() {
        return new StartAlgorithmExecutionCommand(
                List.of(new AlgorithmExecutionSelection(UUID.randomUUID(), List.of(UUID.randomUUID(), UUID.randomUUID()))),
                List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()),
                new NumberOfDays(DAYS),
                new AveragePickupTimeMinutes(PICKUP_MINUTES),
                new CollectionStartTime(LocalTime.of(START_HOUR, 0)),
                new AverageTransferTimeMinutes(TRANSFER_MINUTES),
                GreedyWeights.defaultWeights(),
                new MaximumBudget(BUDGET),
                new AlgorithmJsonPayload(REQUEST_JSON),
                null,
                new MaxDailyDistanceKilometers(MAX_DAILY_DISTANCE_KILOMETERS));
    }
}
