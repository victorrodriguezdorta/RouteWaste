package com.ull.worker;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.BuiltinExchangeType;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.Delivery;
import java.io.IOException;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

/**
 * Long-lived RabbitMQ consumer that solves algorithm requests.
 *
 * <p>Unlike the command-line runner (one container and one JVM per execution), the worker starts
 * once and keeps its JVM warm. It takes {@link WorkerSettings#getPrefetch()} requests at a time,
 * so the number of problems solved in parallel is bounded by the number of workers instead of by
 * the number of user requests.
 *
 * <p>Delivery guarantees: a request is acknowledged only after its result has been confirmed by
 * the broker (publisher confirms). If the worker dies first, RabbitMQ delivers the request again;
 * after {@link AlgorithmQueueTopology#REQUEST_DELIVERY_LIMIT} deliveries it is dead-lettered and
 * the back-end marks the plan as failed.
 *
 * <p>Health: {@link #health()} reports whether the worker can take requests (served by
 * {@link WorkerHealthServer}). When a timed-out execution ignores its interruption
 * ({@code restartRequired}), the worker stops consuming, acknowledges the failed request and
 * asks to be restarted, so that a fresh JVM takes the next request.
 *
 * <p>Logs: while a request is handled, the mapped diagnostic context holds
 * {@value #MDC_PLAN_ID} and {@value #MDC_WORKER}, so every log line of that request (text or
 * JSON, see {@code logback.xml}) can be found by plan.
 */
public final class AlgorithmWorker implements AutoCloseable {

  /** MDC key with the plan of the request being handled. */
  public static final String MDC_PLAN_ID = "planId";
  /** MDC key with the name of this worker. */
  public static final String MDC_WORKER = "worker";

  private static final Logger logger = LoggerFactory.getLogger(AlgorithmWorker.class);
  private static final int PERSISTENT_DELIVERY_MODE = 2;
  private static final long CONFIRM_TIMEOUT_MILLIS = 30_000L;
  private static final int CONNECT_MAX_ATTEMPTS = 60;
  private static final long CONNECT_RETRY_DELAY_MILLIS = 2_000L;
  private static final int CLOSE_TIMEOUT_MILLIS = 10_000;
  private static final int FIRST_ATTEMPT = 1;
  private static final boolean DURABLE = true;
  private static final boolean NOT_EXCLUSIVE = false;
  private static final boolean NOT_AUTO_DELETE = false;
  private static final boolean MANUAL_ACK = false;
  private static final boolean SINGLE_MESSAGE = false;
  private static final String CONNECTION_NAME_PREFIX = "algorithm-worker@";
  private static final String ERROR_CONFIRM = "The broker did not confirm the result";
  private static final String ERROR_CONNECT = "Could not connect to RabbitMQ after attempts: ";
  private static final String ERROR_SETTINGS_NOT_DEFINED = "The worker settings are not defined";
  private static final String ERROR_HANDLER_NOT_DEFINED = "The request handler is not defined";
  private static final String ERROR_RESTART_CHECK_NOT_DEFINED = "The restart check is not defined";
  private static final String ERROR_RESTART_ACTION_NOT_DEFINED = "The restart action is not defined";

  private final WorkerSettings settings;
  private final AlgorithmRequestHandler handler;
  private final BooleanSupplier restartRequired;
  private final Runnable restart;
  private final Object processingLock = new Object();
  private volatile Connection connection;
  private volatile Channel consumeChannel;
  private volatile Channel publishChannel;
  private volatile String consumerTag;
  private volatile boolean consumerCancelled;
  private volatile boolean busy;

  /**
   * Creates a worker that never asks to be restarted.
   *
   * @param settings connection settings
   * @param handler  handler that solves each request
   */
  public AlgorithmWorker(WorkerSettings settings, AlgorithmRequestHandler handler) {
    this(settings, handler, () -> false, () -> { });
  }

  /**
   * Creates the worker.
   *
   * @param settings        connection settings
   * @param handler         handler that solves each request
   * @param restartRequired tells whether a timed-out execution is still running
   *                        (normally {@link TimeLimitedSolver#hasAbandonedExecution()})
   * @param restart         restarts the process (the entry point exits so that Docker restarts it)
   */
  public AlgorithmWorker(
      WorkerSettings settings, AlgorithmRequestHandler handler, BooleanSupplier restartRequired,
      Runnable restart) {
    if (settings == null) {
      throw new IllegalArgumentException(ERROR_SETTINGS_NOT_DEFINED);
    }
    if (handler == null) {
      throw new IllegalArgumentException(ERROR_HANDLER_NOT_DEFINED);
    }
    if (restartRequired == null) {
      throw new IllegalArgumentException(ERROR_RESTART_CHECK_NOT_DEFINED);
    }
    if (restart == null) {
      throw new IllegalArgumentException(ERROR_RESTART_ACTION_NOT_DEFINED);
    }
    this.settings = settings;
    this.handler = handler;
    this.restartRequired = restartRequired;
    this.restart = restart;
  }

