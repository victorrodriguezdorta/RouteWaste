package es.ull.project.adapter.messaging.rabbitmq;

import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.CompleteAlgorithmExecutionUseCase;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Consumes the events published by algorithm workers ({@code algorithm.results}) and applies them
 * to the plans: started, completed (solution JSON) or failed (error message).
 *
 * <p>An exception (for instance MongoDB is down) returns the message to the queue, so it is
 * processed again; after {@link RabbitMqAlgorithmTopology#RESULT_DELIVERY_LIMIT} deliveries it is
 * dead-lettered. Duplicated or late messages are ignored by the use case. A result that follows
 * another contract version ({@link RabbitMqAlgorithmTopology#HEADER_CONTRACT_VERSION}) is not
 * interpreted: its plan fails with an explanation.
 */
@Component
@ConditionalOnProperty(prefix = "algorithm", name = "runner", havingValue = "rabbitmq", matchIfMissing = true)
public class RabbitMqAlgorithmResultListener {

    private static final Logger logger = LoggerFactory.getLogger(RabbitMqAlgorithmResultListener.class);
    private static final String DEFAULT_FAILURE_REASON = "The algorithm worker could not solve the problem";
    private static final String UNSUPPORTED_VERSION_PREFIX = "The algorithm worker answered with unsupported contract version ";
    private static final String UNSUPPORTED_VERSION_SUFFIX = " (the back-end supports version ";
    private static final String UNSUPPORTED_VERSION_END = ")";
    private static final String MISSING_VERSION = "none";

    private final CompleteAlgorithmExecutionUseCase completeAlgorithmExecutionUseCase;
    private final Clock clock;

    /**
     * Creates the listener.
     *
     * @param completeAlgorithmExecutionUseCase applies the worker events to the plans
     * @param algorithmExecutionClock           clock for the reception of results
     */
    public RabbitMqAlgorithmResultListener(
            CompleteAlgorithmExecutionUseCase completeAlgorithmExecutionUseCase,
            Clock algorithmExecutionClock) {
        this.completeAlgorithmExecutionUseCase = completeAlgorithmExecutionUseCase;
        this.clock = algorithmExecutionClock;
    }

    /**
     * Applies one worker event.
     *
     * @param message event published by a worker
     */
    @RabbitListener(id = "algorithm-results", queues = RabbitMqAlgorithmTopology.RESULT_QUEUE)
    public void onResult(Message message) {
        MessageProperties properties = message.getMessageProperties();
        String type = properties.getType();
        Object version = properties.getHeaders().get(RabbitMqAlgorithmTopology.HEADER_CONTRACT_VERSION);
        if (!RabbitMqAlgorithmTopology.isSupportedContractVersion(version)) {
            this.failUnsupportedVersion(properties, type, version);
            return;
        }
        if (RabbitMqAlgorithmTopology.TYPE_STARTED.equals(type)) {
            this.completeAlgorithmExecutionUseCase.markStarted(RabbitMqAlgorithmTicketHeaders.planId(properties));
            return;
        }
        AlgorithmExecutionTicket ticket = RabbitMqAlgorithmTicketHeaders.read(properties, this.clock.instant());
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        if (RabbitMqAlgorithmTopology.TYPE_COMPLETED.equals(type)) {
            this.completeAlgorithmExecutionUseCase.complete(ticket, new AlgorithmJsonPayload(body));
        } else if (RabbitMqAlgorithmTopology.TYPE_FAILED.equals(type)) {
            InfrastructurePlanFailureReason reason = InfrastructurePlanFailureReason.fromNullable(body);
            this.completeAlgorithmExecutionUseCase.fail(ticket,
                    reason != null ? reason : new InfrastructurePlanFailureReason(DEFAULT_FAILURE_REASON));
        } else {
            logger.warn("Ignoring algorithm result of plan {} with unknown type {}", ticket.planId(), type);
        }
    }

    /**
     * Fails the plan of a result whose contract version the back-end does not support.
     *
     * @param properties properties of the result
     * @param type       message type
     * @param version    contract version of the result (may be null)
     */
    private void failUnsupportedVersion(MessageProperties properties, String type, Object version) {
        AlgorithmExecutionTicket ticket = RabbitMqAlgorithmTicketHeaders.read(properties, this.clock.instant());
        String received = version == null ? MISSING_VERSION : String.valueOf(version).trim();
        logger.warn("Algorithm result {} of plan {} uses unsupported contract version {}", type, ticket.planId(), received);
        this.completeAlgorithmExecutionUseCase.fail(ticket, new InfrastructurePlanFailureReason(
                UNSUPPORTED_VERSION_PREFIX + received + UNSUPPORTED_VERSION_SUFFIX
                        + RabbitMqAlgorithmTopology.CONTRACT_VERSION + UNSUPPORTED_VERSION_END));
    }
}
