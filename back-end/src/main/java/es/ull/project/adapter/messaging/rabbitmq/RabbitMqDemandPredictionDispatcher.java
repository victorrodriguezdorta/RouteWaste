package es.ull.project.adapter.messaging.rabbitmq;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.ull.project.application.repository.demand.DemandPredictionDispatcher;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.demand.DemandPredictionRequest;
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
 * Demand prediction dispatcher that publishes the request to the durable {@code demand.requests}
 * queue, consumed by the Python demand workers.
 *
 * <p>The message is persistent and the publication waits for the broker confirmation, so once
 * {@link #dispatch} returns the request survives a broker restart. The ticket of the algorithm
 * execution waiting for the prediction travels as headers.
 */
@Component
@ConditionalOnProperty(prefix = "algorithm", name = "runner", havingValue = "rabbitmq", matchIfMissing = true)
public class RabbitMqDemandPredictionDispatcher implements DemandPredictionDispatcher {

    private static final Logger logger = LoggerFactory.getLogger(RabbitMqDemandPredictionDispatcher.class);
    private static final String CONTENT_ENCODING = StandardCharsets.UTF_8.name();

    private final RabbitTemplate rabbitTemplate;
    private final DemandPredictionJsonCodec codec;
    private final long confirmTimeoutMillis;

    /**
     * Creates the dispatcher.
     *
     * @param rabbitTemplate       template configured with {@code publisher-confirm-type: simple}
     * @param objectMapper         JSON mapper for the request body
     * @param confirmTimeoutMillis maximum wait for the broker confirmation
     */
    public RabbitMqDemandPredictionDispatcher(
            RabbitTemplate rabbitTemplate,
            ObjectMapper objectMapper,
            @Value("${algorithm.rabbitmq.confirm-timeout-ms:10000}") long confirmTimeoutMillis) {
        this.rabbitTemplate = rabbitTemplate;
        this.codec = new DemandPredictionJsonCodec(objectMapper);
        this.confirmTimeoutMillis = confirmTimeoutMillis;
    }

    /**
     * Publishes the demand request and waits for the broker confirmation.
     *
     * @param ticket  identity and timeline of the algorithm execution (sent as headers)
     * @param request containers and prediction parameters (message body)
     */
    @Override
    public void dispatch(AlgorithmExecutionTicket ticket, DemandPredictionRequest request) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(RabbitMqDemandTopology.CONTENT_TYPE_JSON);
        properties.setContentEncoding(CONTENT_ENCODING);
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        properties.setCorrelationId(ticket.planId().toString());
        properties.setMessageId(ticket.planId().toString());
        properties.setType(RabbitMqDemandTopology.TYPE_REQUEST);
        RabbitMqAlgorithmTicketHeaders.write(ticket, properties);
        properties.setHeader(RabbitMqDemandTopology.HEADER_CONTRACT_VERSION, RabbitMqDemandTopology.CONTRACT_VERSION);
        byte[] body = this.codec.requestBody(request).getBytes(StandardCharsets.UTF_8);
        Message message = new Message(body, properties);
        this.rabbitTemplate.invoke(operations -> {
            operations.send(RabbitMqDemandTopology.EXCHANGE, RabbitMqDemandTopology.REQUEST_ROUTING_KEY, message);
            operations.waitForConfirmsOrDie(this.confirmTimeoutMillis);
            return null;
        });
        logger.info("Demand request of plan {} published ({} containers, {} bytes)",
                ticket.planId(), request.containers().size(), body.length);
    }
}
