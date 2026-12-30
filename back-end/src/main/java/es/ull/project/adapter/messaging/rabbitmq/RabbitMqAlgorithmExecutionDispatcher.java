package es.ull.project.adapter.messaging.rabbitmq;

import es.ull.project.application.repository.algorithm.AlgorithmExecutionDispatcher;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Runner {@code rabbitmq}: publishes each execution to the durable {@code algorithm.requests}
 * queue, where long-lived algorithm workers pick it up.
 *
 * <p>The call returns once the broker has confirmed that the message is stored (publisher
 * confirms), so an accepted execution survives a restart of the back-end or of the broker. The
 * result comes back asynchronously to {@link RabbitMqAlgorithmResultListener}.
 */
@Component
@ConditionalOnProperty(prefix = "algorithm", name = "runner", havingValue = "rabbitmq", matchIfMissing = true)
public class RabbitMqAlgorithmExecutionDispatcher implements AlgorithmExecutionDispatcher {

    /** Runner name recorded with the telemetry. */
    public static final String RUNNER_NAME = "rabbitmq";

    private static final Logger logger = LoggerFactory.getLogger(RabbitMqAlgorithmExecutionDispatcher.class);
    private static final String CONTENT_ENCODING = StandardCharsets.UTF_8.name();

    private final RabbitTemplate rabbitTemplate;
    private final long confirmTimeoutMillis;

    /**
     * Creates the dispatcher.
     *
     * @param rabbitTemplate       template configured with {@code publisher-confirm-type: simple}
     * @param confirmTimeoutMillis maximum wait for the broker confirmation
     */
    public RabbitMqAlgorithmExecutionDispatcher(
            RabbitTemplate rabbitTemplate,
            @Value("${algorithm.rabbitmq.confirm-timeout-ms:10000}") long confirmTimeoutMillis) {
        this.rabbitTemplate = rabbitTemplate;
        this.confirmTimeoutMillis = confirmTimeoutMillis;
    }

    /**
     * Returns the runner name.
     *
     * @return {@value #RUNNER_NAME}
     */
    @Override
    public String getRunnerName() {
        return RUNNER_NAME;
    }

    /**
     * Publishes the execution request and waits for the broker confirmation.
     *
     * @param ticket  execution identity and timeline (sent as headers)
     * @param payload algorithm input JSON (message body)
     */
    @Override
    public void dispatch(AlgorithmExecutionTicket ticket, AlgorithmJsonPayload payload) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(RabbitMqAlgorithmTopology.CONTENT_TYPE_JSON);
        properties.setContentEncoding(CONTENT_ENCODING);
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        properties.setCorrelationId(ticket.planId().toString());
        properties.setMessageId(ticket.planId().toString());
        properties.setType(RabbitMqAlgorithmTopology.TYPE_REQUEST);
        properties.setHeader(RabbitMqAlgorithmTopology.HEADER_CONTRACT_VERSION, RabbitMqAlgorithmTopology.CONTRACT_VERSION);
        RabbitMqAlgorithmTicketHeaders.write(ticket, properties);
        byte[] body = payload.getJson().getBytes(StandardCharsets.UTF_8);
        Message message = new Message(body, properties);
        this.rabbitTemplate.invoke(operations -> {
            operations.send(RabbitMqAlgorithmTopology.EXCHANGE, RabbitMqAlgorithmTopology.REQUEST_ROUTING_KEY, message);
            operations.waitForConfirmsOrDie(this.confirmTimeoutMillis);
            return null;
        });
        logger.info("Algorithm request of plan {} published ({} bytes)", ticket.planId(), body.length);
    }
}
