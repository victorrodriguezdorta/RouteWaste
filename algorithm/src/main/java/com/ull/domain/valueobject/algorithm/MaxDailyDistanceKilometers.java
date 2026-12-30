package com.ull.domain.valueobject.algorithm;

import java.util.Objects;

/**
 * Maximum distance, in kilometres, that a vehicle may drive in one day.
 *
 * <p>The limit includes the final return to the vehicle facility. Distances are measured as
 * straight lines between consecutive stops, the same way the algorithm measures every route leg.
 */
public final class MaxDailyDistanceKilometers {

  public static final String DISTANCE_NOT_VALID =
      "Maximum daily distance must be greater than 0 and at most 1000 kilometres";

  private static final double MIN_EXCLUSIVE_KILOMETERS = 0.0;
  private static final double MAX_KILOMETERS = 1000.0;
  private static final double METERS_PER_KILOMETER = 1000.0;

  private final double kilometers;

  /**
   * Creates a maximum daily distance.
   *
   * @param kilometers maximum distance per vehicle and day, in kilometres; must be within (0, 1000]
   */
  public MaxDailyDistanceKilometers(double kilometers) {
    if (!Double.isFinite(kilometers) || kilometers <= MIN_EXCLUSIVE_KILOMETERS || kilometers > MAX_KILOMETERS) {
      throw new IllegalArgumentException(DISTANCE_NOT_VALID);
    }
    this.kilometers = kilometers;
  }

  /**
   * Returns the limit in kilometres.
   *
   * @return maximum daily distance in kilometres
   */
  public double getKilometers() {
    return this.kilometers;
  }

  /**
   * Returns the limit in metres, the unit used by the route distances.
   *
   * @return maximum daily distance in metres
   */
  public double getMeters() {
    return this.kilometers * METERS_PER_KILOMETER;
  }

  /**
   * Checks equality based on the distance value.
   *
   * @param otherObject the object to compare with
   * @return {@code true} when both limits are equal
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
    return "MaxDailyDistanceKilometers{kilometers=" + this.kilometers + "}";
  }
}
