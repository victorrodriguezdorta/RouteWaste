package es.ull.project.application.usecase.algorithm;

import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.algorithm.AveragePickupTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.AverageTransferTimeMinutes;
import es.ull.project.domain.valueobject.algorithm.CollectionStartTime;
import es.ull.project.domain.valueobject.algorithm.GreedyWeights;
import es.ull.project.domain.valueobject.algorithm.MaxDailyDistanceKilometers;
import es.ull.project.domain.valueobject.algorithm.NumberOfDays;
import es.ull.project.domain.valueobject.cost.MaximumBudget;
import es.ull.project.domain.valueobject.demand.DemandPredictionParameters;
import java.util.List;
import java.util.UUID;

/**
 * Input of an algorithm execution request, with defaults already applied.
 *
 * @param facilitiesWithVehicles     selected facilities and their vehicles
 * @param selectedContainerIds       selected containers
 * @param numberOfDays               planning horizon
 * @param averagePickupTimeMinutes   average pickup time per stop
 * @param collectionStartTime        daily collection start time
 * @param averageTransferTimeMinutes average transfer time at the facility
 * @param greedyWeights              weights of the greedy score
 * @param maxBudget                  maximum budget
 * @param executionRequestJson       snapshot of the client request, stored with the plan
 * @param demandPrediction           how to predict the daily demand of the containers from the
 *                                   population grid before running the algorithm, or null to use
 *                                   their current demand
 * @param maxDailyDistanceKilometers maximum distance each vehicle may drive per day, including the
 *                                   return to its facility, or null when not limited
 */
public record StartAlgorithmExecutionCommand(
        List<AlgorithmExecutionSelection> facilitiesWithVehicles,
        List<UUID> selectedContainerIds,
        NumberOfDays numberOfDays,
        AveragePickupTimeMinutes averagePickupTimeMinutes,
        CollectionStartTime collectionStartTime,
        AverageTransferTimeMinutes averageTransferTimeMinutes,
        GreedyWeights greedyWeights,
        MaximumBudget maxBudget,
        AlgorithmJsonPayload executionRequestJson,
        DemandPredictionParameters demandPrediction,
        MaxDailyDistanceKilometers maxDailyDistanceKilometers) {

    /**
     * Creates a request that uses the current daily demand of the containers.
     *
     * @param facilitiesWithVehicles     selected facilities and their vehicles
     * @param selectedContainerIds       selected containers
     * @param numberOfDays               planning horizon
     * @param averagePickupTimeMinutes   average pickup time per stop
     * @param collectionStartTime        daily collection start time
     * @param averageTransferTimeMinutes average transfer time at the facility
     * @param greedyWeights              weights of the greedy score
     * @param maxBudget                  maximum budget
     * @param executionRequestJson       snapshot of the client request, stored with the plan
     */
    public StartAlgorithmExecutionCommand(
            List<AlgorithmExecutionSelection> facilitiesWithVehicles,
            List<UUID> selectedContainerIds,
            NumberOfDays numberOfDays,
            AveragePickupTimeMinutes averagePickupTimeMinutes,
            CollectionStartTime collectionStartTime,
            AverageTransferTimeMinutes averageTransferTimeMinutes,
            GreedyWeights greedyWeights,
            MaximumBudget maxBudget,
            AlgorithmJsonPayload executionRequestJson) {
        this(facilitiesWithVehicles, selectedContainerIds, numberOfDays, averagePickupTimeMinutes,
                collectionStartTime, averageTransferTimeMinutes, greedyWeights, maxBudget, executionRequestJson, null);
    }

    /**
     * Creates a command without a daily distance limit for the vehicles.
     *
     * @param facilitiesWithVehicles     selected facilities and vehicles
     * @param selectedContainerIds       selected container identifiers
     * @param numberOfDays               planning horizon
     * @param averagePickupTimeMinutes   pickup time per container
     * @param collectionStartTime        daily start time
     * @param averageTransferTimeMinutes travel time per leg
     * @param greedyWeights              greedy scoring weights
     * @param maxBudget                  maximum budget
     * @param executionRequestJson       snapshot of the client request
     * @param demandPrediction           demand prediction parameters, or null for no prediction
     */
    public StartAlgorithmExecutionCommand(
            List<AlgorithmExecutionSelection> facilitiesWithVehicles,
            List<UUID> selectedContainerIds,
            NumberOfDays numberOfDays,
            AveragePickupTimeMinutes averagePickupTimeMinutes,
            CollectionStartTime collectionStartTime,
            AverageTransferTimeMinutes averageTransferTimeMinutes,
            GreedyWeights greedyWeights,
            MaximumBudget maxBudget,
            AlgorithmJsonPayload executionRequestJson,
            DemandPredictionParameters demandPrediction) {
        this(facilitiesWithVehicles, selectedContainerIds, numberOfDays, averagePickupTimeMinutes,
                collectionStartTime, averageTransferTimeMinutes, greedyWeights, maxBudget, executionRequestJson,
                demandPrediction, null);
    }

    /**
     * Tells whether the daily demand of the containers has to be predicted first.
     *
     * @return true when a demand prediction was requested
     */
    public boolean predictsDemand() {
        return this.demandPrediction != null;
    }
}
