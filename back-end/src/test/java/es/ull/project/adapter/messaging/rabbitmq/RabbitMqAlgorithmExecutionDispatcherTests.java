package es.ull.project.adapter.messaging.rabbitmq;

import es.ull.project.application.repository.observability.AlgorithmExecutionDescriptor;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTimeline;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import org.mockito.Mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitOperations;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

@ExtendWith(MockitoExtension.class)
class RabbitMqAlgorithmExecutionDispatcherTests {

    private static final String PAYLOAD = "{\"facilitiesWithVehicles\":[]}";
    private static final String NOT_CONFIRMED = "Timed out waiting for confirms";
    private static final long CONFIRM_TIMEOUT_MILLIS = 1_234L;
    private static final long EPOCH_SECONDS = 1_800_000_000L;
    private static final int ONE = 1;

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Mock
    private RabbitOperations operations;

    private RabbitMqAlgorithmExecutionDispatcher dispatcher;

    /**
     * Should run the callback given to {@code invoke} on the mocked channel operations.
     */
    @BeforeEach
    void setUp() {
        when(this.rabbitTemplate.invoke(any())).thenAnswer(invocation -> {
            RabbitOperations.OperationsCallback<?> callback = invocation.getArgument(0);
            return callback.doInRabbit(this.operations);
        });
        this.dispatcher = new RabbitMqAlgorithmExecutionDispatcher(this.rabbitTemplate, CONFIRM_TIMEOUT_MILLIS);
    }

    /**
     * Should publish a persistent request identified by the plan and wait for the confirmation.
     */
    @Test
    void dispatchPublishesAPersistentRequestAndWaitsForTheConfirmation() {
        AlgorithmExecutionTicket ticket = this.ticket();

        this.dispatcher.dispatch(ticket, new AlgorithmJsonPayload(PAYLOAD));

        ArgumentCaptor<Message> message = ArgumentCaptor.forClass(Message.class);
        verify(this.operations).send(eq(RabbitMqAlgorithmTopology.EXCHANGE),
                eq(RabbitMqAlgorithmTopology.REQUEST_ROUTING_KEY), message.capture());
        verify(this.operations).waitForConfirmsOrDie(CONFIRM_TIMEOUT_MILLIS);
        Message sent = message.getValue();
        assertEquals(PAYLOAD, new String(sent.getBody(), StandardCharsets.UTF_8));
        assertEquals(MessageDeliveryMode.PERSISTENT, sent.getMessageProperties().getDeliveryMode());
        assertEquals(RabbitMqAlgorithmTopology.TYPE_REQUEST, sent.getMessageProperties().getType());
        assertEquals(RabbitMqAlgorithmTopology.CONTENT_TYPE_JSON, sent.getMessageProperties().getContentType());
        assertEquals(ticket.planId().toString(), sent.getMessageProperties().getCorrelationId());
        assertEquals(RabbitMqAlgorithmTopology.CONTRACT_VERSION,
                sent.getMessageProperties().getHeaders().get(RabbitMqAlgorithmTopology.HEADER_CONTRACT_VERSION));
        assertEquals(ticket, RabbitMqAlgorithmTicketHeaders.read(sent.getMessageProperties(), Instant.EPOCH));
        assertEquals(RabbitMqAlgorithmExecutionDispatcher.RUNNER_NAME, this.dispatcher.getRunnerName());
    }

    /**
     * Should fail when the broker does not confirm the request.
     */
    @Test
    void dispatchFailsWhenTheBrokerDoesNotConfirm() {
        doThrow(new AmqpException(NOT_CONFIRMED)).when(this.operations).waitForConfirmsOrDie(CONFIRM_TIMEOUT_MILLIS);

        assertThrows(AmqpException.class, () -> this.dispatcher.dispatch(this.ticket(), new AlgorithmJsonPayload(PAYLOAD)));
    }

    private AlgorithmExecutionTicket ticket() {
        Instant accepted = Instant.ofEpochSecond(EPOCH_SECONDS);
        return new AlgorithmExecutionTicket(
                new AlgorithmExecutionDescriptor(UUID.randomUUID(), RabbitMqAlgorithmExecutionDispatcher.RUNNER_NAME,
                        ONE, ONE, ONE, ONE),
                AlgorithmExecutionTimeline.acceptedAt(accepted).withDispatchedAt(accepted.plusSeconds(ONE)));
    }
}
