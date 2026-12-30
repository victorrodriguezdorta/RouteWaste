package es.ull.project.adapter.messaging.rabbitmq;

import es.ull.project.application.repository.observability.AlgorithmExecutionDescriptor;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTimeline;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageProperties;

class RabbitMqAlgorithmTicketHeadersTests {

    private static final String RUNNER_NAME = "rabbitmq";
    private static final String UNKNOWN_RUNNER = "unknown";
    private static final String NOT_A_NUMBER = "abc";
    private static final long EPOCH_SECONDS = 1_800_000_000L;
    private static final long NANOS_WITH_MICROS = 123_456_000L;
    private static final long NEGATIVE_MICROS = -1L;
    private static final long ONE_MILLI = 1L;
    private static final long TWO_MILLIS = 2L;
    private static final long THREE_MILLIS = 3L;
    private static final long FOUR_MILLIS = 4L;
    private static final long NANOS_PER_MICRO = 1_000L;
    private static final long WORKER_START_SECONDS = 4L;
    private static final long WORKER_FINISH_SECONDS = 9L;
    private static final int FACILITIES = 2;
    private static final int VEHICLES = 5;
    private static final int CONTAINERS = 120;
    private static final int DAYS = 7;
    private static final int NO_ITEMS = 0;

    /**
     * Should read back exactly the ticket that was written, with microsecond precision.
     */
    @Test
    void writtenTicketIsReadBack() {
        AlgorithmExecutionTicket ticket = this.ticket();
        MessageProperties properties = new MessageProperties();
        properties.setCorrelationId(ticket.planId().toString());

        RabbitMqAlgorithmTicketHeaders.write(ticket, properties);
        AlgorithmExecutionTicket read = RabbitMqAlgorithmTicketHeaders.read(properties, Instant.EPOCH);

        assertEquals(ticket, read);
    }

    /**
     * Should read back the time the demand prediction was requested, when the execution has one.
     */
    @Test
    void demandRequestedAtIsReadBack() {
        AlgorithmExecutionTicket base = this.ticket();
        AlgorithmExecutionTicket ticket = base.withTimeline(
                base.timeline().withDemandRequestedAt(this.accepted().plusMillis(FOUR_MILLIS)));
        MessageProperties properties = new MessageProperties();
        properties.setCorrelationId(ticket.planId().toString());

        RabbitMqAlgorithmTicketHeaders.write(ticket, properties);

        assertEquals(ticket, RabbitMqAlgorithmTicketHeaders.read(properties, Instant.EPOCH));
    }

    /**
     * Should add the times reported by the worker to the timeline.
     */
    @Test
    void readsTheWorkerTimes() {
        AlgorithmExecutionTicket ticket = this.ticket();
        MessageProperties properties = new MessageProperties();
        RabbitMqAlgorithmTicketHeaders.write(ticket, properties);
        Instant started = this.accepted().plusSeconds(WORKER_START_SECONDS);
        Instant finished = this.accepted().plusSeconds(WORKER_FINISH_SECONDS);
        properties.setHeader(RabbitMqAlgorithmTopology.HEADER_ALGORITHM_STARTED_AT,
                RabbitMqAlgorithmTicketHeaders.toEpochMicros(started));
        properties.setHeader(RabbitMqAlgorithmTopology.HEADER_ALGORITHM_FINISHED_AT,
                String.valueOf(RabbitMqAlgorithmTicketHeaders.toEpochMicros(finished)));

        AlgorithmExecutionTimeline timeline = RabbitMqAlgorithmTicketHeaders.read(properties, Instant.EPOCH).timeline();

        assertEquals(started, timeline.algorithmStartedAt());
        assertEquals(finished, timeline.algorithmFinishedAt());
    }

    /**
     * Should use the plan header when there is no correlation id, and defaults for missing values.
     */
    @Test
    void readsMessagesWithMissingHeaders() {
        UUID planId = UUID.randomUUID();
        Instant receivedAt = this.accepted();
        MessageProperties properties = new MessageProperties();
        properties.setHeader(RabbitMqAlgorithmTopology.HEADER_PLAN_ID, planId.toString());
        properties.setHeader(RabbitMqAlgorithmTopology.HEADER_CONTAINERS, NOT_A_NUMBER);
        properties.setHeader(RabbitMqAlgorithmTopology.HEADER_DISPATCHED_AT, NOT_A_NUMBER);

        AlgorithmExecutionTicket ticket = RabbitMqAlgorithmTicketHeaders.read(properties, receivedAt);

        assertEquals(planId, ticket.planId());
        assertEquals(UNKNOWN_RUNNER, ticket.descriptor().runnerName());
        assertEquals(NO_ITEMS, ticket.descriptor().containerCount());
        assertEquals(receivedAt, ticket.timeline().acceptedAt());
        assertNull(ticket.timeline().dispatchedAt());
    }

    /**
     * Should reject messages that do not identify a plan.
     */
    @Test
    void rejectsMessagesWithoutPlan() {
        MessageProperties properties = new MessageProperties();
        assertThrows(IllegalArgumentException.class, () -> RabbitMqAlgorithmTicketHeaders.planId(properties));
        assertThrows(IllegalArgumentException.class, () -> RabbitMqAlgorithmTicketHeaders.read(properties, Instant.EPOCH));
    }

    /**
     * Should convert instants to epoch microseconds and back, also before the epoch.
     */
    @Test
    void convertsEpochMicros() {
        Instant instant = this.accepted();
        assertEquals(instant, RabbitMqAlgorithmTicketHeaders.fromEpochMicros(RabbitMqAlgorithmTicketHeaders.toEpochMicros(instant)));
        assertEquals(Instant.EPOCH.minusNanos(NANOS_PER_MICRO), RabbitMqAlgorithmTicketHeaders.fromEpochMicros(NEGATIVE_MICROS));
    }

    private Instant accepted() {
        return Instant.ofEpochSecond(EPOCH_SECONDS, NANOS_WITH_MICROS);
    }

    private AlgorithmExecutionTicket ticket() {
        Instant accepted = this.accepted();
        return new AlgorithmExecutionTicket(
                new AlgorithmExecutionDescriptor(UUID.randomUUID(), RUNNER_NAME, FACILITIES, VEHICLES, CONTAINERS, DAYS),
                AlgorithmExecutionTimeline.acceptedAt(accepted)
                        .withEntitiesResolvedAt(accepted.plusMillis(ONE_MILLI))
                        .withPayloadSerializedAt(accepted.plusMillis(TWO_MILLIS))
                        .withDispatchedAt(accepted.plusMillis(THREE_MILLIS)));
    }
}
