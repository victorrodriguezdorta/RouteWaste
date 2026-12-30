package es.ull.project.application.usecase.algorithm;

import es.ull.project.domain.entity.InfrastructurePlan;

/**
 * Accepts an algorithm execution request: validates it, stores a {@code QUEUED} plan and hands
 * the execution to the configured runner without waiting for it.
 */
public interface StartAlgorithmExecutionUseCase {

    /**
     * Starts an algorithm execution.
     *
     * @param command execution request
     * @return the plan in {@code QUEUED} state
     * @throws IllegalArgumentException                                     when the request is invalid
     * @throws java.util.NoSuchElementException                             when a referenced entity does not exist
     * @throws es.ull.project.application.exception.AlgorithmDispatchException when the runner cannot take
     *                                                                      the execution (the plan is marked as failed)
     */
    InfrastructurePlan start(StartAlgorithmExecutionCommand command);
}
