package es.ull.project.application.service.demand;

import es.ull.project.application.repository.InfrastructurePlanRepository;
import es.ull.project.application.repository.algorithm.AlgorithmExecutionDispatcher;
import es.ull.project.application.repository.algorithm.AlgorithmExecutionPayloadSerializer;
import es.ull.project.application.repository.algorithm.PendingAlgorithmExecutionRepository;
import es.ull.project.application.repository.demand.DemandPredictionRepository;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.CompleteAlgorithmExecutionUseCase;
import es.ull.project.application.usecase.demand.CompleteDemandPredictionUseCase;
import es.ull.project.application.usecase.demand.DemandPredictionOutcome;
import es.ull.project.application.usecase.demand.PredictedContainerDemand;
import es.ull.project.domain.entity.DemandPrediction;
import es.ull.project.domain.entity.InfrastructurePlan;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.demand.ContainerDemandUpdate;
import es.ull.project.domain.valueobject.demand.DailyWasteDemandLitersPerDay;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import es.ull.project.domain.valueobject.time.ExecutedAt;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Applies the daily demand predicted for the containers of a plan to its algorithm execution and
 * starts it.
 *
 * <p>The prediction only lives in that execution: the containers themselves keep their daily
 * demand, and no other plan is affected. When the prediction arrives the plan must still be
 * {@code QUEUED} with its algorithm input kept in the {@link PendingAlgorithmExecutionRepository}.
 * Then, in order:
 * <ol>
 *   <li>the prediction (document, and for every container the demand of the request and the
 *       predicted one) is stored with the plan, to draw it later;</li>
 *   <li>the algorithm input gets the predicted demand of every container covered by the
 *       population grid (containers outside the grid keep the demand of the request);</li>
 *   <li>the input is handed to the algorithm runner with the same ticket, so the execution is
 *       measured from the original request.</li>
 * </ol>
 * A result delivered twice reuses the stored prediction and dispatches the algorithm again only
 * while the input is still pending.
 */
public class CompleteDemandPredictionService implements CompleteDemandPredictionUseCase {

    private static final Logger logger = LoggerFactory.getLogger(CompleteDemandPredictionService.class);
    private static final String ERR_TICKET_NOT_DEFINED = "The demand prediction ticket is not defined";
    private static final String ERR_OUTCOME_NOT_DEFINED = "The demand prediction outcome is not defined";
    private static final String ERR_REASON_NOT_DEFINED = "The demand prediction failure reason is not defined";
    private static final String PREDICTION_FAILURE_REASON = "The daily demand could not be predicted: ";
    private static final String APPLY_FAILURE_REASON = "The predicted daily demand could not be applied: ";
    private static final String DISPATCH_FAILURE_REASON = "The algorithm runner could not accept the execution: ";

    private final InfrastructurePlanRepository infrastructurePlanRepository;
    private final PendingAlgorithmExecutionRepository pendingAlgorithmExecutionRepository;
    private final DemandPredictionRepository demandPredictionRepository;
    private final AlgorithmExecutionPayloadSerializer payloadSerializer;
    private final AlgorithmExecutionDispatcher algorithmDispatcher;
    private final CompleteAlgorithmExecutionUseCase completeAlgorithmExecutionUseCase;
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param infrastructurePlanRepository        finds the plan waiting for the prediction
     * @param pendingAlgorithmExecutionRepository keeps the algorithm input until the prediction arrives
     * @param demandPredictionRepository          stores the prediction of the plan
     * @param payloadSerializer                   reads and replaces the demands of the algorithm input
     * @param algorithmDispatcher                 runner that solves the execution
     * @param completeAlgorithmExecutionUseCase   fails the plan (and records its telemetry)
     * @param clock                               source of the milestone times
     */
    public CompleteDemandPredictionService(
            InfrastructurePlanRepository infrastructurePlanRepository,
            PendingAlgorithmExecutionRepository pendingAlgorithmExecutionRepository,
            DemandPredictionRepository demandPredictionRepository,
            AlgorithmExecutionPayloadSerializer payloadSerializer,
            AlgorithmExecutionDispatcher algorithmDispatcher,
            CompleteAlgorithmExecutionUseCase completeAlgorithmExecutionUseCase,
            Clock clock) {
        this.infrastructurePlanRepository = infrastructurePlanRepository;
        this.pendingAlgorithmExecutionRepository = pendingAlgorithmExecutionRepository;
        this.demandPredictionRepository = demandPredictionRepository;
        this.payloadSerializer = payloadSerializer;
        this.algorithmDispatcher = algorithmDispatcher;
        this.completeAlgorithmExecutionUseCase = completeAlgorithmExecutionUseCase;
        this.clock = clock;
    }

