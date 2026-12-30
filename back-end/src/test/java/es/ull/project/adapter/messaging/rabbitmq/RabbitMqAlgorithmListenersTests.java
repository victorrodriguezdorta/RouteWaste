package es.ull.project.adapter.messaging.rabbitmq;

import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.CompleteAlgorithmExecutionUseCase;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import org.mockito.Mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

@ExtendWith(MockitoExtension.class)
class RabbitMqAlgorithmListenersTests {

    private static final String SOLUTION = "{\"clusters\":[]}";
    private static final String WORKER_ERROR = "Algorithm execution failed: bad problem";
    private static final String UNKNOWN_TYPE = "algorithm.unknown";
    private static final String EMPTY = "";
    private static final String DEFAULT_FAILURE_REASON = "The algorithm worker could not solve the problem";
    private static final String REQUEST_ATTEMPTS = "after " + RabbitMqAlgorithmTopology.REQUEST_DELIVERY_LIMIT + " attempts";
    private static final String RESULT_ATTEMPTS = "after " + RabbitMqAlgorithmTopology.RESULT_DELIVERY_LIMIT + " attempts";
    private static final String MONGO_DOWN = "MongoDB is down";
    private static final long NOW_EPOCH_SECONDS = 1_800_000_000L;
    private static final int UNSUPPORTED_VERSION = 2;
    private static final String TEXT_VERSION = "1";
    private static final String UNSUPPORTED_VERSION_TEXT = "unsupported contract version 2";
    private static final String MISSING_VERSION_TEXT = "unsupported contract version none";

    @Mock
    private CompleteAlgorithmExecutionUseCase completeAlgorithmExecutionUseCase;

    private RabbitMqAlgorithmResultListener resultListener;

    private RabbitMqAlgorithmDeadLetterListener deadLetterListener;

    private final UUID planId = UUID.randomUUID();

