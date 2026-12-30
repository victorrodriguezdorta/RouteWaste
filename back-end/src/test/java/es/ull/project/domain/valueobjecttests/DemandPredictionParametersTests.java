package es.ull.project.domain.valueobjecttests;

import es.ull.project.domain.valueobject.demand.DemandPredictionParameters;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class DemandPredictionParametersTests {

    private static final double RADIUS = 300.0;
    private static final double OTHER_RADIUS = 500.0;
    private static final int SUBDIVISIONS = 4;
    private static final double RATE = 6.5;
    private static final double OTHER_RATE = 8.0;
    private static final double DEFAULT_RATE = 7.2;
    private static final double TOO_SMALL_RADIUS = 0.5;
    private static final double TOO_LARGE_RADIUS = 10_001.0;
    private static final int TOO_MANY_SUBDIVISIONS = 11;
    private static final double NEGATIVE_RATE = -0.1;
    private static final double TOO_LARGE_RATE = 1_000.5;
    private static final String RADIUS_TEXT = "radiusMeters=300.0";

    /**
     * Should keep the radius, the subdivisions and the generation rate.
     */
    @Test
    void constructorKeepsTheValues() {
        DemandPredictionParameters parameters = new DemandPredictionParameters(RADIUS, SUBDIVISIONS, RATE);
        assertEquals(RADIUS, parameters.getRadiusMeters());
        assertEquals(SUBDIVISIONS, parameters.getCellSubdivisions());
        assertEquals(RATE, parameters.getLitersPerInhabitantPerDay());
    }

    /**
     * Should use whole cells and the default rate (mixed waste, 7.2 L) with the radius-only constructor.
     */
    @Test
    void radiusOnlyConstructorUsesTheDefaults() {
        DemandPredictionParameters parameters = new DemandPredictionParameters(RADIUS);
        assertEquals(DemandPredictionParameters.DEFAULT_CELL_SUBDIVISIONS, parameters.getCellSubdivisions());
        assertEquals(DEFAULT_RATE, parameters.getLitersPerInhabitantPerDay());
        assertEquals(parameters, new DemandPredictionParameters(RADIUS,
                DemandPredictionParameters.DEFAULT_CELL_SUBDIVISIONS,
                DemandPredictionParameters.DEFAULT_LITERS_PER_INHABITANT_PER_DAY));
    }

    /**
     * Should accept the limits of every range.
     */
    @Test
    void constructorAcceptsTheLimits() {
        new DemandPredictionParameters(DemandPredictionParameters.MIN_RADIUS_METERS,
                DemandPredictionParameters.MIN_CELL_SUBDIVISIONS,
                DemandPredictionParameters.MIN_LITERS_PER_INHABITANT_PER_DAY);
        new DemandPredictionParameters(DemandPredictionParameters.MAX_RADIUS_METERS,
                DemandPredictionParameters.MAX_CELL_SUBDIVISIONS,
                DemandPredictionParameters.MAX_LITERS_PER_INHABITANT_PER_DAY);
    }

    /**
     * Should reject a radius out of range.
     */
    @Test
    void constructorRejectsInvalidRadius() {
        assertThrows(IllegalArgumentException.class, () -> new DemandPredictionParameters(TOO_SMALL_RADIUS));
        assertThrows(IllegalArgumentException.class, () -> new DemandPredictionParameters(TOO_LARGE_RADIUS));
        assertThrows(IllegalArgumentException.class, () -> new DemandPredictionParameters(Double.NaN));
    }

    /**
     * Should reject subdivisions out of range.
     */
    @Test
    void constructorRejectsInvalidSubdivisions() {
        assertThrows(IllegalArgumentException.class, () -> new DemandPredictionParameters(RADIUS, 0, RATE));
        assertThrows(IllegalArgumentException.class,
                () -> new DemandPredictionParameters(RADIUS, TOO_MANY_SUBDIVISIONS, RATE));
    }

    /**
     * Should reject a negative, too large or undefined rate.
     */
    @Test
    void constructorRejectsInvalidRates() {
        assertThrows(IllegalArgumentException.class,
                () -> new DemandPredictionParameters(RADIUS, SUBDIVISIONS, NEGATIVE_RATE));
        assertThrows(IllegalArgumentException.class,
                () -> new DemandPredictionParameters(RADIUS, SUBDIVISIONS, TOO_LARGE_RATE));
        assertThrows(IllegalArgumentException.class,
                () -> new DemandPredictionParameters(RADIUS, SUBDIVISIONS, Double.NaN));
    }

    /**
     * Should compare by value.
     */
    @Test
    void equalsAndHashCode() {
        DemandPredictionParameters parameters = new DemandPredictionParameters(RADIUS, SUBDIVISIONS, RATE);
        DemandPredictionParameters same = new DemandPredictionParameters(RADIUS, SUBDIVISIONS, RATE);
        assertEquals(parameters, same);
        assertEquals(parameters.hashCode(), same.hashCode());
        assertNotEquals(parameters, new DemandPredictionParameters(OTHER_RADIUS, SUBDIVISIONS, RATE));
        assertNotEquals(parameters, new DemandPredictionParameters(RADIUS, SUBDIVISIONS, OTHER_RATE));
        assertNotEquals(parameters, null);
    }

    /**
     * Should describe the parameters.
     */
    @Test
    void toStringContainsTheRadius() {
        assertTrue(new DemandPredictionParameters(RADIUS).toString().contains(RADIUS_TEXT));
    }
}