    /**
     * Applies the prediction and dispatches the algorithm execution of the plan.
     *
     * @param ticket  execution identity and timeline
     * @param outcome predicted demands and prediction document
     */
    @Override
    public void complete(AlgorithmExecutionTicket ticket, DemandPredictionOutcome outcome) {
        if (ticket == null) {
            throw new IllegalArgumentException(ERR_TICKET_NOT_DEFINED);
        }
        if (outcome == null) {
            throw new IllegalArgumentException(ERR_OUTCOME_NOT_DEFINED);
        }
        UUID planId = ticket.planId();
        if (!this.isWaitingForPrediction(planId)) {
            this.discardPendingExecution(planId);
            return;
        }
        Optional<AlgorithmJsonPayload> pending =
                this.pendingAlgorithmExecutionRepository.findByInfrastructurePlanId(planId);
        if (pending.isEmpty()) {
            logger.info("Discarding demand prediction of plan {}: its algorithm execution was already dispatched",
                    planId);
            return;
        }
        AlgorithmJsonPayload payload;
        try {
            DemandPrediction prediction = this.demandPredictionRepository.findByInfrastructurePlanId(planId)
                    .orElseGet(() -> this.storePrediction(planId, outcome, pending.get()));
            payload = this.payloadSerializer.withContainerDemands(pending.get(), appliedDemands(prediction));
            logger.info("Demand prediction of plan {} applied to its execution: {} of {} containers predicted",
                    planId, prediction.countAppliedContainers(), prediction.getContainerUpdates().size());
        } catch (RuntimeException exception) {
            logger.error("Could not apply the demand prediction of plan {}", planId, exception);
            this.failExecution(ticket, APPLY_FAILURE_REASON + describe(exception));
            return;
        }
        AlgorithmExecutionTicket algorithmTicket =
                ticket.withTimeline(ticket.timeline().withDispatchedAt(this.clock.instant()));
        try {
            this.algorithmDispatcher.dispatch(algorithmTicket, payload);
        } catch (RuntimeException exception) {
            logger.error("Could not dispatch the algorithm execution of plan {} to runner {}",
                    planId, this.algorithmDispatcher.getRunnerName(), exception);
            this.failExecution(algorithmTicket, DISPATCH_FAILURE_REASON + describe(exception));
            return;
        }
        this.discardPendingExecution(planId);
        logger.info("Algorithm execution of plan {} queued on runner {} after its demand prediction",
                planId, this.algorithmDispatcher.getRunnerName());
    }

    /**
     * Fails the plan because its demand could not be predicted.
     *
     * @param ticket execution identity and timeline
     * @param reason reason reported by the demand worker
     */
    @Override
    public void fail(AlgorithmExecutionTicket ticket, InfrastructurePlanFailureReason reason) {
        if (ticket == null) {
            throw new IllegalArgumentException(ERR_TICKET_NOT_DEFINED);
        }
        if (reason == null) {
            throw new IllegalArgumentException(ERR_REASON_NOT_DEFINED);
        }
        if (!this.isWaitingForPrediction(ticket.planId())) {
            this.discardPendingExecution(ticket.planId());
            return;
        }
        this.failExecution(ticket, PREDICTION_FAILURE_REASON + reason.getValue());
    }

    /**
     * Tells whether the plan still exists and waits for its demand prediction.
     *
     * @param planId plan identifier
     * @return true when the plan is QUEUED
     */
    private boolean isWaitingForPrediction(UUID planId) {
        Optional<InfrastructurePlan> plan = this.infrastructurePlanRepository.findById(planId);
        if (plan.isEmpty()) {
            logger.info("Discarding demand prediction of plan {}: the plan no longer exists", planId);
            return false;
        }
        if (!plan.get().isExecutionQueued()) {
            logger.info("Discarding demand prediction of plan {}: the plan is already {}",
                    planId, plan.get().getExecutionState());
            return false;
        }
        return true;
    }

    /**
     * Stores the prediction of a plan with, for every container, the demand of the request (read
     * from the pending algorithm input) and the predicted one. The containers are not changed.
     *
     * @param planId  plan whose execution asked for the prediction
     * @param outcome predicted demands and prediction document
     * @param pending algorithm input of the execution
     * @return stored prediction
     */
    private DemandPrediction storePrediction(
            UUID planId, DemandPredictionOutcome outcome, AlgorithmJsonPayload pending) {
        Map<UUID, DailyWasteDemandLitersPerDay> requestDemands = this.payloadSerializer.containerDemands(pending);
        List<ContainerDemandUpdate> updates = new ArrayList<>();
        for (PredictedContainerDemand predicted : outcome.containers()) {
            DailyWasteDemandLitersPerDay requestDemand = requestDemands.get(predicted.containerId());
            if (requestDemand == null) {
                logger.warn("Container {} of the demand prediction of plan {} is not in its algorithm input",
                        predicted.containerId(), planId);
                continue;
            }
            updates.add(new ContainerDemandUpdate(
                    predicted.containerId(), requestDemand, predicted.demand(), predicted.outOfCoverage()));
        }
        return this.demandPredictionRepository.save(new DemandPrediction(
                planId,
                new ExecutedAt(this.clock.instant().atZone(ZoneOffset.UTC).toString()),
                outcome.result(),
                updates));
    }

    /**
     * Fails the execution of a plan and discards its pending algorithm input.
     *
     * @param ticket execution identity and timeline
     * @param reason failure reason shown to the user
     */
    private void failExecution(AlgorithmExecutionTicket ticket, String reason) {
        this.completeAlgorithmExecutionUseCase.fail(ticket, new InfrastructurePlanFailureReason(reason));
        this.discardPendingExecution(ticket.planId());
    }

    /**
     * Deletes the algorithm input kept for a plan, if any. Errors are logged: an orphan input
     * expires on its own.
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
     * Returns the predicted demand of the containers covered by the population grid: the demand
     * the algorithm receives for them in this execution.
     *
     * @param prediction stored prediction
     * @return predicted demand by container
     */
    private static Map<UUID, DailyWasteDemandLitersPerDay> appliedDemands(DemandPrediction prediction) {
        Map<UUID, DailyWasteDemandLitersPerDay> demands = new LinkedHashMap<>();
        for (ContainerDemandUpdate update : prediction.getContainerUpdates()) {
            if (update.isApplied()) {
                demands.put(update.getContainerId(), update.getPredictedDemand());
            }
        }
        return demands;
    }

    /**
     * Describes an exception for a failure reason.
     *
     * @param exception exception
     * @return its message, or its type when it has none
     */
    private static String describe(RuntimeException exception) {
        return exception.getMessage() != null ? exception.getMessage() : exception.getClass().getSimpleName();
    }
}
