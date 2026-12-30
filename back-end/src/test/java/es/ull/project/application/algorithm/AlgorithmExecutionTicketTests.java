package es.ull.project.application.algorithm;

import es.ull.project.application.repository.observability.AlgorithmExecutionDescriptor;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTimeline;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

class AlgorithmExecutionTicketTests {

    private static final String RUNNER_NAME = "rabbitmq";
    private static final long EPOCH_SECONDS = 1_800_000_000L;
    private static final int ONE = 1;
    private static final int TWO = 2;
    private static final int THREE = 3;
    private static final int FOUR = 4;
    private static final int FIVE = 5;

    /**
     * Should add each milestone without losing the previous ones.
     */
    @Test
    void timelineAccumulatesMilestones() {
        Instant accepted = Instant.ofEpochSecond(EPOCH_SECONDS);
        AlgorithmExecutionTimeline timeline = AlgorithmExecutionTimeline.acceptedAt(accepted)
                .withEntitiesResolvedAt(accepted.plusSeconds(ONE))
                .withPayloadSerializedAt(accepted.plusSeconds(TWO))
                .withDispatchedAt(accepted.plusSeconds(THREE));
        assertNull(timeline.algorithmStartedAt());

        AlgorithmExecutionTimeline run = timeline.withAlgorithmRun(accepted.plusSeconds(FOUR), accepted.plusSeconds(FIVE));

        assertEquals(accepted, run.acceptedAt());
        assertEquals(accepted.plusSeconds(ONE), run.entitiesResolvedAt());
        assertEquals(accepted.plusSeconds(TWO), run.payloadSerializedAt());
        assertEquals(accepted.plusSeconds(THREE), run.dispatchedAt());
        assertEquals(accepted.plusSeconds(FOUR), run.algorithmStartedAt());
        assertEquals(accepted.plusSeconds(FIVE), run.algorithmFinishedAt());
    }

    /**
     * Should require the acceptance time, the plan and the timeline.
     */
    @Test
    void rejectsIncompleteValues() {
        AlgorithmExecutionTimeline timeline = AlgorithmExecutionTimeline.acceptedAt(Instant.ofEpochSecond(EPOCH_SECONDS));
        assertThrows(IllegalArgumentException.class, () -> AlgorithmExecutionTimeline.acceptedAt(null));
        assertThrows(IllegalArgumentException.class, () -> new AlgorithmExecutionTicket(null, timeline));
        assertThrows(IllegalArgumentException.class, () -> new AlgorithmExecutionTicket(
                new AlgorithmExecutionDescriptor(null, RUNNER_NAME, ONE, ONE, ONE, ONE), timeline));
        assertThrows(IllegalArgumentException.class, () -> new AlgorithmExecutionTicket(
                new AlgorithmExecutionDescriptor(UUID.randomUUID(), RUNNER_NAME, ONE, ONE, ONE, ONE), null));
    }

    /**
     * Should expose the plan and replace the timeline.
     */
    @Test
    void ticketExposesThePlanAndReplacesTheTimeline() {
        UUID planId = UUID.randomUUID();
        Instant accepted = Instant.ofEpochSecond(EPOCH_SECONDS);
        AlgorithmExecutionTicket ticket = new AlgorithmExecutionTicket(
                new AlgorithmExecutionDescriptor(planId, RUNNER_NAME, ONE, TWO, THREE, ONE),
                AlgorithmExecutionTimeline.acceptedAt(accepted));

        AlgorithmExecutionTicket updated = ticket.withTimeline(ticket.timeline().withDispatchedAt(accepted.plusSeconds(ONE)));

        assertEquals(planId, updated.planId());
        assertEquals(ticket.descriptor(), updated.descriptor());
        assertEquals(accepted.plusSeconds(ONE), updated.timeline().dispatchedAt());
    }
}
