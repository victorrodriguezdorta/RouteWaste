package es.ull.project.adapter.messaging.rabbitmq;

import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.CompleteAlgorithmExecutionUseCase;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Fails the plans of dead-lettered messages, so they do not wait for the timeout watchdog.
 *
 * <ul>
 *   <li>Requests: no worker finished them after
 *       {@link RabbitMqAlgorithmTopology#REQUEST_DELIVERY_LIMIT} deliveries (the worker died while
 *       solving, for instance out of memory).</li>
 *   <li>Results: the back-end could not apply them after
 *       {@link RabbitMqAlgorithmTopology#RESULT_DELIVERY_LIMIT} deliveries.</li>
 * </ul>
 * Errors are logged and the message is dropped: retrying a dead letter forever would loop.
 */
@Component
@ConditionalOnProperty(prefix = "algorithm", name = "runner", havingValue = "rabbitmq", matchIfMissing = true)
public class RabbitMqAlgorithmDeadLetterListener {

    private static final Logger logger = LoggerFactory.getLogger(RabbitMqAlgorithmDeadLetterListener.class);
    private static final String REQUEST_DEAD_LETTERED_REASON =
            "No algorithm worker could finish the execution after "
                    + RabbitMqAlgorithmTopology.REQUEST_DELIVERY_LIMIT + " attempts";
    private static final String RESULT_DEAD_LETTERED_REASON =
            "The algorithm result could not be stored after "
                    + RabbitMqAlgorithmTopology.RESULT_DELIVERY_LIMIT + " attempts";

    private final CompleteAlgorithmExecutionUseCase completeAlgorithmExecutionUseCase;
    private final Clock clock;

    /**
     * Creates the listener.
     *
     * @param completeAlgorithmExecutionUseCase fails the plans
     * @param algorithmExecutionClock           clock for the reception of messages
     */
    public RabbitMqAlgorithmDeadLetterListener(
            CompleteAlgorithmExecutionUseCase completeAlgorithmExecutionUseCase,
            Clock algorithmExecutionClock) {
        this.completeAlgorithmExecutionUseCase = completeAlgorithmExecutionUseCase;
        this.clock = algorithmExecutionClock;
    }

    /**
     * Fails the plan of a request no worker could finish.
     *
     * @param message dead-lettered request
     */
    @RabbitListener(id = "algorithm-requests-dead-letter", queues = RabbitMqAlgorithmTopology.REQUEST_DEAD_LETTER_QUEUE)
    public void onDeadLetteredRequest(Message message) {
        this.failPlan(message, REQUEST_DEAD_LETTERED_REASON);
    }

    /**
     * Fails the plan of a result the back-end could not apply. A dead-lettered "started" event
     * only means the plan was not moved to RUNNING, so it is just logged.
     *
     * @param message dead-lettered result
     */
    @RabbitListener(id = "algorithm-results-dead-letter", queues = RabbitMqAlgorithmTopology.RESULT_DEAD_LETTER_QUEUE)
    public void onDeadLetteredResult(Message message) {
        if (RabbitMqAlgorithmTopology.TYPE_STARTED.equals(message.getMessageProperties().getType())) {
            logger.warn("Dropping dead-lettered start event: {}", message.getMessageProperties().getCorrelationId());
            return;
        }
        this.failPlan(message, RESULT_DEAD_LETTERED_REASON);
    }

    private void failPlan(Message message, String reason) {
        MessageProperties properties = message.getMessageProperties();
        try {
            AlgorithmExecutionTicket ticket = RabbitMqAlgorithmTicketHeaders.read(properties, this.clock.instant());
            logger.error("Dead-lettered algorithm message for plan {} ({}): {}",
                    ticket.planId(), properties.getType(), reason);
            this.completeAlgorithmExecutionUseCase.fail(ticket, new InfrastructurePlanFailureReason(reason));
        } catch (RuntimeException exception) {
            logger.error("Could not process dead-lettered algorithm message {}: {}",
                    properties.getCorrelationId(), exception.getMessage(), exception);
        }
    }
}
