package es.ull.project.adapter.messaging.rabbitmq;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.demand.CompleteDemandPredictionUseCase;
import es.ull.project.application.usecase.demand.DemandPredictionOutcome;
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
 * Consumes the {@code demand.results} queue and applies each prediction to its plan.
 *
 * <p>The message is acknowledged when the listener returns. If the use case throws (for instance
 * MongoDB is unreachable) the message is requeued and, after
 * {@link RabbitMqDemandTopology#RESULT_DELIVERY_LIMIT} deliveries, dead-lettered.
 */
@Component
@ConditionalOnProperty(prefix = "algorithm", name = "runner", havingValue = "rabbitmq", matchIfMissing = true)
public class RabbitMqDemandResultListener {

    private static final Logger logger = LoggerFactory.getLogger(RabbitMqDemandResultListener.class);
    private static final String DEFAULT_FAILURE_REASON = "The demand worker could not predict the daily demand";
    private static final String UNREADABLE_RESULT_PREFIX = "The demand result could not be read: ";
    private static final String UNSUPPORTED_VERSION_PREFIX = "The demand worker answered with unsupported contract version ";
    private static final String UNSUPPORTED_VERSION_SUFFIX = " (the back-end supports version ";
    private static final String UNSUPPORTED_VERSION_END = ")";
    private static final String MISSING_VERSION = "none";

    private final CompleteDemandPredictionUseCase completeDemandPredictionUseCase;
    private final DemandPredictionJsonCodec codec;
    private final Clock clock;

    /**
     * Creates the listener.
     *
     * @param completeDemandPredictionUseCase applies the predictions to the plans
     * @param objectMapper                    JSON mapper for the result body
     * @param algorithmExecutionClock         clock for the reception of results
     */
    public RabbitMqDemandResultListener(
            CompleteDemandPredictionUseCase completeDemandPredictionUseCase,
            ObjectMapper objectMapper,
            Clock algorithmExecutionClock) {
        this.completeDemandPredictionUseCase = completeDemandPredictionUseCase;
        this.codec = new DemandPredictionJsonCodec(objectMapper);
        this.clock = algorithmExecutionClock;
    }

    /**
     * Applies one demand worker result.
     *
     * @param message result published by a demand worker
     */
    @RabbitListener(id = "demand-results", queues = RabbitMqDemandTopology.RESULT_QUEUE)
    public void onResult(Message message) {
        MessageProperties properties = message.getMessageProperties();
        String type = properties.getType();
        AlgorithmExecutionTicket ticket = RabbitMqAlgorithmTicketHeaders.read(properties, this.clock.instant());
        Object version = properties.getHeaders().get(RabbitMqDemandTopology.HEADER_CONTRACT_VERSION);
        if (!RabbitMqDemandTopology.isSupportedContractVersion(version)) {
            String received = version == null ? MISSING_VERSION : String.valueOf(version).trim();
            logger.warn("Demand result {} of plan {} uses unsupported contract version {}",
                    type, ticket.planId(), received);
            this.completeDemandPredictionUseCase.fail(ticket, new InfrastructurePlanFailureReason(
                    UNSUPPORTED_VERSION_PREFIX + received + UNSUPPORTED_VERSION_SUFFIX
                            + RabbitMqDemandTopology.CONTRACT_VERSION + UNSUPPORTED_VERSION_END));
            return;
        }
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        if (RabbitMqDemandTopology.TYPE_COMPLETED.equals(type)) {
            this.complete(ticket, body);
        } else if (RabbitMqDemandTopology.TYPE_FAILED.equals(type)) {
            InfrastructurePlanFailureReason reason = InfrastructurePlanFailureReason.fromNullable(body);
            this.completeDemandPredictionUseCase.fail(ticket,
                    reason != null ? reason : new InfrastructurePlanFailureReason(DEFAULT_FAILURE_REASON));
        } else {
            logger.warn("Ignoring demand result of plan {} with unknown type {}", ticket.planId(), type);
        }
    }

    /**
     * Reads a completed result and applies it; a result that cannot be read fails its plan.
     *
     * @param ticket execution identity and timeline
     * @param body   JSON body of the result
     */
    private void complete(AlgorithmExecutionTicket ticket, String body) {
        DemandPredictionOutcome outcome;
        try {
            outcome = this.codec.outcome(body);
        } catch (IllegalArgumentException exception) {
            logger.error("Could not read the demand result of plan {}: {}", ticket.planId(), exception.getMessage());
            this.completeDemandPredictionUseCase.fail(ticket,
                    new InfrastructurePlanFailureReason(UNREADABLE_RESULT_PREFIX + exception.getMessage()));
            return;
        }
        this.completeDemandPredictionUseCase.complete(ticket, outcome);
    }
}
