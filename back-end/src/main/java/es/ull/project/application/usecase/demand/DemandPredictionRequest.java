package es.ull.project.application.usecase.demand;

import es.ull.project.domain.entity.Container;
import es.ull.project.domain.valueobject.demand.DemandPredictionParameters;
import java.util.List;

/**
 * Input of a daily demand prediction: the containers selected for an algorithm execution and how
 * their demand is predicted from the population grid.
 *
 * @param containers containers whose daily demand is predicted
 * @param parameters radius, cell subdivisions and generation rates
 */
public record DemandPredictionRequest(List<Container> containers, DemandPredictionParameters parameters) {

    private static final String ERROR_CONTAINERS_NOT_DEFINED = "A demand prediction needs at least one container";
    private static final String ERROR_PARAMETERS_NOT_DEFINED = "The demand prediction parameters are not defined";

    /**
     * Validates the request and copies the container list.
     */
    public DemandPredictionRequest {
        if (containers == null || containers.isEmpty()) {
            throw new IllegalArgumentException(ERROR_CONTAINERS_NOT_DEFINED);
        }
        if (parameters == null) {
            throw new IllegalArgumentException(ERROR_PARAMETERS_NOT_DEFINED);
        }
        containers = List.copyOf(containers);
    }
}
