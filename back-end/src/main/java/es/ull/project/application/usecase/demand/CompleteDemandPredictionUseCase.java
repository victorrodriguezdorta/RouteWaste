package es.ull.project.application.usecase.demand;

import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;

/**
 * Input port used by the demand worker adapter to report the daily demand prediction requested
 * before an algorithm execution.
 *
 * <p>Results may arrive more than once or after the plan changed (deleted, failed by the timeout
 * watchdog): both methods ignore executions whose plan is no longer waiting for its prediction.
 */
public interface CompleteDemandPredictionUseCase {

    /**
     * Updates the daily demand of the predicted containers, stores the prediction and hands the
     * algorithm execution of the plan to the algorithm runner.
     *
     * @param ticket  execution identity and timeline (with the time the prediction was requested)
     * @param outcome predicted demands and prediction document
     * @throws RuntimeException when neither the prediction nor the failure can be stored, so that
     *                          the result can be delivered again
     */
    void complete(AlgorithmExecutionTicket ticket, DemandPredictionOutcome outcome);

    /**
     * Fails the plan because its demand could not be predicted.
     *
     * @param ticket execution identity and timeline
     * @param reason reason reported by the demand worker
     * @throws RuntimeException when the failure cannot be stored, so that it can be delivered again
     */
    void fail(AlgorithmExecutionTicket ticket, InfrastructurePlanFailureReason reason);
}
