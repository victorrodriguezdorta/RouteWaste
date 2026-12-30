package com.ull.worker;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * Settings of the algorithm worker, read from environment variables.
 *
 * <table>
 *   <caption>Environment variables</caption>
 *   <tr><th>Variable</th><th>Default</th></tr>
 *   <tr><td>RABBITMQ_HOST</td><td>localhost</td></tr>
 *   <tr><td>RABBITMQ_PORT</td><td>5672</td></tr>
 *   <tr><td>RABBITMQ_USERNAME</td><td>routewaste</td></tr>
 *   <tr><td>RABBITMQ_PASSWORD</td><td>routewaste</td></tr>
 *   <tr><td>RABBITMQ_VIRTUAL_HOST</td><td>/</td></tr>
 *   <tr><td>ALGORITHM_WORKER_PREFETCH</td><td>1 (requests solved at a time)</td></tr>
 *   <tr><td>ALGORITHM_WORKER_HEALTH_PORT</td><td>8090 (0 disables the health endpoints)</td></tr>
 *   <tr><td>ALGORITHM_WORKER_SOLVE_TIMEOUT_SECONDS</td><td>600 (below the 15-minute back-end
 *       watchdog)</td></tr>
 *   <tr><td>HOSTNAME</td><td>algorithm-worker (container id in Docker)</td></tr>
 * </table>
 */
public final class WorkerSettings {

  static final String ENV_HOST = "RABBITMQ_HOST";
  static final String ENV_PORT = "RABBITMQ_PORT";
  static final String ENV_USERNAME = "RABBITMQ_USERNAME";
  static final String ENV_PASSWORD = "RABBITMQ_PASSWORD";
  static final String ENV_VIRTUAL_HOST = "RABBITMQ_VIRTUAL_HOST";
  static final String ENV_PREFETCH = "ALGORITHM_WORKER_PREFETCH";
  static final String ENV_HEALTH_PORT = "ALGORITHM_WORKER_HEALTH_PORT";
  static final String ENV_SOLVE_TIMEOUT_SECONDS = "ALGORITHM_WORKER_SOLVE_TIMEOUT_SECONDS";
  static final String ENV_WORKER_NAME = "HOSTNAME";

  static final String DEFAULT_HOST = "localhost";
  static final int DEFAULT_PORT = 5672;
  static final String DEFAULT_USERNAME = "routewaste";
  static final String DEFAULT_PASSWORD = "routewaste";
  static final String DEFAULT_VIRTUAL_HOST = "/";
  static final int DEFAULT_PREFETCH = 1;
  static final int DEFAULT_HEALTH_PORT = 8090;
  static final int DEFAULT_SOLVE_TIMEOUT_SECONDS = 600;
  static final int HEALTH_DISABLED_PORT = 0;
  static final String DEFAULT_WORKER_NAME = "algorithm-worker";

  private static final int MIN_PORT = 1;
  private static final int MAX_PORT = 65535;
  private static final int MIN_PREFETCH = 1;
  private static final int MIN_SOLVE_TIMEOUT_SECONDS = 1;
  private static final String ERROR_ENVIRONMENT_NOT_DEFINED = "The environment is not defined";
  private static final String ERROR_INVALID_NUMBER = "Invalid numeric value for ";
  private static final String ERROR_INVALID_PORT = "RabbitMQ port must be between 1 and 65535";
  private static final String ERROR_INVALID_PREFETCH = "Worker prefetch must be at least 1";
  private static final String ERROR_INVALID_HEALTH_PORT =
      "Worker health port must be between 0 (disabled) and 65535";
  private static final String ERROR_INVALID_SOLVE_TIMEOUT = "Worker solve timeout must be at least 1 second";

  private final String host;
  private final int port;
  private final String username;
  private final String password;
  private final String virtualHost;
  private final int prefetch;
  private final String workerName;
  private final int healthPort;
  private final Duration solveTimeout;

  /**
   * Creates the settings.
   *
   * @param host        RabbitMQ host
   * @param port        RabbitMQ AMQP port
   * @param username    RabbitMQ user
   * @param password    RabbitMQ password
   * @param virtualHost RabbitMQ virtual host
   * @param prefetch    requests delivered to this worker before it acknowledges them
   * @param workerName  name of this worker
   * @param healthPort  port of the health endpoints ({@value #HEALTH_DISABLED_PORT} disables them)
   * @param solveTimeoutSeconds maximum solving time of one request, in seconds
   */
  WorkerSettings(
      String host, int port, String username, String password, String virtualHost, int prefetch,
      String workerName, int healthPort, int solveTimeoutSeconds) {
    if (port < MIN_PORT || port > MAX_PORT) {
      throw new IllegalArgumentException(ERROR_INVALID_PORT);
    }
    if (prefetch < MIN_PREFETCH) {
      throw new IllegalArgumentException(ERROR_INVALID_PREFETCH);
    }
    if (healthPort < HEALTH_DISABLED_PORT || healthPort > MAX_PORT) {
      throw new IllegalArgumentException(ERROR_INVALID_HEALTH_PORT);
    }
    if (solveTimeoutSeconds < MIN_SOLVE_TIMEOUT_SECONDS) {
      throw new IllegalArgumentException(ERROR_INVALID_SOLVE_TIMEOUT);
    }
    this.host = host;
    this.port = port;
    this.username = username;
    this.password = password;
    this.virtualHost = virtualHost;
    this.prefetch = prefetch;
    this.workerName = workerName;
    this.healthPort = healthPort;
    this.solveTimeout = Duration.ofSeconds(solveTimeoutSeconds);
  }

