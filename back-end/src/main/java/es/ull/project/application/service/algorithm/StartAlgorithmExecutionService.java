package es.ull.project.application.service.algorithm;

import es.ull.project.application.exception.AlgorithmDispatchException;
import es.ull.project.application.repository.algorithm.AlgorithmExecutionDispatcher;
import es.ull.project.application.repository.algorithm.AlgorithmExecutionPayloadSerializer;
import es.ull.project.application.repository.algorithm.PendingAlgorithmExecutionRepository;
import es.ull.project.application.repository.demand.DemandPredictionDispatcher;
import es.ull.project.application.repository.infrastructureplan.InfrastructurePlanExecutionNotifier;
import es.ull.project.application.repository.observability.AlgorithmExecutionDescriptor;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionResult;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionSelection;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTimeline;
import es.ull.project.application.usecase.algorithm.CreatePendingInfrastructurePlanUseCase;
import es.ull.project.application.usecase.algorithm.ExecuteAlgorithmUseCase;
import es.ull.project.application.usecase.algorithm.PersistAlgorithmExecutionResultUseCase;
import es.ull.project.application.usecase.algorithm.StartAlgorithmExecutionCommand;
import es.ull.project.application.usecase.algorithm.StartAlgorithmExecutionUseCase;
import es.ull.project.application.usecase.demand.DemandPredictionRequest;
import es.ull.project.domain.entity.InfrastructurePlan;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Accepts algorithm execution requests and hands them to the configured runner.
 *
 * <p>The entities are resolved once, on the request thread: invalid requests are rejected before
 * any plan is created, and the resolved entities are serialized straight into the algorithm input
 * (the previous flow resolved them twice, once to validate and again in the background job).
 * The plan is stored as {@code QUEUED} before dispatching, so a result can never arrive for a plan
 * that does not exist yet.
 *
 * <p>When the request asks to predict the daily demand of the containers first, the algorithm
 * input is kept in the {@link PendingAlgorithmExecutionRepository} and the prediction is handed to
 * the {@link DemandPredictionDispatcher}; the plan stays {@code QUEUED} until the prediction
 * arrives and {@code CompleteDemandPredictionService} dispatches the algorithm.
 */
public class StartAlgorithmExecutionService implements StartAlgorithmExecutionUseCase {

    private static final Logger logger = LoggerFactory.getLogger(StartAlgorithmExecutionService.class);
    private static final int NO_ITEMS = 0;
    private static final String ERR_COMMAND_NOT_DEFINED = "The algorithm execution request is not defined";
    private static final String ERR_DISPATCH = "The algorithm runner could not accept the execution";
    private static final String DISPATCH_FAILURE_REASON = "The algorithm runner could not accept the execution: ";
    private static final String ERR_DEMAND_DISPATCH = "The demand prediction service could not accept the execution";
    private static final String DEMAND_DISPATCH_FAILURE_REASON =
            "The demand prediction service could not accept the execution: ";

