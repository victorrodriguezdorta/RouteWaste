package com.ull.domain.valueobject.algorithm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class MaxDailyDistanceKilometersTest {

  private static final double DELTA = 0.000001;
  private static final double KILOMETERS = 35.5;
  private static final double METERS = 35500.0;
  private static final double OTHER_KILOMETERS = 60.0;
  private static final double MAX_KILOMETERS = 1000.0;
  private static final double ABOVE_MAX_KILOMETERS = 1000.5;
  private static final double ZERO_KILOMETERS = 0.0;
  private static final double NEGATIVE_KILOMETERS = -5.0;
  private static final String TO_STRING_FRAGMENT = "35.5";

  /**
   * Verifies that the limit is exposed in kilometres and metres.
   */
  @Test
  void shouldExposeTheLimitInKilometresAndMetres() {
    MaxDailyDistanceKilometers limit = new MaxDailyDistanceKilometers(KILOMETERS);
    assertEquals(KILOMETERS, limit.getKilometers(), DELTA);
    assertEquals(METERS, limit.getMeters(), DELTA);
    assertEquals(MAX_KILOMETERS, new MaxDailyDistanceKilometers(MAX_KILOMETERS).getKilometers(), DELTA);
  }

  /**
   * Verifies that zero, negative, too large and non-finite limits are rejected.
   */
  @Test
  void shouldRejectInvalidLimits() {
    assertThrows(IllegalArgumentException.class, () -> new MaxDailyDistanceKilometers(ZERO_KILOMETERS));
    assertThrows(IllegalArgumentException.class, () -> new MaxDailyDistanceKilometers(NEGATIVE_KILOMETERS));
    assertThrows(IllegalArgumentException.class, () -> new MaxDailyDistanceKilometers(ABOVE_MAX_KILOMETERS));
    assertThrows(IllegalArgumentException.class, () -> new MaxDailyDistanceKilometers(Double.NaN));
    assertThrows(IllegalArgumentException.class,
        () -> new MaxDailyDistanceKilometers(Double.POSITIVE_INFINITY));
  }

  /**
   * Verifies equality, hash code and text representation.
   */
  @Test
  void shouldCompareByValue() {
    MaxDailyDistanceKilometers limit = new MaxDailyDistanceKilometers(KILOMETERS);
    MaxDailyDistanceKilometers same = new MaxDailyDistanceKilometers(KILOMETERS);
    assertEquals(limit, same);
    assertEquals(limit.hashCode(), same.hashCode());
    assertNotEquals(limit, new MaxDailyDistanceKilometers(OTHER_KILOMETERS));
    assertTrue(limit.toString().contains(TO_STRING_FRAGMENT));
  }
}
