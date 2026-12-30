package com.ull.worker;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs the algorithm with a time limit.
 *
 * <p>Without a limit, a problem that never finishes would keep the worker busy forever: the
 * back-end watchdog fails the plan after 15 minutes, but the request would never be
 * acknowledged and, with one worker, the queue would stop. Each problem is solved on its own
 * daemon thread; when it exceeds the limit the thread is interrupted and an
 * {@link AlgorithmTimeoutException} is thrown, so the worker publishes {@code algorithm.failed}.
 *
 * <p>The algorithm is CPU-bound and may ignore the interruption. If the thread is still running
 * after {@code stopGracePeriod}, {@link #hasAbandonedExecution()} becomes true: the worker then
 * stops taking requests and exits once the failure is acknowledged, and Docker restarts it with
 * a clean JVM ({@code restart: unless-stopped}).
 */
public final class TimeLimitedSolver implements Function<String, JSONObject> {

  private static final Logger logger = LoggerFactory.getLogger(TimeLimitedSolver.class);
  private static final String SOLVER_THREAD_NAME = "algorithm-solver";
  private static final long NO_WAIT_MILLIS = 0L;
  private static final String ERROR_SOLVER_NOT_DEFINED = "The algorithm solver is not defined";
  private static final String ERROR_INVALID_TIMEOUT = "The solve timeout must be positive";
  private static final String ERROR_INVALID_GRACE_PERIOD = "The stop grace period must not be negative";
  private static final String ERROR_INTERRUPTED = "Interrupted while waiting for the algorithm";
  private static final String ERROR_UNEXPECTED_FAILURE = "The algorithm failed unexpectedly";

  private final Function<String, JSONObject> solver;
  private final Duration timeout;
  private final Duration stopGracePeriod;
  private final AtomicBoolean abandonedExecution = new AtomicBoolean(false);

  /**
   * Creates the solver.
   *
   * @param solver          function that solves a problem JSON (normally {@code AlgorithmPipeline::solve})
   * @param timeout         maximum solving time
   * @param stopGracePeriod time the interrupted thread is given to stop
   */
  public TimeLimitedSolver(
      Function<String, JSONObject> solver, Duration timeout, Duration stopGracePeriod) {
    if (solver == null) {
      throw new IllegalArgumentException(ERROR_SOLVER_NOT_DEFINED);
    }
    if (timeout == null || timeout.isZero() || timeout.isNegative()) {
      throw new IllegalArgumentException(ERROR_INVALID_TIMEOUT);
    }
    if (stopGracePeriod == null || stopGracePeriod.isNegative()) {
      throw new IllegalArgumentException(ERROR_INVALID_GRACE_PERIOD);
    }
    this.solver = solver;
    this.timeout = timeout;
    this.stopGracePeriod = stopGracePeriod;
  }

  /**
   * Solves a problem, waiting at most the configured timeout.
   *
   * @param problemJson problem JSON
   * @return solution JSON
   * @throws AlgorithmTimeoutException when the time limit is exceeded
   */
  @Override
  public JSONObject apply(String problemJson) {
    FutureTask<JSONObject> task = new FutureTask<>(() -> this.solver.apply(problemJson));
    Thread thread = new Thread(task, SOLVER_THREAD_NAME);
    thread.setDaemon(true);
    thread.start();
    try {
      return task.get(this.timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException exception) {
      task.cancel(true);
      this.waitForStop(thread);
      throw new AlgorithmTimeoutException(this.timeout);
    } catch (ExecutionException exception) {
      throw rethrow(exception.getCause());
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      task.cancel(true);
      throw new IllegalStateException(ERROR_INTERRUPTED, exception);
    }
  }

  /**
   * Tells whether a timed-out execution is still running, so the worker must be restarted.
   *
   * @return true when a solver thread ignored the interruption
   */
  public boolean hasAbandonedExecution() {
    return this.abandonedExecution.get();
  }

  /**
   * Returns the maximum solving time.
   *
   * @return timeout
   */
  public Duration getTimeout() {
    return this.timeout;
  }

  /**
   * Gives the interrupted thread the grace period to stop and records it if it does not.
   *
   * @param thread solver thread
   */
  private void waitForStop(Thread thread) {
    long graceMillis = this.stopGracePeriod.toMillis();
    try {
      // join(0) would wait forever: with no grace period only check whether the thread stopped.
      if (graceMillis > NO_WAIT_MILLIS) {
        thread.join(graceMillis);
      }
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
    }
    if (thread.isAlive()) {
      this.abandonedExecution.set(true);
      logger.error("The algorithm ignored the interruption after exceeding {} s; the worker will restart",
          this.timeout.toSeconds());
    }
  }

  /**
   * Returns the failure of the solver thread so that it can be thrown as is.
   *
   * @param cause failure of the solver thread
   * @return unchecked exception to throw
   */
  private static RuntimeException rethrow(Throwable cause) {
    if (cause instanceof RuntimeException runtimeException) {
      return runtimeException;
    }
    if (cause instanceof Error error) {
      throw error;
    }
    return new IllegalStateException(ERROR_UNEXPECTED_FAILURE, cause);
  }
}