    private final ExecuteAlgorithmUseCase executeAlgorithmUseCase;
    private final AlgorithmExecutionPayloadSerializer payloadSerializer;
    private final CreatePendingInfrastructurePlanUseCase createPendingInfrastructurePlanUseCase;
    private final PersistAlgorithmExecutionResultUseCase persistAlgorithmExecutionResultUseCase;
    private final AlgorithmExecutionDispatcher dispatcher;
    private final DemandPredictionDispatcher demandPredictionDispatcher;
    private final PendingAlgorithmExecutionRepository pendingAlgorithmExecutionRepository;
    private final InfrastructurePlanExecutionNotifier executionNotifier;
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param executeAlgorithmUseCase                resolves and validates the selected entities
     * @param payloadSerializer                      builds the algorithm input JSON
     * @param createPendingInfrastructurePlanUseCase stores the QUEUED plan
     * @param persistAlgorithmExecutionResultUseCase marks the plan as failed if it cannot be dispatched
     * @param dispatcher                             runner that solves the execution
     * @param demandPredictionDispatcher             demand service that predicts the container demands
     * @param pendingAlgorithmExecutionRepository    keeps the algorithm input while the demand is predicted
     * @param executionNotifier                      notifies clients of plan state changes
     * @param clock                                  source of the milestone times
     */
    public StartAlgorithmExecutionService(
            ExecuteAlgorithmUseCase executeAlgorithmUseCase,
            AlgorithmExecutionPayloadSerializer payloadSerializer,
            CreatePendingInfrastructurePlanUseCase createPendingInfrastructurePlanUseCase,
            PersistAlgorithmExecutionResultUseCase persistAlgorithmExecutionResultUseCase,
            AlgorithmExecutionDispatcher dispatcher,
            DemandPredictionDispatcher demandPredictionDispatcher,
            PendingAlgorithmExecutionRepository pendingAlgorithmExecutionRepository,
            InfrastructurePlanExecutionNotifier executionNotifier,
            Clock clock) {
        this.executeAlgorithmUseCase = executeAlgorithmUseCase;
        this.payloadSerializer = payloadSerializer;
        this.createPendingInfrastructurePlanUseCase = createPendingInfrastructurePlanUseCase;
        this.persistAlgorithmExecutionResultUseCase = persistAlgorithmExecutionResultUseCase;
        this.dispatcher = dispatcher;
        this.demandPredictionDispatcher = demandPredictionDispatcher;
        this.pendingAlgorithmExecutionRepository = pendingAlgorithmExecutionRepository;
        this.executionNotifier = executionNotifier;
        this.clock = clock;
    }

    /**
     * Validates the request, stores a QUEUED plan and dispatches the execution.
     *
     * @param command execution request
     * @return the plan in {@code QUEUED} state
     */
    @Override
    public InfrastructurePlan start(StartAlgorithmExecutionCommand command) {
        if (command == null) {
            throw new IllegalArgumentException(ERR_COMMAND_NOT_DEFINED);
        }
        AlgorithmExecutionTimeline timeline = AlgorithmExecutionTimeline.acceptedAt(this.clock.instant());
        AlgorithmExecutionResult resolved = this.executeAlgorithmUseCase.execute(
                command.facilitiesWithVehicles(),
                command.selectedContainerIds(),
                command.numberOfDays(),
                command.averagePickupTimeMinutes(),
                command.collectionStartTime(),
                command.averageTransferTimeMinutes(),
                command.greedyWeights());
        timeline = timeline.withEntitiesResolvedAt(this.clock.instant());
        AlgorithmJsonPayload payload = this.payloadSerializer.serialize(
                resolved, command.maxBudget(), command.maxDailyDistanceKilometers());
        timeline = timeline.withPayloadSerializedAt(this.clock.instant());
        InfrastructurePlan plan = this.createPendingInfrastructurePlanUseCase.createPending(
                command.numberOfDays(),
                command.averagePickupTimeMinutes(),
                command.collectionStartTime(),
                command.averageTransferTimeMinutes(),
                command.greedyWeights(),
                command.maxBudget(),
                command.executionRequestJson(),
                command.maxDailyDistanceKilometers());
        this.executionNotifier.notifyPlanUpdated(plan.getId(), plan.getExecutionState(), null);
        if (command.predictsDemand()) {
            this.requestDemandPrediction(plan, command, resolved, payload, timeline);
            return plan;
        }
        AlgorithmExecutionTicket ticket = new AlgorithmExecutionTicket(
                this.describe(plan.getId(), command),
                timeline.withDispatchedAt(this.clock.instant()));
        try {
            this.dispatcher.dispatch(ticket, payload);
        } catch (RuntimeException exception) {
            logger.error("Could not dispatch the algorithm execution of plan {} to runner {}",
                    plan.getId(), this.dispatcher.getRunnerName(), exception);
            this.markDispatchFailed(plan.getId(), exception);
            throw new AlgorithmDispatchException(ERR_DISPATCH, exception);
        }
        logger.info("Algorithm execution of plan {} queued on runner {} ({} containers)",
                plan.getId(), this.dispatcher.getRunnerName(), ticket.descriptor().containerCount());
        return plan;
    }