  /**
   * Returns the current health of the worker.
   *
   * @return health snapshot
   */
  public WorkerHealth health() {
    Connection currentConnection = this.connection;
    Channel currentChannel = this.consumeChannel;
    boolean connected = currentConnection != null && currentConnection.isOpen();
    boolean consuming = connected
        && currentChannel != null
        && currentChannel.isOpen()
        && this.consumerTag != null
        && !this.consumerCancelled;
    return new WorkerHealth(connected, consuming, !this.restartRequired.getAsBoolean(), this.busy);
  }

  /**
   * Connects to RabbitMQ (retrying while the broker starts), declares the topology and starts
   * consuming requests. Returns immediately: requests are handled on the client threads.
   *
   * @throws IOException          when the topology cannot be declared or the broker is unreachable
   * @throws InterruptedException when interrupted while waiting to retry
   */
  public void start() throws IOException, InterruptedException {
    this.connection = this.connectWithRetry();
    this.consumeChannel = this.connection.createChannel();
    this.publishChannel = this.connection.createChannel();
    this.publishChannel.confirmSelect();
    declareTopology(this.consumeChannel);
    this.consumeChannel.basicQos(this.settings.getPrefetch());
    this.consumerTag = this.consumeChannel.basicConsume(
        AlgorithmQueueTopology.REQUEST_QUEUE,
        MANUAL_ACK,
        this::onDelivery,
        tag -> {
          this.consumerCancelled = true;
          logger.warn("Consumer {} was cancelled by the broker", tag);
        });
    logger.info("Algorithm worker {} waiting for requests on {}",
        this.settings.getWorkerName(), AlgorithmQueueTopology.REQUEST_QUEUE);
  }

  /**
   * Declares exchanges, queues and bindings (idempotent; same arguments as the back-end).
   *
   * @param channel channel used for the declarations
   * @throws IOException when a declaration is rejected
   */
  static void declareTopology(Channel channel) throws IOException {
    channel.exchangeDeclare(AlgorithmQueueTopology.EXCHANGE, BuiltinExchangeType.DIRECT, DURABLE);
    channel.exchangeDeclare(AlgorithmQueueTopology.DEAD_LETTER_EXCHANGE, BuiltinExchangeType.DIRECT, DURABLE);
    channel.queueDeclare(AlgorithmQueueTopology.REQUEST_QUEUE, DURABLE, NOT_EXCLUSIVE, NOT_AUTO_DELETE,
        AlgorithmQueueTopology.requestQueueArguments());
    channel.queueDeclare(AlgorithmQueueTopology.RESULT_QUEUE, DURABLE, NOT_EXCLUSIVE, NOT_AUTO_DELETE,
        AlgorithmQueueTopology.resultQueueArguments());
    channel.queueDeclare(AlgorithmQueueTopology.REQUEST_DEAD_LETTER_QUEUE, DURABLE, NOT_EXCLUSIVE,
        NOT_AUTO_DELETE, AlgorithmQueueTopology.deadLetterQueueArguments());
    channel.queueDeclare(AlgorithmQueueTopology.RESULT_DEAD_LETTER_QUEUE, DURABLE, NOT_EXCLUSIVE,
        NOT_AUTO_DELETE, AlgorithmQueueTopology.deadLetterQueueArguments());
    channel.queueBind(AlgorithmQueueTopology.REQUEST_QUEUE, AlgorithmQueueTopology.EXCHANGE,
        AlgorithmQueueTopology.REQUEST_ROUTING_KEY);
    channel.queueBind(AlgorithmQueueTopology.RESULT_QUEUE, AlgorithmQueueTopology.EXCHANGE,
        AlgorithmQueueTopology.RESULT_ROUTING_KEY);
    channel.queueBind(AlgorithmQueueTopology.REQUEST_DEAD_LETTER_QUEUE,
        AlgorithmQueueTopology.DEAD_LETTER_EXCHANGE, AlgorithmQueueTopology.REQUEST_DEAD_LETTER_ROUTING_KEY);
    channel.queueBind(AlgorithmQueueTopology.RESULT_DEAD_LETTER_QUEUE,
        AlgorithmQueueTopology.DEAD_LETTER_EXCHANGE, AlgorithmQueueTopology.RESULT_DEAD_LETTER_ROUTING_KEY);
  }

