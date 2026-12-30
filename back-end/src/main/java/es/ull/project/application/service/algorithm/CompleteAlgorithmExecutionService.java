package es.ull.project.application.service.algorithm;

import es.ull.project.application.repository.InfrastructurePlanRepository;
import es.ull.project.application.repository.infrastructureplan.InfrastructurePlanExecutionNotifier;
import es.ull.project.application.repository.observability.AlgorithmExecutionObservation;
import es.ull.project.application.repository.observability.AlgorithmExecutionPhase;
import es.ull.project.application.repository.observability.AlgorithmExecutionTelemetry;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTimeline;
import es.ull.project.application.usecase.algorithm.CompleteAlgorithmExecutionUseCase;
import es.ull.project.application.usecase.algorithm.PersistAlgorithmExecutionResultUseCase;
import es.ull.project.domain.entity.InfrastructurePlan;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.json.JSONException;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Applies what algorithm runners report: start, solution or failure of an execution.
 *
 * <p>Every report is idempotent: a plan that no longer exists (deleted by the user) or is no
 * longer in progress (already completed, or failed by the timeout watchdog) is left untouched, so
 * duplicated or late messages are harmless.
 *
 * <p>The execution telemetry is recorded here, when the outcome is known, from the timeline that
 * travelled with the execution.
 */
public class CompleteAlgorithmExecutionService implements CompleteAlgorithmExecutionUseCase {

    private static final Logger logger = LoggerFactory.getLogger(CompleteAlgorithmExecutionService.class);

    static final String FIELD_EXECUTION_METRICS = "executionMetrics";

    private static final String ERR_TICKET_NOT_DEFINED = "The algorithm execution ticket is not defined";
    private static final String ERR_RESPONSE_NOT_DEFINED = "The algorithm response is not defined";
    private static final String ERR_REASON_NOT_DEFINED = "The algorithm failure reason is not defined";
    private static final String PERSIST_FAILURE_REASON = "The algorithm result could not be stored: ";

    private final PersistAlgorithmExecutionResultUseCase persistAlgorithmExecutionResultUseCase;
    private final InfrastructurePlanRepository infrastructurePlanRepository;
    private final InfrastructurePlanExecutionNotifier executionNotifier;
    private final AlgorithmExecutionTelemetry telemetry;
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param persistAlgorithmExecutionResultUseCase stores the solution or the failure
     * @param infrastructurePlanRepository           reads and updates plans
     * @param executionNotifier                      notifies clients of plan state changes
     * @param telemetry                              records execution traces and metrics
     * @param clock                                  source of the reception time of results
     */
    public CompleteAlgorithmExecutionService(
            PersistAlgorithmExecutionResultUseCase persistAlgorithmExecutionResultUseCase,
            InfrastructurePlanRepository infrastructurePlanRepository,
            InfrastructurePlanExecutionNotifier executionNotifier,
            AlgorithmExecutionTelemetry telemetry,
            Clock clock) {
        this.persistAlgorithmExecutionResultUseCase = persistAlgorithmExecutionResultUseCase;
        this.infrastructurePlanRepository = infrastructurePlanRepository;
        this.executionNotifier = executionNotifier;
        this.telemetry = telemetry;
        this.clock = clock;
    }

    /**
     * Moves a queued plan to RUNNING.
     *
     * @param planId plan identifier
     * @return true if the plan was queued and is now running
     */
    @Override
    public boolean markStarted(UUID planId) {
        Optional<InfrastructurePlan> found = planId == null
                ? Optional.empty()
                : this.infrastructurePlanRepository.findById(planId);
        if (found.isEmpty() || !found.get().isExecutionQueued()) {
            logger.debug("Ignoring start of plan {}: not queued", planId);
            return false;
        }
        InfrastructurePlan plan = found.get();
        plan.markExecutionRunning();
        InfrastructurePlan saved = this.infrastructurePlanRepository.save(plan);
        this.executionNotifier.notifyPlanUpdated(saved.getId(), saved.getExecutionState(), null);
        return true;
    }

