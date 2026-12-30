package com.ull.worker;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import org.json.JSONObject;

/**
 * Health endpoints of the worker, on the JDK HTTP server (no extra dependency).
 *
 * <ul>
 *   <li>{@value #LIVENESS_PATH}: 200 while the process answers. A liveness probe that fails
 *       means the process must be restarted.</li>
 *   <li>{@value #READINESS_PATH}: 200 when the worker can take requests ({@link
 *       WorkerHealth#isReady()}), 503 otherwise. The Docker Compose healthcheck uses it.</li>
 * </ul>
 *
 * <p>Both answer a JSON document with the status and the individual checks, for instance
 * {@code {"status":"UP","worker":"...","checks":{"rabbitmqConnection":"UP",
 * "requestConsumer":"UP","solver":"UP"},"busy":false}}.
 */
public final class WorkerHealthServer implements AutoCloseable {

  /** Liveness endpoint. */
  public static final String LIVENESS_PATH = "/health/live";
  /** Readiness endpoint. */
  public static final String READINESS_PATH = "/health/ready";
  /** Status of a passing check. */
  public static final String STATUS_UP = "UP";
  /** Status of a failing check. */
  public static final String STATUS_DOWN = "DOWN";

  static final String FIELD_STATUS = "status";
  static final String FIELD_WORKER = "worker";
  static final String FIELD_CHECKS = "checks";
  static final String FIELD_BUSY = "busy";
  static final String CHECK_CONNECTION = "rabbitmqConnection";
  static final String CHECK_CONSUMER = "requestConsumer";
  static final String CHECK_SOLVER = "solver";

  private static final int HTTP_OK = 200;
  private static final int HTTP_SERVICE_UNAVAILABLE = 503;
  private static final int HTTP_METHOD_NOT_ALLOWED = 405;
  private static final int NO_RESPONSE_BODY = -1;
  private static final int DEFAULT_BACKLOG = 0;
  private static final int STOP_DELAY_SECONDS = 0;
  private static final String METHOD_GET = "GET";
  private static final String HEADER_CONTENT_TYPE = "Content-Type";
  private static final String CONTENT_TYPE_JSON = "application/json";
  private static final String HEALTH_THREAD_NAME = "algorithm-worker-health";
  private static final String ERROR_HEALTH_NOT_DEFINED = "The worker health supplier is not defined";
  private static final String ERROR_WORKER_NAME_NOT_DEFINED = "The worker name is not defined";

  private final int requestedPort;
  private final Supplier<WorkerHealth> health;
  private final String workerName;
  private HttpServer server;
  private ExecutorService executor;

  /**
   * Creates the server (call {@link #start()} to listen).
   *
   * @param port       port to listen on (0 picks a free one, useful in tests)
   * @param health     current health of the worker
   * @param workerName name of the worker, included in the answers
   */
  public WorkerHealthServer(int port, Supplier<WorkerHealth> health, String workerName) {
    if (health == null) {
      throw new IllegalArgumentException(ERROR_HEALTH_NOT_DEFINED);
    }
    if (workerName == null || workerName.isBlank()) {
      throw new IllegalArgumentException(ERROR_WORKER_NAME_NOT_DEFINED);
    }
    this.requestedPort = port;
    this.health = health;
    this.workerName = workerName.trim();
  }

  /**
   * Starts listening.
   *
   * @throws IOException when the port cannot be bound
   */
  public void start() throws IOException {
    this.server = HttpServer.create(new InetSocketAddress(this.requestedPort), DEFAULT_BACKLOG);
    this.executor = Executors.newSingleThreadExecutor(runnable -> {
      Thread thread = new Thread(runnable, HEALTH_THREAD_NAME);
      thread.setDaemon(true);
      return thread;
    });
    this.server.setExecutor(this.executor);
    this.server.createContext(LIVENESS_PATH, exchange -> this.answer(exchange, false));
    this.server.createContext(READINESS_PATH, exchange -> this.answer(exchange, true));
    this.server.start();
  }

  /**
   * Returns the port the server listens on.
   *
   * @return bound port
   */
  public int getPort() {
    return this.server != null ? this.server.getAddress().getPort() : this.requestedPort;
  }

  /**
   * Answers a liveness or readiness request.
   *
   * @param exchange  HTTP exchange
   * @param readiness true for readiness (503 when not ready), false for liveness
   * @throws IOException when the answer cannot be written
   */
  private void answer(HttpExchange exchange, boolean readiness) throws IOException {
    try {
      if (!METHOD_GET.equalsIgnoreCase(exchange.getRequestMethod())) {
        exchange.sendResponseHeaders(HTTP_METHOD_NOT_ALLOWED, NO_RESPONSE_BODY);
        return;
      }
      WorkerHealth current = this.health.get();
      boolean up = !readiness || current.isReady();
      byte[] body = this.document(current, up).toString().getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set(HEADER_CONTENT_TYPE, CONTENT_TYPE_JSON);
      exchange.sendResponseHeaders(up ? HTTP_OK : HTTP_SERVICE_UNAVAILABLE, body.length);
      try (OutputStream output = exchange.getResponseBody()) {
        output.write(body);
      }
    } finally {
      exchange.close();
    }
  }

  /**
   * Builds the JSON answer.
   *
   * @param current health snapshot
   * @param up      overall status
   * @return JSON document
   */
  JSONObject document(WorkerHealth current, boolean up) {
    JSONObject checks = new JSONObject()
        .put(CHECK_CONNECTION, status(current.isConnected()))
        .put(CHECK_CONSUMER, status(current.isConsuming()))
        .put(CHECK_SOLVER, status(current.isSolverResponsive()));
    return new JSONObject()
        .put(FIELD_STATUS, status(up))
        .put(FIELD_WORKER, this.workerName)
        .put(FIELD_CHECKS, checks)
        .put(FIELD_BUSY, current.isBusy());
  }

  /**
   * Converts a check into its status text.
   *
   * @param passing check result
   * @return {@value #STATUS_UP} or {@value #STATUS_DOWN}
   */
  private static String status(boolean passing) {
    return passing ? STATUS_UP : STATUS_DOWN;
  }

  /**
   * Stops listening.
   */
  @Override
  public void close() {
    if (this.server != null) {
      this.server.stop(STOP_DELAY_SECONDS);
    }
    if (this.executor != null) {
      this.executor.shutdownNow();
    }
  }
}
