package es.ull.project.application.usecase.algorithm;

import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import java.time.Instant;

/**
 * Fails executions that will never finish: queued or running for too long (lost by a runner), or
 * left in progress by a back-end restart when the runner kept them in memory.
 */
public interface FailStaleAlgorithmExecutionsUseCase {

    /**
     * Marks as {@code FAILED} every plan still {@code QUEUED} or {@code RUNNING} that was accepted
     * before the given time.
     *
     * @param acceptedBefore plans accepted before this time are failed
     * @param reason         failure reason shown to the user
     * @return number of plans failed
     */
    int failExecutionsAcceptedBefore(Instant acceptedBefore, InfrastructurePlanFailureReason reason);
}
