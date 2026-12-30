package com.ull.worker;

import com.ull.AlgorithmPipeline;
import io.opentelemetry.api.GlobalOpenTelemetry;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Entry point of the long-lived algorithm worker.
 *
 * <p>Run with {@code java -cp app.jar com.ull.worker.WorkerMain} (the Docker Compose service
 * {@code algorithm-worker} does it). Connection settings come from environment variables, see
 * {@link WorkerSettings}. The process keeps running until it receives SIGTERM, which lets the
 * request in progress finish before closing the connection.
 *
 * <p>Wiring: the algorithm runs inside a {@link TimeLimitedSolver}; {@link WorkerTelemetry}
 * records spans and metrics (no-op without the OpenTelemetry Java agent); {@link
 * WorkerHealthServer} serves {@code /health/live} and {@code /health/ready}. If a timed-out
 * execution cannot be stopped, the process exits with {@value #EXIT_RESTART_REQUIRED} and Docker
 * restarts it.
 */
public final class WorkerMain {

  private static final Logger logger = LoggerFactory.getLogger(WorkerMain.class);
  private static final int EXIT_FAILURE = 1;
  private static final int EXIT_RESTART_REQUIRED = 3;
  private static final Duration SOLVER_STOP_GRACE_PERIOD = Duration.ofSeconds(5);
  private static final String SHUTDOWN_THREAD_NAME = "algorithm-worker-shutdown";
  private static final String RESTART_THREAD_NAME = "algorithm-worker-restart";
  private static final String UTILITY_CLASS_INSTANTIATION =
      "This is a utility class and cannot be instantiated.";

  /**
   * Prevents instantiation of the entry point.
   */
  private WorkerMain() {
    throw new UnsupportedOperationException(UTILITY_CLASS_INSTANTIATION);
  }

  /**
   * Starts the worker.
   *
   * @param args ignored
   */
  public static void main(String[] args) {
    WorkerSettings settings = WorkerSettings.fromEnvironment(System.getenv());
    TimeLimitedSolver solver = new TimeLimitedSolver(
        AlgorithmPipeline::solve, settings.getSolveTimeout(), SOLVER_STOP_GRACE_PERIOD);
    WorkerTelemetry telemetry = new WorkerTelemetry(GlobalOpenTelemetry.get(), settings.getWorkerName());
    AlgorithmRequestHandler handler = new AlgorithmRequestHandler(
        solver, Instant::now, settings.getWorkerName(), telemetry);
    AlgorithmWorker worker = new AlgorithmWorker(
        settings, handler, solver::hasAbandonedExecution, WorkerMain::exitForRestart);
    WorkerHealthServer healthServer = settings.isHealthEnabled()
        ? new WorkerHealthServer(settings.getHealthPort(), worker::health, settings.getWorkerName())
        : null;
    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
      worker.close();
      if (healthServer != null) {
        healthServer.close();
      }
    }, SHUTDOWN_THREAD_NAME));
    try {
      if (healthServer != null) {
        healthServer.start();
        logger.info("Health endpoints on port {}: {} and {}", healthServer.getPort(),
            WorkerHealthServer.LIVENESS_PATH, WorkerHealthServer.READINESS_PATH);
      }
      logger.info("Algorithm solve timeout: {} s", settings.getSolveTimeout().toSeconds());
      worker.start();
    } catch (Exception exception) {
      logger.error("The algorithm worker could not start", exception);
      if (exception instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
      System.exit(EXIT_FAILURE);
    }
  }

  /**
   * Exits the process from another thread, so that the request handler can return and the
   * shutdown hook can close the connection; Docker then starts a fresh worker.
   */
  private static void exitForRestart() {
    new Thread(() -> System.exit(EXIT_RESTART_REQUIRED), RESTART_THREAD_NAME).start();
  }
}
