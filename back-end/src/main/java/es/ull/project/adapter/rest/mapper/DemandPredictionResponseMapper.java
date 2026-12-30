package es.ull.project.adapter.rest.mapper;

import es.ull.project.adapter.rest.response.demand.ContainerDemandUpdateResponseBody;
import es.ull.project.adapter.rest.response.demand.DemandPredictionResponseBody;
import es.ull.project.domain.entity.DemandPrediction;
import es.ull.project.domain.valueobject.demand.ContainerDemandUpdate;

/**
 * Maps demand predictions to REST response bodies.
 */
public class DemandPredictionResponseMapper {

    private static final String ERROR_UTILITY_CLASS_INSTANTIATION = "This is a utility class and cannot be instantiated.";

    /**
     * Private constructor to prevent instantiation of this utility class.
     */
    private DemandPredictionResponseMapper() {
        throw new UnsupportedOperationException(ERROR_UTILITY_CLASS_INSTANTIATION);
    }

    /**
     * Maps a demand prediction to its response body.
     *
     * @param prediction demand prediction of a plan
     * @return response body
     */
    public static DemandPredictionResponseBody toResponseBody(DemandPrediction prediction) {
        DemandPredictionResponseBody body = new DemandPredictionResponseBody();
        body.infrastructurePlanId = prediction.getInfrastructurePlanId().toString();
        body.predictedAt = prediction.getPredictedAt().getTimestamp();
        body.appliedContainers = prediction.countAppliedContainers();
        body.containerUpdates = prediction.getContainerUpdates().stream()
                .map(DemandPredictionResponseMapper::toResponseBody)
                .toList();
        body.prediction = prediction.getResult().getJson();
        return body;
    }

    /**
     * Maps the update of one container.
     *
     * @param update demand of the request and predicted demand
     * @return response body
     */
    private static ContainerDemandUpdateResponseBody toResponseBody(ContainerDemandUpdate update) {
        ContainerDemandUpdateResponseBody body = new ContainerDemandUpdateResponseBody();
        body.containerId = update.getContainerId().toString();
        body.previousDailyDemandLitersPerDay = update.getPreviousDemand().getLitersPerDay();
        body.predictedDailyDemandLitersPerDay = update.getPredictedDemand().getLitersPerDay();
        body.outOfCoverage = update.isOutOfCoverage();
        body.applied = update.isApplied();
        return body;
    }
}