  /**
   * Reads the settings from environment variables, using the defaults for missing ones.
   *
   * @param environment environment variables (normally {@link System#getenv()})
   * @return settings
   */
  public static WorkerSettings fromEnvironment(Map<String, String> environment) {
    if (environment == null) {
      throw new IllegalArgumentException(ERROR_ENVIRONMENT_NOT_DEFINED);
    }
    return new WorkerSettings(
        text(environment, ENV_HOST, DEFAULT_HOST),
        number(environment, ENV_PORT, DEFAULT_PORT),
        text(environment, ENV_USERNAME, DEFAULT_USERNAME),
        text(environment, ENV_PASSWORD, DEFAULT_PASSWORD),
        text(environment, ENV_VIRTUAL_HOST, DEFAULT_VIRTUAL_HOST),
        number(environment, ENV_PREFETCH, DEFAULT_PREFETCH),
        text(environment, ENV_WORKER_NAME, DEFAULT_WORKER_NAME),
        number(environment, ENV_HEALTH_PORT, DEFAULT_HEALTH_PORT),
        number(environment, ENV_SOLVE_TIMEOUT_SECONDS, DEFAULT_SOLVE_TIMEOUT_SECONDS));
  }

  private static String text(Map<String, String> environment, String name, String defaultValue) {
    String value = environment.get(name);
    return value == null || value.isBlank() ? defaultValue : value.trim();
  }

  private static int number(Map<String, String> environment, String name, int defaultValue) {
    String value = environment.get(name);
    if (value == null || value.isBlank()) {
      return defaultValue;
    }
    try {
      return Integer.parseInt(value.trim());
    } catch (NumberFormatException exception) {
      throw new IllegalArgumentException(ERROR_INVALID_NUMBER + name, exception);
    }
  }

  /**
   * Returns the RabbitMQ host.
   *
   * @return host
   */
  public String getHost() {
    return this.host;
  }

  /**
   * Returns the RabbitMQ AMQP port.
   *
   * @return port
   */
  public int getPort() {
    return this.port;
  }

  /**
   * Returns the RabbitMQ user.
   *
   * @return user
   */
  public String getUsername() {
    return this.username;
  }

  /**
   * Returns the RabbitMQ password.
   *
   * @return password
   */
  public String getPassword() {
    return this.password;
  }

  /**
   * Returns the RabbitMQ virtual host.
   *
   * @return virtual host
   */
  public String getVirtualHost() {
    return this.virtualHost;
  }

  /**
   * Returns how many requests this worker takes at a time.
   *
   * @return prefetch count
   */
  public int getPrefetch() {
    return this.prefetch;
  }

  /**
   * Returns the name of this worker.
   *
   * @return worker name
   */
  public String getWorkerName() {
    return this.workerName;
  }

  /**
   * Returns the port of the health endpoints.
   *
   * @return port, or {@value #HEALTH_DISABLED_PORT} when they are disabled
   */
  public int getHealthPort() {
    return this.healthPort;
  }

  /**
   * Tells whether the health endpoints are enabled.
   *
   * @return true unless the health port is {@value #HEALTH_DISABLED_PORT}
   */
  public boolean isHealthEnabled() {
    return this.healthPort != HEALTH_DISABLED_PORT;
  }

  /**
   * Returns the maximum solving time of one request.
   *
   * @return solve timeout
   */
  public Duration getSolveTimeout() {
    return this.solveTimeout;
  }

  @Override
  public boolean equals(Object otherObject) {
    if (this == otherObject) {
      return true;
    }
    if (!(otherObject instanceof WorkerSettings)) {
      return false;
    }
    WorkerSettings other = (WorkerSettings) otherObject;
    return this.port == other.port
        && this.prefetch == other.prefetch
        && this.healthPort == other.healthPort
        && Objects.equals(this.solveTimeout, other.solveTimeout)
        && Objects.equals(this.host, other.host)
        && Objects.equals(this.username, other.username)
        && Objects.equals(this.password, other.password)
        && Objects.equals(this.virtualHost, other.virtualHost)
        && Objects.equals(this.workerName, other.workerName);
  }

  @Override
  public int hashCode() {
    return Objects.hash(this.host, this.port, this.username, this.password, this.virtualHost,
        this.prefetch, this.workerName, this.healthPort, this.solveTimeout);
  }

  /**
   * Returns the settings without the password.
   *
   * @return text representation
   */
  @Override
  public String toString() {
    return "WorkerSettings{host=" + this.host + ", port=" + this.port + ", username=" + this.username
        + ", virtualHost=" + this.virtualHost + ", prefetch=" + this.prefetch
        + ", workerName=" + this.workerName + ", healthPort=" + this.healthPort
        + ", solveTimeout=" + this.solveTimeout + "}";
  }
}