    /**
     * Should build both listeners over the mocked use case.
     */
    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.ofEpochSecond(NOW_EPOCH_SECONDS), ZoneOffset.UTC);
        this.resultListener = new RabbitMqAlgorithmResultListener(this.completeAlgorithmExecutionUseCase, clock);
        this.deadLetterListener = new RabbitMqAlgorithmDeadLetterListener(this.completeAlgorithmExecutionUseCase, clock);
    }

    /**
     * Should mark the plan as running on a start event.
     */
    @Test
    void startedEventMarksThePlanAsRunning() {
        this.resultListener.onResult(this.message(RabbitMqAlgorithmTopology.TYPE_STARTED, EMPTY));

        verify(this.completeAlgorithmExecutionUseCase).markStarted(this.planId);
    }

    /**
     * Should complete the plan with the solution of a completed event.
     */
    @Test
    void completedEventCompletesThePlan() {
        this.resultListener.onResult(this.message(RabbitMqAlgorithmTopology.TYPE_COMPLETED, SOLUTION));

        ArgumentCaptor<AlgorithmExecutionTicket> ticket = ArgumentCaptor.forClass(AlgorithmExecutionTicket.class);
        verify(this.completeAlgorithmExecutionUseCase).complete(ticket.capture(), eq(new AlgorithmJsonPayload(SOLUTION)));
        assertEquals(this.planId, ticket.getValue().planId());
    }

    /**
     * Should fail the plan with the worker message, or a default one when it is empty.
     */
    @Test
    void failedEventFailsThePlan() {
        this.resultListener.onResult(this.message(RabbitMqAlgorithmTopology.TYPE_FAILED, WORKER_ERROR));
        this.resultListener.onResult(this.message(RabbitMqAlgorithmTopology.TYPE_FAILED, EMPTY));

        verify(this.completeAlgorithmExecutionUseCase).fail(any(), eq(new InfrastructurePlanFailureReason(WORKER_ERROR)));
        verify(this.completeAlgorithmExecutionUseCase).fail(any(), eq(new InfrastructurePlanFailureReason(DEFAULT_FAILURE_REASON)));
    }

    /**
     * Should ignore events of unknown type.
     */
    @Test
    void unknownEventIsIgnored() {
        this.resultListener.onResult(this.message(UNKNOWN_TYPE, SOLUTION));

        verifyNoInteractions(this.completeAlgorithmExecutionUseCase);
    }

    /**
     * Should let the error reach the container, so the result is delivered again.
     */
    @Test
    void storageErrorIsPropagatedForRedelivery() {
        doThrow(new IllegalStateException(MONGO_DOWN)).when(this.completeAlgorithmExecutionUseCase).complete(any(), any());

        assertThrows(IllegalStateException.class,
                () -> this.resultListener.onResult(this.message(RabbitMqAlgorithmTopology.TYPE_COMPLETED, SOLUTION)));
    }

    /**
     * Should fail the plan of a request no worker could finish.
     */
    @Test
    void deadLetteredRequestFailsThePlan() {
        this.deadLetterListener.onDeadLetteredRequest(this.message(RabbitMqAlgorithmTopology.TYPE_REQUEST, SOLUTION));

        ArgumentCaptor<InfrastructurePlanFailureReason> reason = ArgumentCaptor.forClass(InfrastructurePlanFailureReason.class);
        verify(this.completeAlgorithmExecutionUseCase).fail(any(), reason.capture());
        assertTrue(reason.getValue().getValue().endsWith(REQUEST_ATTEMPTS));
    }

    /**
     * Should fail the plan of a dead-lettered result, and only log a dead-lettered start event.
     */
    @Test
    void deadLetteredResultFailsThePlanUnlessItIsAStartEvent() {
        this.deadLetterListener.onDeadLetteredResult(this.message(RabbitMqAlgorithmTopology.TYPE_STARTED, EMPTY));
        verifyNoInteractions(this.completeAlgorithmExecutionUseCase);

        this.deadLetterListener.onDeadLetteredResult(this.message(RabbitMqAlgorithmTopology.TYPE_COMPLETED, SOLUTION));

        ArgumentCaptor<InfrastructurePlanFailureReason> reason = ArgumentCaptor.forClass(InfrastructurePlanFailureReason.class);
        verify(this.completeAlgorithmExecutionUseCase).fail(any(), reason.capture());
        assertTrue(reason.getValue().getValue().endsWith(RESULT_ATTEMPTS));
    }

    /**
     * Should drop dead letters that cannot be processed instead of throwing.
     */
    @Test
    void unprocessableDeadLetterIsDropped() {
        doThrow(new IllegalStateException(MONGO_DOWN)).when(this.completeAlgorithmExecutionUseCase).fail(any(), any());
        Message withoutPlan = new Message(new byte[0], new MessageProperties());

        this.deadLetterListener.onDeadLetteredRequest(withoutPlan);
        this.deadLetterListener.onDeadLetteredRequest(this.message(RabbitMqAlgorithmTopology.TYPE_REQUEST, SOLUTION));

        verify(this.completeAlgorithmExecutionUseCase).fail(any(), any());
    }

    /**
     * Should accept the contract version sent as text.
     */
    @Test
    void contractVersionMayArriveAsText() {
        this.resultListener.onResult(this.message(RabbitMqAlgorithmTopology.TYPE_STARTED, EMPTY, TEXT_VERSION));

        verify(this.completeAlgorithmExecutionUseCase).markStarted(this.planId);
    }

    /**
     * Should fail the plan instead of interpreting a result of another contract version.
     */
    @Test
    void resultWithUnsupportedContractVersionFailsThePlan() {
        this.resultListener.onResult(this.message(RabbitMqAlgorithmTopology.TYPE_COMPLETED, SOLUTION, UNSUPPORTED_VERSION));

        ArgumentCaptor<InfrastructurePlanFailureReason> reason = ArgumentCaptor.forClass(InfrastructurePlanFailureReason.class);
        verify(this.completeAlgorithmExecutionUseCase).fail(any(), reason.capture());
        assertTrue(reason.getValue().getValue().contains(UNSUPPORTED_VERSION_TEXT));
        verify(this.completeAlgorithmExecutionUseCase, never()).complete(any(), any());
    }

    /**
     * Should fail the plan of a result without contract version.
     */
    @Test
    void resultWithoutContractVersionFailsThePlan() {
        this.resultListener.onResult(this.message(RabbitMqAlgorithmTopology.TYPE_STARTED, EMPTY, null));

        ArgumentCaptor<InfrastructurePlanFailureReason> reason = ArgumentCaptor.forClass(InfrastructurePlanFailureReason.class);
        verify(this.completeAlgorithmExecutionUseCase).fail(any(), reason.capture());
        assertTrue(reason.getValue().getValue().contains(MISSING_VERSION_TEXT));
        verify(this.completeAlgorithmExecutionUseCase, never()).markStarted(any());
    }

    private Message message(String type, String body) {
        return this.message(type, body, RabbitMqAlgorithmTopology.CONTRACT_VERSION);
    }

    private Message message(String type, String body, Object contractVersion) {
        MessageProperties properties = new MessageProperties();
        properties.setType(type);
        properties.setCorrelationId(this.planId.toString());
        if (contractVersion != null) {
            properties.setHeader(RabbitMqAlgorithmTopology.HEADER_CONTRACT_VERSION, contractVersion);
        }
        return new Message(body.getBytes(StandardCharsets.UTF_8), properties);
    }
}