    /**
     * Stores the solution of an execution and completes its plan.
     *
     * @param ticket            execution identity and timeline
     * @param algorithmResponse solution JSON
     */
    @Override
    public void complete(AlgorithmExecutionTicket ticket, AlgorithmJsonPayload algorithmResponse) {
        if (ticket == null) {
            throw new IllegalArgumentException(ERR_TICKET_NOT_DEFINED);
        }
        if (algorithmResponse == null) {
            throw new IllegalArgumentException(ERR_RESPONSE_NOT_DEFINED);
        }
        Instant receivedAt = this.clock.instant();
        Optional<InfrastructurePlan> pending = this.findInProgress(ticket.planId());
        if (pending.isEmpty()) {
            return;
        }
        InfrastructurePlan plan = pending.get();
        try (AlgorithmExecutionObservation observation =
                this.telemetry.startExecution(ticket.descriptor(), ticket.timeline().acceptedAt())) {
            this.recordTimeline(observation, ticket.timeline(), receivedAt);
            this.recordReportedPhases(observation, algorithmResponse);
            try {
                InfrastructurePlan completedPlan = observation.observePhase(
                        AlgorithmExecutionPhase.PERSIST_RESULT,
                        () -> this.persistAlgorithmExecutionResultUseCase.complete(
                                plan.getId(),
                                algorithmResponse,
                                plan.getNumberOfDays().orElse(null),
                                plan.getAveragePickupTimeMinutes().orElse(null),
                                plan.getMaxBudget(),
                                plan.getExecutionRequestJson().map(AlgorithmJsonPayload::new).orElse(null)));
                this.notifyPlanUpdated(completedPlan);
                logger.info("Algorithm execution of plan {} completed", plan.getId());
            } catch (RuntimeException exception) {
                logger.error("Could not store the algorithm result of plan {}", plan.getId(), exception);
                observation.markFailed(exception);
                this.markFailed(plan.getId(), new InfrastructurePlanFailureReason(
                        PERSIST_FAILURE_REASON + describe(exception)));
            }
        }
    }

    /**
     * Fails the plan of an execution.
     *
     * @param ticket execution identity and timeline
     * @param reason failure reason
     */
    @Override
    public void fail(AlgorithmExecutionTicket ticket, InfrastructurePlanFailureReason reason) {
        if (ticket == null) {
            throw new IllegalArgumentException(ERR_TICKET_NOT_DEFINED);
        }
        if (reason == null) {
            throw new IllegalArgumentException(ERR_REASON_NOT_DEFINED);
        }
        Instant receivedAt = this.clock.instant();
        if (this.findInProgress(ticket.planId()).isEmpty()) {
            return;
        }
        try (AlgorithmExecutionObservation observation =
                this.telemetry.startExecution(ticket.descriptor(), ticket.timeline().acceptedAt())) {
            this.recordTimeline(observation, ticket.timeline(), receivedAt);
            observation.markFailed(new IllegalStateException(reason.getValue()));
            this.markFailed(ticket.planId(), reason);
            logger.info("Algorithm execution of plan {} failed: {}", ticket.planId(), reason.getValue());
        }
    }

    /**
     * Returns the plan if it still exists and is in progress.
     *
     * @param planId plan identifier
     * @return plan in progress, or empty
     */
    private Optional<InfrastructurePlan> findInProgress(UUID planId) {
        Optional<InfrastructurePlan> plan = this.infrastructurePlanRepository.findById(planId);
        if (plan.isEmpty()) {
            logger.info("Discarding algorithm result of plan {}: the plan no longer exists", planId);
            return Optional.empty();
        }
        if (!plan.get().isExecutionInProgress()) {
            logger.info("Discarding algorithm result of plan {}: the plan is already {}",
                    planId, plan.get().getExecutionState());
            return Optional.empty();
        }
        return plan;
    }

