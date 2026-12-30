package es.ull.project.application.usecase.demand;

import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import java.util.List;

/**
 * Result of a daily demand prediction, as delivered by the demand worker.
 *
 * @param containers predicted demand of every container of the request
 * @param result     whole prediction document (Voronoi regions, grid cells...), kept to draw it
 */
public record DemandPredictionOutcome(List<PredictedContainerDemand> containers, AlgorithmJsonPayload result) {

    private static final String ERROR_CONTAINERS_NOT_DEFINED = "The predicted container demands are not defined";
    private static final String ERROR_RESULT_NOT_DEFINED = "The demand prediction document is not defined";

    /**
     * Validates the outcome and copies the container list.
     */
    public DemandPredictionOutcome {
        if (containers == null) {
            throw new IllegalArgumentException(ERROR_CONTAINERS_NOT_DEFINED);
        }
        if (result == null) {
            throw new IllegalArgumentException(ERROR_RESULT_NOT_DEFINED);
        }
        containers = List.copyOf(containers);
    }
}
