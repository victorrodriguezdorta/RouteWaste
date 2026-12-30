package es.ull.project.domain.valueobject.algorithm;

import java.util.Objects;

/**
 * MaxDailyDistanceKilometers
 *
 * Represents the maximum distance, in kilometres, that each vehicle may drive per day during an
 * algorithm execution, including the return to its facility. The algorithm measures route legs as
 * straight lines between stops, so the limit is expressed in the same terms.
 * Immutable value object that encapsulates a positive number of at most 1000 kilometres.
 * It is an optional attribute.
 */
public final class MaxDailyDistanceKilometers {

    private static final String ERROR_DISTANCE_NOT_VALID =
            "Maximum daily distance must be greater than 0 and at most 1000 kilometres";
    private static final double MIN_EXCLUSIVE_KILOMETERS = 0.0;
    private static final double MAX_KILOMETERS = 1000.0;

    /**
     * The maximum daily distance in kilometres.
     * It is a required attribute.
     */
    private final double kilometers;

    /**
     * Creates a new MaxDailyDistanceKilometers.
     *
     * @param kilometers the maximum distance per vehicle and day; must be within (0, 1000]
     * @throws IllegalArgumentException if the value is not finite or out of range
     */
    public MaxDailyDistanceKilometers(double kilometers) {
        if (!Double.isFinite(kilometers) || kilometers <= MIN_EXCLUSIVE_KILOMETERS || kilometers > MAX_KILOMETERS) {
            throw new IllegalArgumentException(ERROR_DISTANCE_NOT_VALID);
        }
        this.kilometers = kilometers;
    }

    /**
     * Returns the maximum daily distance in kilometres.
     *
     * @return maximum daily distance in kilometres
     */
    public double getValue() {
        return this.kilometers;
    }

    /**
     * Checks equality based on the distance value.
     *
     * @param otherObject the object to compare with
     * @return {@code true} if the other object has the same value
     */
    @Override
    public boolean equals(Object otherObject) {
        if (this == otherObject) {
            return true;
        }
        if (otherObject == null || this.getClass() != otherObject.getClass()) {
            return false;
        }
        MaxDailyDistanceKilometers other = (MaxDailyDistanceKilometers) otherObject;
        return Double.compare(this.kilometers, other.kilometers) == 0;
    }

    /**
     * Returns a hash code based on the distance value.
     *
     * @return hash code for this instance
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.kilometers);
    }

    /**
     * Returns a string representation of this value object.
     *
     * @return string representation
     */
    @Override
    public String toString() {
        return "MaxDailyDistanceKilometers={" + this.kilometers + "}";
    }
}