    /**
     * Records every phase the timeline knows.
     *
     * @param observation execution observation
     * @param timeline    execution milestones
     * @param receivedAt  time the result arrived
     */
    private void recordTimeline(
            AlgorithmExecutionObservation observation, AlgorithmExecutionTimeline timeline, Instant receivedAt) {
        observation.recordPhase(AlgorithmExecutionPhase.RESOLVE_ENTITIES,
                timeline.acceptedAt(), timeline.entitiesResolvedAt());
        observation.recordPhase(AlgorithmExecutionPhase.SERIALIZE_PAYLOAD,
                timeline.entitiesResolvedAt(), timeline.payloadSerializedAt());
        Instant planCreatedAt = timeline.demandRequestedAt() != null
                ? timeline.demandRequestedAt()
                : timeline.dispatchedAt();
        observation.recordPhase(AlgorithmExecutionPhase.CREATE_PLAN,
                timeline.payloadSerializedAt(), planCreatedAt);
        observation.recordPhase(AlgorithmExecutionPhase.PREDICT_DEMAND,
                timeline.demandRequestedAt(), timeline.dispatchedAt());
        observation.recordPhase(AlgorithmExecutionPhase.QUEUE_WAIT,
                timeline.dispatchedAt(), timeline.algorithmStartedAt());
        observation.recordPhase(AlgorithmExecutionPhase.RUN_ALGORITHM,
                timeline.algorithmStartedAt(), timeline.algorithmFinishedAt());
        observation.recordPhase(AlgorithmExecutionPhase.DELIVER_RESULT,
                timeline.algorithmFinishedAt(), receivedAt);
    }

    /**
     * Records the phases the algorithm measured itself ({@code executionMetrics} in its output).
     *
     * @param observation       execution observation
     * @param algorithmResponse algorithm output
     */
    private void recordReportedPhases(
            AlgorithmExecutionObservation observation, AlgorithmJsonPayload algorithmResponse) {
        try {
            JSONObject executionMetrics = new JSONObject(algorithmResponse.getJson())
                    .optJSONObject(FIELD_EXECUTION_METRICS);
            if (executionMetrics == null) {
                return;
            }
            for (AlgorithmExecutionPhase phase : AlgorithmExecutionPhase.values()) {
                if (phase.isReportedByAlgorithm() && executionMetrics.has(phase.getReportedKey())) {
                    long millis = executionMetrics.optLong(phase.getReportedKey());
                    observation.recordReportedPhase(phase, Duration.ofMillis(millis));
                }
            }
        } catch (JSONException exception) {
            logger.warn("Could not read algorithm execution metrics: {}", exception.getMessage());
        }
    }

    /**
     * Marks the plan as failed and notifies clients.
     *
     * @param planId plan identifier
     * @param reason failure reason
     * @throws RuntimeException when the failure cannot be stored
     */
    private void markFailed(UUID planId, InfrastructurePlanFailureReason reason) {
        InfrastructurePlan failedPlan = this.persistAlgorithmExecutionResultUseCase.markExecutionFailed(planId, reason);
        this.notifyPlanUpdated(failedPlan);
    }

    /**
     * Notifies clients of the current state of a plan.
     *
     * @param plan updated plan
     */
    private void notifyPlanUpdated(InfrastructurePlan plan) {
        InfrastructurePlanFailureReason failureReason = plan.getFailureReason()
                .map(InfrastructurePlanFailureReason::new)
                .orElse(null);
        this.executionNotifier.notifyPlanUpdated(plan.getId(), plan.getExecutionState(), failureReason);
    }

    /**
     * Returns a readable description of an exception.
     *
     * @param exception exception
     * @return message, or class name when there is no message
     */
    private static String describe(RuntimeException exception) {
        return exception.getMessage() != null ? exception.getMessage() : exception.getClass().getSimpleName();
    }
}
