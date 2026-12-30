package es.ull.project.adapter.messaging.rabbitmq;

import es.ull.project.application.repository.observability.AlgorithmExecutionDescriptor;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTimeline;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.springframework.amqp.core.MessageProperties;

/**
 * Writes an {@link AlgorithmExecutionTicket} into message headers and reads it back.
 *
 * <p>The worker copies the request headers into its results, so the back-end gets the ticket back
 * without storing anything while the request waits in the queue. Times are sent as microseconds
 * since the epoch.
 */
public final class RabbitMqAlgorithmTicketHeaders {

    private static final long MICROS_PER_SECOND = 1_000_000L;
    private static final long NANOS_PER_MICRO = 1_000L;
    private static final int NO_ITEMS = 0;
    private static final String UNKNOWN_RUNNER = "unknown";
    private static final String ERR_PLAN_ID_MISSING = "The message does not identify an infrastructure plan";
    private static final String UTILITY_CLASS_INSTANTIATION = "This is a utility class and cannot be instantiated.";

    /**
     * Prevents instantiation of this utility class.
     */
    private RabbitMqAlgorithmTicketHeaders() {
        throw new UnsupportedOperationException(UTILITY_CLASS_INSTANTIATION);
    }

    /**
     * Writes the ticket as headers of an outgoing message.
     *
     * @param ticket     execution identity and timeline
     * @param properties properties of the outgoing message
     */
    public static void write(AlgorithmExecutionTicket ticket, MessageProperties properties) {
        AlgorithmExecutionDescriptor descriptor = ticket.descriptor();
        AlgorithmExecutionTimeline timeline = ticket.timeline();
        properties.setHeader(RabbitMqAlgorithmTopology.HEADER_PLAN_ID, descriptor.planId().toString());
        properties.setHeader(RabbitMqAlgorithmTopology.HEADER_RUNNER, descriptor.runnerName());
        properties.setHeader(RabbitMqAlgorithmTopology.HEADER_FACILITIES, descriptor.facilityCount());
        properties.setHeader(RabbitMqAlgorithmTopology.HEADER_VEHICLES, descriptor.vehicleCount());
        properties.setHeader(RabbitMqAlgorithmTopology.HEADER_CONTAINERS, descriptor.containerCount());
        properties.setHeader(RabbitMqAlgorithmTopology.HEADER_DAYS, descriptor.numberOfDays());
        writeInstant(properties, RabbitMqAlgorithmTopology.HEADER_ACCEPTED_AT, timeline.acceptedAt());
        writeInstant(properties, RabbitMqAlgorithmTopology.HEADER_ENTITIES_RESOLVED_AT, timeline.entitiesResolvedAt());
        writeInstant(properties, RabbitMqAlgorithmTopology.HEADER_PAYLOAD_SERIALIZED_AT, timeline.payloadSerializedAt());
        writeInstant(properties, RabbitMqAlgorithmTopology.HEADER_DISPATCHED_AT, timeline.dispatchedAt());
        writeInstant(properties, RabbitMqAlgorithmTopology.HEADER_DEMAND_REQUESTED_AT, timeline.demandRequestedAt());
    }

    /**
     * Reads the ticket from the headers of a request or result message.
     *
     * @param properties properties of the received message
     * @param receivedAt time to use as acceptance time when the header is missing
     * @return ticket
     * @throws IllegalArgumentException when the message does not identify a plan
     */
    public static AlgorithmExecutionTicket read(MessageProperties properties, Instant receivedAt) {
        Map<String, Object> headers = properties.getHeaders();
        UUID planId = planId(properties);
        AlgorithmExecutionDescriptor descriptor = new AlgorithmExecutionDescriptor(
                planId,
                text(headers, RabbitMqAlgorithmTopology.HEADER_RUNNER, UNKNOWN_RUNNER),
                number(headers, RabbitMqAlgorithmTopology.HEADER_FACILITIES),
                number(headers, RabbitMqAlgorithmTopology.HEADER_VEHICLES),
                number(headers, RabbitMqAlgorithmTopology.HEADER_CONTAINERS),
                number(headers, RabbitMqAlgorithmTopology.HEADER_DAYS));
        Instant acceptedAt = instant(headers, RabbitMqAlgorithmTopology.HEADER_ACCEPTED_AT);
        AlgorithmExecutionTimeline timeline = new AlgorithmExecutionTimeline(
                acceptedAt != null ? acceptedAt : receivedAt,
                instant(headers, RabbitMqAlgorithmTopology.HEADER_ENTITIES_RESOLVED_AT),
                instant(headers, RabbitMqAlgorithmTopology.HEADER_PAYLOAD_SERIALIZED_AT),
                instant(headers, RabbitMqAlgorithmTopology.HEADER_DISPATCHED_AT),
                instant(headers, RabbitMqAlgorithmTopology.HEADER_ALGORITHM_STARTED_AT),
                instant(headers, RabbitMqAlgorithmTopology.HEADER_ALGORITHM_FINISHED_AT),
                instant(headers, RabbitMqAlgorithmTopology.HEADER_DEMAND_REQUESTED_AT));
        return new AlgorithmExecutionTicket(descriptor, timeline);
    }

    /**
     * Returns the plan a message belongs to: its correlation id, or the plan header.
     *
     * @param properties message properties
     * @return plan identifier
     * @throws IllegalArgumentException when neither identifies a plan
     */
    public static UUID planId(MessageProperties properties) {
        String raw = properties.getCorrelationId();
        if (raw == null || raw.isBlank()) {
            raw = text(properties.getHeaders(), RabbitMqAlgorithmTopology.HEADER_PLAN_ID, null);
        }
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(ERR_PLAN_ID_MISSING);
        }
        return UUID.fromString(raw.trim());
    }

    /**
     * Converts an instant into microseconds since the epoch.
     *
     * @param instant instant
     * @return microseconds since the epoch
     */
    static long toEpochMicros(Instant instant) {
        return ChronoUnit.MICROS.between(Instant.EPOCH, instant);
    }

    /**
     * Converts microseconds since the epoch into an instant.
     *
     * @param epochMicros microseconds since the epoch
     * @return instant
     */
    static Instant fromEpochMicros(long epochMicros) {
        return Instant.ofEpochSecond(
                Math.floorDiv(epochMicros, MICROS_PER_SECOND),
                Math.floorMod(epochMicros, MICROS_PER_SECOND) * NANOS_PER_MICRO);
    }

    private static void writeInstant(MessageProperties properties, String header, Instant instant) {
        if (instant != null) {
            properties.setHeader(header, toEpochMicros(instant));
        }
    }

    private static Instant instant(Map<String, Object> headers, String header) {
        Object value = headers.get(header);
        if (value instanceof Number number) {
            return fromEpochMicros(number.longValue());
        }
        if (value != null) {
            try {
                return fromEpochMicros(Long.parseLong(value.toString().trim()));
            } catch (NumberFormatException exception) {
                return null;
            }
        }
        return null;
    }

    private static int number(Map<String, Object> headers, String header) {
        Object value = headers.get(header);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value != null) {
            try {
                return Integer.parseInt(value.toString().trim());
            } catch (NumberFormatException exception) {
                return NO_ITEMS;
            }
        }
        return NO_ITEMS;
    }

    private static String text(Map<String, Object> headers, String header, String defaultValue) {
        Object value = headers.get(header);
        return value == null || value.toString().isBlank() ? defaultValue : value.toString();
    }
}
