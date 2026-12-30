package es.ull.project.domain.valueobject.demand;

import java.util.Objects;

/**
 * DemandPredictionParameters
 *
 * How the daily demand of the containers is predicted from the population grid before an
 * algorithm execution: every grid cell (or sub-cell sample) is assigned to its nearest container
 * site within {@link #getRadiusMeters()}, whatever its waste type, and its population becomes
 * litres per day through a single generation rate (mixed waste, as if nothing were recycled).
 * Immutable value object.
 */
public final class DemandPredictionParameters {

    /** Smallest radius, in metres. */
    public static final double MIN_RADIUS_METERS = 1.0;
    /** Largest radius, in metres. */
    public static final double MAX_RADIUS_METERS = 10_000.0;
    /** Cell subdivisions when none is given: each cell is assigned as a whole. */
    public static final int DEFAULT_CELL_SUBDIVISIONS = 1;
    /** Smallest number of samples per side of a cell. */
    public static final int MIN_CELL_SUBDIVISIONS = 1;
    /** Largest number of samples per side of a cell. */
    public static final int MAX_CELL_SUBDIVISIONS = 10;
    /** Smallest generation rate, in litres per inhabitant and day. */
    public static final double MIN_LITERS_PER_INHABITANT_PER_DAY = 0.0;
    /** Largest generation rate, in litres per inhabitant and day. */
    public static final double MAX_LITERS_PER_INHABITANT_PER_DAY = 1_000.0;
    /**
     * Generation rate when none is given: the mixed waste of one inhabitant and day (the sum of
     * the residual, packaging, paper, glass and organic fractions), as nothing is recycled.
     */
    public static final double DEFAULT_LITERS_PER_INHABITANT_PER_DAY = 7.2;

    private static final String ERROR_RADIUS =
            "Demand prediction radius must be between 1 and 10000 meters";
    private static final String ERROR_SUBDIVISIONS =
            "Demand prediction cell subdivisions must be between 1 and 10";
    private static final String ERROR_RATE =
            "Demand prediction liters per inhabitant per day must be between 0 and 1000";
    private static final int ZERO = 0;

    /**
     * Distance a resident walks to a container, in metres.
     * It is a required attribute.
     */
    private final double radiusMeters;

    /**
     * Samples per side of every grid cell (1 assigns each cell as a whole).
     * It is a required attribute.
     */
    private final int cellSubdivisions;

    /**
     * Litres generated per inhabitant and day, the same for every container.
     * It is a required attribute.
     */
    private final double litersPerInhabitantPerDay;

    /**
     * Creates the parameters.
     *
     * @param radiusMeters              radius in metres, between {@value #MIN_RADIUS_METERS} and
     *                                  {@value #MAX_RADIUS_METERS}
     * @param cellSubdivisions          samples per side of a cell, between 1 and 10
     * @param litersPerInhabitantPerDay generation rate, between
     *                                  {@value #MIN_LITERS_PER_INHABITANT_PER_DAY} and
     *                                  {@value #MAX_LITERS_PER_INHABITANT_PER_DAY}
     * @throws IllegalArgumentException if a value is out of range
     */
    public DemandPredictionParameters(double radiusMeters, int cellSubdivisions, double litersPerInhabitantPerDay) {
        if (Double.isNaN(radiusMeters) || radiusMeters < MIN_RADIUS_METERS || radiusMeters > MAX_RADIUS_METERS) {
            throw new IllegalArgumentException(ERROR_RADIUS);
        }
        if (cellSubdivisions < MIN_CELL_SUBDIVISIONS || cellSubdivisions > MAX_CELL_SUBDIVISIONS) {
            throw new IllegalArgumentException(ERROR_SUBDIVISIONS);
        }
        if (Double.isNaN(litersPerInhabitantPerDay)
                || litersPerInhabitantPerDay < MIN_LITERS_PER_INHABITANT_PER_DAY
                || litersPerInhabitantPerDay > MAX_LITERS_PER_INHABITANT_PER_DAY) {
            throw new IllegalArgumentException(ERROR_RATE);
        }
        this.radiusMeters = radiusMeters;
        this.cellSubdivisions = cellSubdivisions;
        this.litersPerInhabitantPerDay = litersPerInhabitantPerDay;
    }

    /**
     * Creates the parameters with whole cells and the default generation rate.
     *
     * @param radiusMeters radius in metres
     */
    public DemandPredictionParameters(double radiusMeters) {
        this(radiusMeters, DEFAULT_CELL_SUBDIVISIONS, DEFAULT_LITERS_PER_INHABITANT_PER_DAY);
    }

    /**
     * Returns the radius in metres.
     *
     * @return radius in metres
     */
    public double getRadiusMeters() {
        return this.radiusMeters;
    }

    /**
     * Returns the number of samples per side of a cell.
     *
     * @return cell subdivisions
     */
    public int getCellSubdivisions() {
        return this.cellSubdivisions;
    }

    /**
     * Returns the generation rate.
     *
     * @return litres per inhabitant and day
     */
    public double getLitersPerInhabitantPerDay() {
        return this.litersPerInhabitantPerDay;
    }

    /**
     * Compares the parameters with another object.
     *
     * @param otherObject object to compare
     * @return true if both describe the same prediction
     */
    @Override
    public boolean equals(Object otherObject) {
        if (this == otherObject) {
            return true;
        }
        if (otherObject == null || this.getClass() != otherObject.getClass()) {
            return false;
        }
        DemandPredictionParameters other = (DemandPredictionParameters) otherObject;
        return Double.compare(this.radiusMeters, other.radiusMeters) == ZERO
                && this.cellSubdivisions == other.cellSubdivisions
                && Double.compare(this.litersPerInhabitantPerDay, other.litersPerInhabitantPerDay) == ZERO;
    }

    /**
     * Returns the hash code of the parameters.
     *
     * @return hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.radiusMeters, this.cellSubdivisions, this.litersPerInhabitantPerDay);
    }

    /**
     * Returns a readable representation.
     *
     * @return text
     */
    @Override
    public String toString() {
        return String.format(
                "DemandPredictionParameters={radiusMeters=%s, cellSubdivisions=%s, litersPerInhabitantPerDay=%s}",
                this.radiusMeters, this.cellSubdivisions, this.litersPerInhabitantPerDay);
    }
}