  /**
   * Handles one delivered request and acknowledges it once its result is confirmed.
   *
   * @param tag      consumer tag
   * @param delivery delivered request
   * @throws IOException when the result cannot be published; the client then closes the channel
   *                     and the request is delivered again
   */
  private void onDelivery(String tag, Delivery delivery) throws IOException {
    synchronized (this.processingLock) {
      AMQP.BasicProperties properties = delivery.getProperties();
      String planId = properties.getCorrelationId();
      Map<String, Object> headers = properties.getHeaders();
      MDC.put(MDC_PLAN_ID, String.valueOf(planId));
      MDC.put(MDC_WORKER, this.settings.getWorkerName());
      this.busy = true;
      try {
        this.handler.handle(planId, headers, delivery.getBody(),
            (type, resultHeaders, contentType, body) ->
                this.publishResult(planId, type, resultHeaders, contentType, body));
        boolean mustRestart = this.restartRequired.getAsBoolean();
        if (mustRestart) {
          this.cancelConsumer();
        }
        this.consumeChannel.basicAck(delivery.getEnvelope().getDeliveryTag(), SINGLE_MESSAGE);
        if (mustRestart) {
          logger.error("Algorithm worker {} must restart: a timed-out execution is still running",
              this.settings.getWorkerName());
          this.restart.run();
        }
      } finally {
        this.busy = false;
        MDC.remove(MDC_PLAN_ID);
        MDC.remove(MDC_WORKER);
      }
    }
  }

  /**
   * Stops receiving requests (idempotent). Unacknowledged requests stay in the queue.
   */
  private void cancelConsumer() {
    String tag = this.consumerTag;
    Channel channel = this.consumeChannel;
    if (tag == null || this.consumerCancelled || channel == null || !channel.isOpen()) {
      return;
    }
    try {
      channel.basicCancel(tag);
      this.consumerCancelled = true;
    } catch (IOException exception) {
      logger.warn("Could not cancel the consumer: {}", exception.getMessage());
    }
  }

  /**
   * Publishes a result and waits for the broker to confirm it.
   *
   * @param planId      plan the result belongs to
   * @param type        message type
   * @param headers     message headers
   * @param contentType body content type
   * @param body        message body
   * @throws IOException when the broker rejects or does not confirm the message
   */
  private void publishResult(
      String planId, String type, Map<String, Object> headers, String contentType, byte[] body)
      throws IOException {
    AMQP.BasicProperties properties = new AMQP.BasicProperties.Builder()
        .contentType(contentType)
        .deliveryMode(PERSISTENT_DELIVERY_MODE)
        .correlationId(planId)
        .messageId(UUID.randomUUID().toString())
        .type(type)
        .timestamp(new Date())
        .headers(headers)
        .build();
    this.publishChannel.basicPublish(
        AlgorithmQueueTopology.EXCHANGE, AlgorithmQueueTopology.RESULT_ROUTING_KEY, properties, body);
    try {
      this.publishChannel.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MILLIS);
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new IOException(ERROR_CONFIRM, exception);
    } catch (TimeoutException exception) {
      throw new IOException(ERROR_CONFIRM, exception);
    }
  }

  /**
   * Opens the connection, retrying while RabbitMQ is starting.
   *
   * @return open connection (with automatic recovery enabled)
   * @throws IOException          when every attempt fails
   * @throws InterruptedException when interrupted while waiting to retry
   */
  private Connection connectWithRetry() throws IOException, InterruptedException {
    ConnectionFactory factory = new ConnectionFactory();
    factory.setHost(this.settings.getHost());
    factory.setPort(this.settings.getPort());
    factory.setUsername(this.settings.getUsername());
    factory.setPassword(this.settings.getPassword());
    factory.setVirtualHost(this.settings.getVirtualHost());
    factory.setAutomaticRecoveryEnabled(true);
    factory.setTopologyRecoveryEnabled(true);
    String connectionName = CONNECTION_NAME_PREFIX + this.settings.getWorkerName();
    Exception lastError = null;
    for (int attempt = FIRST_ATTEMPT; attempt <= CONNECT_MAX_ATTEMPTS; attempt++) {
      try {
        Connection newConnection = factory.newConnection(connectionName);
        logger.info("Connected to RabbitMQ at {}:{} ({})",
            this.settings.getHost(), this.settings.getPort(), this.settings);
        return newConnection;
      } catch (IOException | TimeoutException exception) {
        lastError = exception;
        logger.info("RabbitMQ not reachable yet (attempt {}/{}): {}",
            attempt, CONNECT_MAX_ATTEMPTS, exception.getMessage());
        Thread.sleep(CONNECT_RETRY_DELAY_MILLIS);
      }
    }
    throw new IOException(ERROR_CONNECT + CONNECT_MAX_ATTEMPTS, lastError);
  }

  /**
   * Stops taking requests, waits for the one in progress to finish and closes the connection.
   * A request interrupted anyway (e.g. killed after the Docker stop timeout) is delivered again.
   */
  @Override
  public void close() {
    this.cancelConsumer();
    synchronized (this.processingLock) {
      try {
        if (this.connection != null && this.connection.isOpen()) {
          this.connection.close(CLOSE_TIMEOUT_MILLIS);
        }
      } catch (IOException exception) {
        logger.warn("Could not close the RabbitMQ connection: {}", exception.getMessage());
      }
    }
    logger.info("Algorithm worker {} stopped", this.settings.getWorkerName());
  }
}
