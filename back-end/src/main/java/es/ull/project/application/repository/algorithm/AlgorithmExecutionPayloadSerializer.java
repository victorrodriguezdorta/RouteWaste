package es.ull.project.application.repository.algorithm;

import es.ull.project.application.usecase.algorithm.AlgorithmExecutionResult;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.algorithm.MaxDailyDistanceKilometers;
import es.ull.project.domain.valueobject.cost.MaximumBudget;
import es.ull.project.domain.valueobject.demand.DailyWasteDemandLitersPerDay;
import java.util.Map;
import java.util.UUID;

/**
 * Serializes a processed algorithm execution result into JSON for the external runner.
 */
public interface AlgorithmExecutionPayloadSerializer {

    /**
     * Builds the JSON payload passed to the algorithm container.
     *
     * @param result           resolved entities and planning parameters
     * @param maxBudget        maximum budget applied to the execution
     * @param maxDailyDistance maximum distance per vehicle and day, or null when not limited
     * @return JSON payload for the algorithm runner
     */
    AlgorithmJsonPayload serialize(
            AlgorithmExecutionResult result, MaximumBudget maxBudget, MaxDailyDistanceKilometers maxDailyDistance);

    /**
     * Returns a copy of a payload with the daily demand of some of its selected containers
     * replaced (after predicting it from the population grid).
     *
     * @param payload JSON payload built by {@link #serialize}
     * @param demands new daily demand by container identifier; other containers keep theirs
     * @return updated JSON payload
     */
    AlgorithmJsonPayload withContainerDemands(
            AlgorithmJsonPayload payload, Map<UUID, DailyWasteDemandLitersPerDay> demands);

    /**
     * Reads the daily demand of the selected containers of a payload: the demand the algorithm
     * receives unless a prediction replaces it.
     *
     * @param payload JSON payload built by {@link #serialize}
     * @return daily demand by container identifier, in payload order
     */
    Map<UUID, DailyWasteDemandLitersPerDay> containerDemands(AlgorithmJsonPayload payload);
}
