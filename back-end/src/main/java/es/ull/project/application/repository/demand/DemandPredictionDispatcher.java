package es.ull.project.application.repository.demand;

import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.demand.DemandPredictionRequest;

/**
 * Output port that hands a daily demand prediction to the demand service and returns without
 * waiting for it. The result comes back through
 * {@link es.ull.project.application.usecase.demand.CompleteDemandPredictionUseCase}.
 */
public interface DemandPredictionDispatcher {

    /**
     * Hands the prediction to the demand service. Returns as soon as it has been accepted.
     *
     * @param ticket  identity and timeline of the algorithm execution waiting for the prediction
     * @param request containers and prediction parameters
     * @throws RuntimeException when the prediction cannot be accepted (broker unreachable, no
     *                          demand service with this runner); it has not started
     */
    void dispatch(AlgorithmExecutionTicket ticket, DemandPredictionRequest request);
}
