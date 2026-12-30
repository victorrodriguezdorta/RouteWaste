package com.ull.worker;

import java.time.Duration;

/**
 * Thrown when the algorithm does not finish within the worker time limit
 * ({@link WorkerSettings#getSolveTimeout()}).
 */
public final class AlgorithmTimeoutException extends RuntimeException {

  private static final long serialVersionUID = 1L;
  private static final String MESSAGE_PREFIX = "the time limit of ";
  private static final String MESSAGE_SUFFIX = " seconds was exceeded";

  private final transient Duration timeout;

  /**
   * Creates the exception.
   *
   * @param timeout time limit that was exceeded
   */
  public AlgorithmTimeoutException(Duration timeout) {
    super(MESSAGE_PREFIX + timeout.toSeconds() + MESSAGE_SUFFIX);
    this.timeout = timeout;
  }

  /**
   * Returns the time limit that was exceeded.
   *
   * @return time limit
   */
  public Duration getTimeout() {
    return this.timeout;
  }
}
