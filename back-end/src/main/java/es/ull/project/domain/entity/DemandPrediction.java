package es.ull.project.domain.entity;

import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.demand.ContainerDemandUpdate;
import es.ull.project.domain.valueobject.time.ExecutedAt;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * DemandPrediction
 *
 * Daily demand predicted for the containers of an infrastructure plan before its algorithm
 * execution, from a population grid. It keeps the document computed by the demand worker (Voronoi
 * regions, grid cells and the demand of every container, used to draw the map of the plan) and,
 * for every container, the demand of the request and the one sent to the algorithm. The prediction
 * only applies to that execution: the containers keep their daily demand. There is at most one per
 * plan, identified by it.
 */
public class DemandPrediction {

    public static final String PLAN_NOT_DEFINED = "The infrastructure plan of a demand prediction is not defined";
    public static final String PREDICTED_AT_NOT_DEFINED = "The time of a demand prediction is not defined";
    public static final String RESULT_NOT_DEFINED = "The result of a demand prediction is not defined";
    public static final String UPDATES_NOT_DEFINED = "The container updates of a demand prediction are not defined";

    /**
     * Infrastructure plan whose execution used this prediction (also the identifier).
     * It is a required and immutable attribute.
     */
    private final UUID infrastructurePlanId;

    /**
     * Time the prediction was received.
     * It is a required attribute.
     */
    private final ExecutedAt predictedAt;

    /**
     * Prediction document produced by the demand worker ({@code contract/schemas/demand-result.schema.json}).
     * It is a required attribute.
     */
    private final AlgorithmJsonPayload result;

    /**
     * Demand of every container before and after the prediction.
     * It is a required attribute.
     */
    private final List<ContainerDemandUpdate> containerUpdates;

    /**
     * Creates a demand prediction.
     *
     * @param infrastructurePlanId plan whose execution used it
     * @param predictedAt          time the prediction was received
     * @param result               document produced by the demand worker
     * @param containerUpdates     demand of every container before and after
     * @throws IllegalArgumentException if a required value is null
     */
    public DemandPrediction(
            UUID infrastructurePlanId,
            ExecutedAt predictedAt,
            AlgorithmJsonPayload result,
            List<ContainerDemandUpdate> containerUpdates) {
        if (infrastructurePlanId == null) {
            throw new IllegalArgumentException(PLAN_NOT_DEFINED);
        }
        if (predictedAt == null) {
            throw new IllegalArgumentException(PREDICTED_AT_NOT_DEFINED);
        }
        if (result == null) {
            throw new IllegalArgumentException(RESULT_NOT_DEFINED);
        }
        if (containerUpdates == null) {
            throw new IllegalArgumentException(UPDATES_NOT_DEFINED);
        }
        this.infrastructurePlanId = infrastructurePlanId;
        this.predictedAt = predictedAt;
        this.result = result;
        this.containerUpdates = List.copyOf(containerUpdates);
    }

    /**
     * Returns the plan of the prediction.
     *
     * @return infrastructure plan identifier
     */
    public UUID getInfrastructurePlanId() {
        return this.infrastructurePlanId;
    }

    /**
     * Returns the time the prediction was received.
     *
     * @return prediction time
     */
    public ExecutedAt getPredictedAt() {
        return this.predictedAt;
    }

    /**
     * Returns the document produced by the demand worker.
     *
     * @return prediction JSON
     */
    public AlgorithmJsonPayload getResult() {
        return this.result;
    }

    /**
     * Returns the demand of every container before and after the prediction.
     *
     * @return unmodifiable list of updates
     */
    public List<ContainerDemandUpdate> getContainerUpdates() {
        return this.containerUpdates;
    }

    /**
     * Returns how many containers got a different daily demand in the execution.
     *
     * @return number of containers whose demand changed
     */
    public long countChangedContainers() {
        return this.containerUpdates.stream().filter(ContainerDemandUpdate::changesDemand).count();
    }

    /**
     * Returns how many containers were sent to the algorithm with their predicted demand.
     *
     * @return number of containers covered by the population grid
     */
    public long countAppliedContainers() {
        return this.containerUpdates.stream().filter(ContainerDemandUpdate::isApplied).count();
    }

    /**
     * Compares the prediction with another object: one prediction per plan.
     *
     * @param otherObject object to compare
     * @return true if both belong to the same plan
     */
    @Override
    public boolean equals(Object otherObject) {
        if (this == otherObject) {
            return true;
        }
        if (otherObject == null || this.getClass() != otherObject.getClass()) {
            return false;
        }
        return this.infrastructurePlanId.equals(((DemandPrediction) otherObject).infrastructurePlanId);
    }

    /**
     * Returns the hash code of the prediction.
     *
     * @return hash code of the plan identifier
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.infrastructurePlanId);
    }

    /**
     * Returns a readable representation (without the prediction document).
     *
     * @return text
     */
    @Override
    public String toString() {
        return String.format(
                "DemandPrediction={infrastructurePlanId=%s, predictedAt=%s, containerUpdates=%s}",
                this.infrastructurePlanId, this.predictedAt, this.containerUpdates.size());
    }
}