    /**
     * Keeps the algorithm input and asks the demand service to predict the daily demand of the
     * selected containers; the algorithm is dispatched when the prediction arrives.
     *
     * @param plan     QUEUED plan
     * @param command  execution request
     * @param resolved resolved entities
     * @param payload  algorithm input built with the current demands
     * @param timeline milestones reached so far
     * @throws AlgorithmDispatchException when the demand service cannot accept the prediction
     */
    private void requestDemandPrediction(
            InfrastructurePlan plan,
            StartAlgorithmExecutionCommand command,
            AlgorithmExecutionResult resolved,
            AlgorithmJsonPayload payload,
            AlgorithmExecutionTimeline timeline) {
        try {
            this.pendingAlgorithmExecutionRepository.save(plan.getId(), payload);
            AlgorithmExecutionTicket ticket = new AlgorithmExecutionTicket(
                    this.describe(plan.getId(), command),
                    timeline.withDemandRequestedAt(this.clock.instant()));
            this.demandPredictionDispatcher.dispatch(ticket,
                    new DemandPredictionRequest(resolved.getSelectedContainers(), command.demandPrediction()));
        } catch (RuntimeException exception) {
            logger.error("Could not request the demand prediction of plan {}", plan.getId(), exception);
            this.discardPendingExecution(plan.getId());
            this.markDispatchFailed(plan.getId(), DEMAND_DISPATCH_FAILURE_REASON, exception);
            throw new AlgorithmDispatchException(ERR_DEMAND_DISPATCH, exception);
        }
        logger.info("Demand prediction of plan {} requested ({} containers)",
                plan.getId(), resolved.getSelectedContainers().size());
    }

    /**
     * Deletes the algorithm input kept for a plan whose demand prediction could not be requested.
     *
     * @param planId plan identifier
     */
    private void discardPendingExecution(UUID planId) {
        try {
            this.pendingAlgorithmExecutionRepository.deleteByInfrastructurePlanId(planId);
        } catch (RuntimeException exception) {
            logger.warn("Could not delete the pending algorithm execution of plan {}", planId, exception);
        }
    }

    /**
     * Marks the plan as failed after a dispatch error and notifies clients. Errors are logged:
     * the dispatch error is the one reported to the client.
     *
     * @param planId plan that could not be dispatched
     * @param cause  dispatch error
     */
    private void markDispatchFailed(UUID planId, RuntimeException cause) {
        this.markDispatchFailed(planId, DISPATCH_FAILURE_REASON, cause);
    }

    /**
     * Marks the plan as failed after a dispatch error and notifies clients.
     *
     * @param planId       plan that could not be dispatched
     * @param reasonPrefix start of the failure reason
     * @param cause        dispatch error
     */
    private void markDispatchFailed(UUID planId, String reasonPrefix, RuntimeException cause) {
        String detail = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
        InfrastructurePlanFailureReason reason = new InfrastructurePlanFailureReason(reasonPrefix + detail);
        try {
            InfrastructurePlan failedPlan =
                    this.persistAlgorithmExecutionResultUseCase.markExecutionFailed(planId, reason);
            this.executionNotifier.notifyPlanUpdated(failedPlan.getId(), failedPlan.getExecutionState(), reason);
        } catch (RuntimeException markFailed) {
            logger.error("Could not mark infrastructure plan {} as FAILED", planId, markFailed);
        }
    }

    /**
     * Builds the descriptor of the execution.
     *
     * @param planId  plan being computed
     * @param command execution request
     * @return descriptor
     */
    private AlgorithmExecutionDescriptor describe(UUID planId, StartAlgorithmExecutionCommand command) {
        List<AlgorithmExecutionSelection> selections = command.facilitiesWithVehicles() == null
                ? List.of()
                : command.facilitiesWithVehicles();
        int vehicleCount = selections.stream()
                .mapToInt(selection -> selection.getSelectedVehicleIds().size())
                .sum();
        int containerCount = command.selectedContainerIds() == null
                ? NO_ITEMS
                : command.selectedContainerIds().size();
        int numberOfDays = command.numberOfDays() == null ? NO_ITEMS : command.numberOfDays().getValue();
        return new AlgorithmExecutionDescriptor(
                planId, this.dispatcher.getRunnerName(), selections.size(), vehicleCount, containerCount, numberOfDays);
    }
}
