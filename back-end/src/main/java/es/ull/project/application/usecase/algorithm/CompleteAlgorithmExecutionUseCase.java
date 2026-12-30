package es.ull.project.application.usecase.algorithm;

import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import java.util.UUID;

/**
 * Input port used by algorithm runners to report the progress of an execution.
 *
 * <p>Messages may arrive more than once or after the plan changed (deleted by the user, failed by
 * the timeout watchdog): every method ignores executions whose plan is no longer in progress, so
 * runners can deliver at least once.
 */
public interface CompleteAlgorithmExecutionUseCase {

    /**
     * Moves a queued plan to {@code RUNNING} because a runner started solving it.
     *
     * @param planId plan identifier
     * @return true if the plan was queued and is now running
     */
    boolean markStarted(UUID planId);

    /**
     * Stores the solution and moves the plan to {@code COMPLETED} (or {@code FAILED} if the
     * solution cannot be stored), recording the execution telemetry.
     *
     * @param ticket            execution identity and timeline, including the algorithm run
     * @param algorithmResponse solution JSON returned by the algorithm
     * @throws RuntimeException when neither the solution nor the failure can be stored (for
     *                          instance MongoDB is down), so that the runner can retry
     */
    void complete(AlgorithmExecutionTicket ticket, AlgorithmJsonPayload algorithmResponse);

    /**
     * Moves the plan to {@code FAILED}, recording the execution telemetry.
     *
     * @param ticket execution identity and timeline
     * @param reason failure reason shown to the user
     * @throws RuntimeException when the failure cannot be stored, so that the runner can retry
     */
    void fail(AlgorithmExecutionTicket ticket, InfrastructurePlanFailureReason reason);
}
