package com.ull.worker;

import java.util.Objects;

/**
 * Snapshot of the health of a worker, served by {@link WorkerHealthServer}.
 *
 * <p>The worker is <em>ready</em> (it can take requests) when it is connected to RabbitMQ, its
 * consumer is registered on {@code algorithm.requests} and no timed-out execution is still
 * running. A worker that is busy solving is still ready: it has simply not acknowledged its
 * request yet.
 */
public final class WorkerHealth {

  private final boolean connected;
  private final boolean consuming;
  private final boolean solverResponsive;
  private final boolean busy;

  /**
   * Creates the snapshot.
   *
   * @param connected        the RabbitMQ connection is open
   * @param consuming        the consumer of {@code algorithm.requests} is registered
   * @param solverResponsive no timed-out execution ignored its interruption
   * @param busy             a request is being solved
   */
  public WorkerHealth(boolean connected, boolean consuming, boolean solverResponsive, boolean busy) {
    this.connected = connected;
    this.consuming = consuming;
    this.solverResponsive = solverResponsive;
    this.busy = busy;
  }

  /**
   * Tells whether the RabbitMQ connection is open.
   *
   * @return true when connected
   */
  public boolean isConnected() {
    return this.connected;
  }

  /**
   * Tells whether the consumer of {@code algorithm.requests} is registered.
   *
   * @return true when consuming
   */
  public boolean isConsuming() {
    return this.consuming;
  }

  /**
   * Tells whether every timed-out execution stopped when interrupted.
   *
   * @return true unless the worker must be restarted
   */
  public boolean isSolverResponsive() {
    return this.solverResponsive;
  }

  /**
   * Tells whether a request is being solved.
   *
   * @return true when busy
   */
  public boolean isBusy() {
    return this.busy;
  }

  /**
   * Tells whether the worker can take requests.
   *
   * @return true when connected, consuming and with a responsive solver
   */
  public boolean isReady() {
    return this.connected && this.consuming && this.solverResponsive;
  }

  @Override
  public boolean equals(Object otherObject) {
    if (this == otherObject) {
      return true;
    }
    if (!(otherObject instanceof WorkerHealth)) {
      return false;
    }
    WorkerHealth other = (WorkerHealth) otherObject;
    return this.connected == other.connected
        && this.consuming == other.consuming
        && this.solverResponsive == other.solverResponsive
        && this.busy == other.busy;
  }

  @Override
  public int hashCode() {
    return Objects.hash(this.connected, this.consuming, this.solverResponsive, this.busy);
  }

  @Override
  public String toString() {
    return "WorkerHealth{connected=" + this.connected + ", consuming=" + this.consuming
        + ", solverResponsive=" + this.solverResponsive + ", busy=" + this.busy + "}";
  }
}
