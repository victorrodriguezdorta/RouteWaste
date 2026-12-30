package com.ull.worker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class TimeLimitedSolverTest {

  private static final String PROBLEM = "{}";
  private static final String FIELD = "solved";
  private static final String FAILURE = "boom";
  private static final Duration LONG_TIMEOUT = Duration.ofSeconds(5);
  private static final Duration SHORT_TIMEOUT = Duration.ofMillis(100);
  private static final Duration GRACE_PERIOD = Duration.ofMillis(200);
  private static final Duration NO_GRACE_PERIOD = Duration.ZERO;
  private static final long BLOCK_SECONDS = 30L;

  @Test
  void returnsTheSolutionWithinTheTimeLimit() {
    TimeLimitedSolver solver = new TimeLimitedSolver(
        json -> new JSONObject().put(FIELD, true), LONG_TIMEOUT, GRACE_PERIOD);

    JSONObject solution = solver.apply(PROBLEM);

    assertTrue(solution.getBoolean(FIELD));
    assertFalse(solver.hasAbandonedExecution());
  }

  @Test
  void rethrowsTheFailureOfTheAlgorithm() {
    IllegalStateException failure = new IllegalStateException(FAILURE);
    TimeLimitedSolver solver = new TimeLimitedSolver(json -> {
      throw failure;
    }, LONG_TIMEOUT, GRACE_PERIOD);

    IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> solver.apply(PROBLEM));

    assertSame(failure, thrown);
  }

  @Test
  void interruptsAnAlgorithmThatExceedsTheTimeLimit() {
    TimeLimitedSolver solver = new TimeLimitedSolver(json -> {
      try {
        new CountDownLatch(1).await(BLOCK_SECONDS, TimeUnit.SECONDS);
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
      }
      return new JSONObject();
    }, SHORT_TIMEOUT, GRACE_PERIOD);

    AlgorithmTimeoutException thrown = assertThrows(AlgorithmTimeoutException.class, () -> solver.apply(PROBLEM));

    assertEquals(SHORT_TIMEOUT, thrown.getTimeout());
    assertFalse(solver.hasAbandonedExecution());
  }

  @Test
  void flagsAnAlgorithmThatIgnoresTheInterruption() {
    CountDownLatch release = new CountDownLatch(1);
    TimeLimitedSolver solver = new TimeLimitedSolver(json -> {
      boolean released = false;
      while (!released) {
        try {
          released = release.await(BLOCK_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
          // Simulates a CPU-bound algorithm that does not check the interruption flag.
        }
      }
      return new JSONObject();
    }, SHORT_TIMEOUT, NO_GRACE_PERIOD);

    assertThrows(AlgorithmTimeoutException.class, () -> solver.apply(PROBLEM));

    assertTrue(solver.hasAbandonedExecution());
    release.countDown();
  }

  @Test
  void rejectsInvalidSettings() {
    assertThrows(IllegalArgumentException.class, () -> new TimeLimitedSolver(null, LONG_TIMEOUT, GRACE_PERIOD));
    assertThrows(IllegalArgumentException.class,
        () -> new TimeLimitedSolver(json -> new JSONObject(), Duration.ZERO, GRACE_PERIOD));
    assertThrows(IllegalArgumentException.class,
        () -> new TimeLimitedSolver(json -> new JSONObject(), LONG_TIMEOUT, Duration.ofSeconds(-1)));
  }
}
