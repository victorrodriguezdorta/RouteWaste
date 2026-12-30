package es.ull.project.adapter.messaging.rabbitmq;

import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.demand.CompleteDemandPredictionUseCase;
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
 * Fails the plans of demand requests and results that exceeded their delivery limit, so that they
 * do not stay {@code QUEUED} until the timeout watchdog.
 */
@Component
@ConditionalOnProperty(prefix = "algorithm", name = "runner", havingValue = "rabbitmq", matchIfMissing = true)
public class RabbitMqDemandDeadLetterListener {

    private static final Logger logger = LoggerFactory.getLogger(RabbitMqDemandDeadLetterListener.class);
    private static final String REQUEST_DEAD_LETTERED_REASON =
            "No demand worker could finish the prediction after "
                    + RabbitMqDemandTopology.REQUEST_DELIVERY_LIMIT + " attempts";
    private static final String RESULT_DEAD_LETTERED_REASON =
            "The demand prediction could not be applied after "
                    + RabbitMqDemandTopology.RESULT_DELIVERY_LIMIT + " attempts";

    private final CompleteDemandPredictionUseCase completeDemandPredictionUseCase;
    private final Clock clock;

    /**
     * Creates the listener.
     *
     * @param completeDemandPredictionUseCase fails the plans
     * @param algorithmExecutionClock         clock for the reception of messages
     */
    public RabbitMqDemandDeadLetterListener(
            CompleteDemandPredictionUseCase completeDemandPredictionUseCase,
            Clock algorithmExecutionClock) {
        this.completeDemandPredictionUseCase = completeDemandPredictionUseCase;
        this.clock = algorithmExecutionClock;
    }

    /**
     * Fails the plan of a request no demand worker could finish.
     *
     * @param message dead-lettered request
     */
    @RabbitListener(id = "demand-requests-dead-letter", queues = RabbitMqDemandTopology.REQUEST_DEAD_LETTER_QUEUE)
    public void onDeadLetteredRequest(Message message) {
        this.failPlan(message, REQUEST_DEAD_LETTERED_REASON);
    }

    /**
     * Fails the plan of a result the back-end could not apply.
     *
     * @param message dead-lettered result
     */
    @RabbitListener(id = "demand-results-dead-letter", queues = RabbitMqDemandTopology.RESULT_DEAD_LETTER_QUEUE)
    public void onDeadLetteredResult(Message message) {
        this.failPlan(message, RESULT_DEAD_LETTERED_REASON);
    }

    private void failPlan(Message message, String reason) {
        MessageProperties properties = message.getMessageProperties();
        try {
            AlgorithmExecutionTicket ticket = RabbitMqAlgorithmTicketHeaders.read(properties, this.clock.instant());
            logger.error("Dead-lettered demand message for plan {} ({}): {}", ticket.planId(), properties.getType(), reason);
            this.completeDemandPredictionUseCase.fail(ticket, new InfrastructurePlanFailureReason(reason));
        } catch (RuntimeException exception) {
            logger.error("Could not process dead-lettered demand message {}: {}",
                    properties.getCorrelationId(), exception.getMessage(), exception);
        }
    }
}
