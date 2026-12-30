package es.ull.project.domain.valueobjecttests;

import es.ull.project.domain.valueobject.algorithm.MaxDailyDistanceKilometers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

class MaxDailyDistanceKilometersTests {

    private static final String DISTANCE_NOT_VALID_MESSAGE =
            "Maximum daily distance must be greater than 0 and at most 1000 kilometres";
    private static final double KILOMETERS = 19.0;
    private static final double OTHER_KILOMETERS = 30.0;
    private static final double MAX_KILOMETERS = 1000.0;
    private static final double ABOVE_MAX_KILOMETERS = 1000.1;
    private static final double ZERO_KILOMETERS = 0.0;
    private static final double NEGATIVE_KILOMETERS = -1.0;

    /**
     * Verifies that a valid maximum daily distance is stored correctly.
     */
    @Test
    void givenValidDistanceWhenInstantiatingThenSuccess() {
        assertThat(new MaxDailyDistanceKilometers(KILOMETERS).getValue()).isEqualTo(KILOMETERS);
        assertThat(new MaxDailyDistanceKilometers(MAX_KILOMETERS).getValue()).isEqualTo(MAX_KILOMETERS);
    }

    /**
     * Verifies that zero, negative, too large and non-finite distances are rejected.
     */
    @Test
    void givenInvalidDistanceWhenInstantiatingThenThrowsException() {
        for (double invalid : new double[] {ZERO_KILOMETERS, NEGATIVE_KILOMETERS, ABOVE_MAX_KILOMETERS,
                Double.NaN, Double.POSITIVE_INFINITY}) {
            Exception exception = assertThrows(IllegalArgumentException.class,
                    () -> new MaxDailyDistanceKilometers(invalid));
            assertThat(exception.getMessage()).isEqualTo(DISTANCE_NOT_VALID_MESSAGE);
        }
    }

    /**
     * Verifies that distances with equal values are equal and share the same hash code.
     */
    @Test
    void givenEqualDistanceWhenEqualsThenTrue() {
        MaxDailyDistanceKilometers first = new MaxDailyDistanceKilometers(KILOMETERS);
        MaxDailyDistanceKilometers second = new MaxDailyDistanceKilometers(KILOMETERS);
        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
        assertThat(first.toString()).contains(String.valueOf(KILOMETERS));
    }

    /**
     * Verifies that distances with different values are not equal.
     */
    @Test
    void givenDifferentDistanceWhenEqualsThenFalse() {
        assertThat(new MaxDailyDistanceKilometers(KILOMETERS))
                .isNotEqualTo(new MaxDailyDistanceKilometers(OTHER_KILOMETERS));
    }
}
