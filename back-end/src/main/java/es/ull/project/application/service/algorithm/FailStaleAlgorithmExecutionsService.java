package es.ull.project.application.service.algorithm;

import es.ull.project.application.repository.InfrastructurePlanRepository;
import es.ull.project.application.repository.infrastructureplan.InfrastructurePlanExecutionNotifier;
import es.ull.project.application.usecase.algorithm.FailStaleAlgorithmExecutionsUseCase;
import es.ull.project.application.usecase.algorithm.PersistAlgorithmExecutionResultUseCase;
import es.ull.project.domain.entity.InfrastructurePlan;
import es.ull.project.domain.enumerate.InfrastructurePlanExecutionState;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import es.ull.project.domain.valueobject.time.ExecutedAt;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.EnumSet;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fails plans whose execution will never finish, so they do not stay "in progress" forever.
 */
public class FailStaleAlgorithmExecutionsService implements FailStaleAlgorithmExecutionsUseCase {

    private static final Logger logger = LoggerFactory.getLogger(FailStaleAlgorithmExecutionsService.class);
    private static final int NONE = 0;
    private static final String ERR_THRESHOLD_NOT_DEFINED = "The stale execution threshold is not defined";
    private static final String ERR_REASON_NOT_DEFINED = "The stale execution failure reason is not defined";

    private final InfrastructurePlanRepository infrastructurePlanRepository;
    private final PersistAlgorithmExecutionResultUseCase persistAlgorithmExecutionResultUseCase;
    private final InfrastructurePlanExecutionNotifier executionNotifier;

    /**
     * Creates the service.
     *
     * @param infrastructurePlanRepository           finds plans in progress
     * @param persistAlgorithmExecutionResultUseCase marks plans as failed
     * @param executionNotifier                      notifies clients of plan state changes
     */
    public FailStaleAlgorithmExecutionsService(
            InfrastructurePlanRepository infrastructurePlanRepository,
            PersistAlgorithmExecutionResultUseCase persistAlgorithmExecutionResultUseCase,
            InfrastructurePlanExecutionNotifier executionNotifier) {
        this.infrastructurePlanRepository = infrastructurePlanRepository;
        this.persistAlgorithmExecutionResultUseCase = persistAlgorithmExecutionResultUseCase;
        this.executionNotifier = executionNotifier;
    }

    /**
     * Fails every plan in progress accepted before the threshold. A plan that cannot be failed is
     * logged and skipped; the next run tries again.
     *
     * @param acceptedBefore plans accepted before this time are failed
     * @param reason         failure reason
     * @return number of plans failed
     */
    @Override
    public int failExecutionsAcceptedBefore(Instant acceptedBefore, InfrastructurePlanFailureReason reason) {
        if (acceptedBefore == null) {
            throw new IllegalArgumentException(ERR_THRESHOLD_NOT_DEFINED);
        }
        if (reason == null) {
            throw new IllegalArgumentException(ERR_REASON_NOT_DEFINED);
        }
        int failed = NONE;
        for (InfrastructurePlan plan : this.infrastructurePlanRepository.findByExecutionStates(
                EnumSet.of(InfrastructurePlanExecutionState.QUEUED, InfrastructurePlanExecutionState.RUNNING))) {
            Optional<Instant> acceptedAt = acceptedAt(plan);
            if (acceptedAt.isEmpty() || !acceptedAt.get().isBefore(acceptedBefore)) {
                continue;
            }
            try {
                InfrastructurePlan failedPlan =
                        this.persistAlgorithmExecutionResultUseCase.markExecutionFailed(plan.getId(), reason);
                this.executionNotifier.notifyPlanUpdated(failedPlan.getId(), failedPlan.getExecutionState(), reason);
                failed++;
                logger.warn("Infrastructure plan {} failed: {}", plan.getId(), reason.getValue());
            } catch (RuntimeException exception) {
                logger.warn("Could not fail stale infrastructure plan {}: {}", plan.getId(), exception.getMessage());
            }
        }
        return failed;
    }

    /**
     * Returns the time a plan was accepted (its {@code executedAt}).
     *
     * @param plan plan
     * @return acceptance time, or empty when unknown
     */
    private static Optional<Instant> acceptedAt(InfrastructurePlan plan) {
        Optional<ExecutedAt> executedAt = plan.getExecutedAt();
        if (executedAt.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(ZonedDateTime.parse(executedAt.get().getTimestamp()).toInstant());
        } catch (DateTimeParseException exception) {
            return Optional.empty();
        }
    }
}
