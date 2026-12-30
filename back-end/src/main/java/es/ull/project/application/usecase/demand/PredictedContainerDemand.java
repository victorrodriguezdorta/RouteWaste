package es.ull.project.application.usecase.demand;

import es.ull.project.domain.valueobject.demand.DailyWasteDemandLitersPerDay;
import java.util.UUID;

/**
 * Daily demand the demand worker predicted for one container.
 *
 * @param containerId   container
 * @param demand        predicted daily demand
 * @param outOfCoverage true when the container lies outside the population grid (its demand is kept)
 */
public record PredictedContainerDemand(UUID containerId, DailyWasteDemandLitersPerDay demand, boolean outOfCoverage) {

    private static final String ERROR_CONTAINER_NOT_DEFINED = "The container of a predicted demand is not defined";
    private static final String ERROR_DEMAND_NOT_DEFINED = "The predicted demand of a container is not defined";

    /**
     * Validates the predicted demand.
     */
    public PredictedContainerDemand {
        if (containerId == null) {
            throw new IllegalArgumentException(ERROR_CONTAINER_NOT_DEFINED);
        }
        if (demand == null) {
            throw new IllegalArgumentException(ERROR_DEMAND_NOT_DEFINED);
        }
    }
}
