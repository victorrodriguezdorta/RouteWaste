package es.ull.project.domain.valueobject.demand;

import java.util.Objects;
import java.util.UUID;

/**
 * ContainerDemandUpdate
 *
 * Daily demand of one container in an algorithm execution with demand prediction: the demand of
 * the request (the one of the container), the predicted one, and whether the container lies
 * outside the area of the population grid (its prediction is not reliable, so the execution keeps
 * the demand of the request). The container itself is never changed. Immutable value object.
 */
public final class ContainerDemandUpdate {

    private static final String ERROR_CONTAINER_ID = "The container of a demand update is not defined";
    private static final String ERROR_PREVIOUS = "The previous demand of a container is not defined";
    private static final String ERROR_PREDICTED = "The predicted demand of a container is not defined";

    /**
     * Container whose demand was predicted.
     * It is a required attribute.
     */
    private final UUID containerId;

    /**
     * Daily demand of the container before the prediction.
     * It is a required attribute.
     */
    private final DailyWasteDemandLitersPerDay previousDemand;

    /**
     * Daily demand predicted from the population grid.
     * It is a required attribute.
     */
    private final DailyWasteDemandLitersPerDay predictedDemand;

    /**
     * True when the container lies outside the area of the population grid.
     * It is a required attribute.
     */
    private final boolean outOfCoverage;

    /**
     * Creates the update.
     *
     * @param containerId     container
     * @param previousDemand  demand before the prediction
     * @param predictedDemand predicted demand
     * @param outOfCoverage   whether the container is outside the grid
     * @throws IllegalArgumentException if a required value is null
     */
    public ContainerDemandUpdate(
            UUID containerId,
            DailyWasteDemandLitersPerDay previousDemand,
            DailyWasteDemandLitersPerDay predictedDemand,
            boolean outOfCoverage) {
        if (containerId == null) {
            throw new IllegalArgumentException(ERROR_CONTAINER_ID);
        }
        if (previousDemand == null) {
            throw new IllegalArgumentException(ERROR_PREVIOUS);
        }
        if (predictedDemand == null) {
            throw new IllegalArgumentException(ERROR_PREDICTED);
        }
        this.containerId = containerId;
        this.previousDemand = previousDemand;
        this.predictedDemand = predictedDemand;
        this.outOfCoverage = outOfCoverage;
    }

    /**
     * Returns the container.
     *
     * @return container identifier
     */
    public UUID getContainerId() {
        return this.containerId;
    }

    /**
     * Returns the demand before the prediction.
     *
     * @return previous demand
     */
    public DailyWasteDemandLitersPerDay getPreviousDemand() {
        return this.previousDemand;
    }

    /**
     * Returns the predicted demand.
     *
     * @return predicted demand
     */
    public DailyWasteDemandLitersPerDay getPredictedDemand() {
        return this.predictedDemand;
    }

    /**
     * Tells whether the container lies outside the area of the population grid.
     *
     * @return true when the prediction of this container is not reliable
     */
    public boolean isOutOfCoverage() {
        return this.outOfCoverage;
    }

    /**
     * Tells whether the execution used the predicted demand of the container.
     *
     * @return true when the container is covered by the population grid
     */
    public boolean isApplied() {
        return !this.outOfCoverage;
    }

    /**
     * Tells whether the prediction changes the demand the algorithm receives for the container.
     *
     * @return true when the container is covered by the grid and the demand differs
     */
    public boolean changesDemand() {
        return !this.outOfCoverage && !this.previousDemand.equals(this.predictedDemand);
    }

    /**
     * Returns the demand the algorithm receives for the container in the execution.
     *
     * @return predicted demand, or the previous one when the container is out of coverage
     */
    public DailyWasteDemandLitersPerDay getResultingDemand() {
        return this.outOfCoverage ? this.previousDemand : this.predictedDemand;
    }

    /**
     * Compares the update with another object.
     *
     * @param otherObject object to compare
     * @return true if both describe the same update
     */
    @Override
    public boolean equals(Object otherObject) {
        if (this == otherObject) {
            return true;
        }
        if (otherObject == null || this.getClass() != otherObject.getClass()) {
            return false;
        }
        ContainerDemandUpdate other = (ContainerDemandUpdate) otherObject;
        return this.outOfCoverage == other.outOfCoverage
                && this.containerId.equals(other.containerId)
                && this.previousDemand.equals(other.previousDemand)
                && this.predictedDemand.equals(other.predictedDemand);
    }

    /**
     * Returns the hash code of the update.
     *
     * @return hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.containerId, this.previousDemand, this.predictedDemand, this.outOfCoverage);
    }

    /**
     * Returns a readable representation.
     *
     * @return text
     */
    @Override
    public String toString() {
        return String.format(
                "ContainerDemandUpdate={containerId=%s, previousDemand=%s, predictedDemand=%s, outOfCoverage=%s}",
                this.containerId, this.previousDemand, this.predictedDemand, this.outOfCoverage);
    }
}
