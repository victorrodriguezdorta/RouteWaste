package es.ull.project.adapter.rest.sse;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.ull.project.domain.enumerate.InfrastructurePlanExecutionState;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class InfrastructurePlanExecutionEventPublisherTests {

    private static final String CONNECTED_EVENT = "event:connected";
    private static final String PLAN_UPDATED_EVENT = "event:plan-updated";
    private static final String HEARTBEAT_COMMENT = ":keep-alive";
    private static final String QUEUED = "QUEUED";
    private static final String CLIENT_GONE = "Broken pipe";
    private static final String NO_LINE = "";
    private static final int TWO_EVENTS = 2;

    private InfrastructurePlanExecutionEventPublisher publisher;

    /**
     * Emitter that records what it sends and can be told to fail, as a closed client does.
     */
    private static final class RecordingEmitter extends SseEmitter {

        private final List<String> sent = new ArrayList<>();
        private boolean broken;

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            if (this.broken) {
                throw new IOException(CLIENT_GONE);
            }
            this.sent.add(builder.build().stream()
                    .map(part -> String.valueOf(part.getData()))
                    .collect(Collectors.joining()));
        }
    }

    /**
     * Should build the publisher.
     */
    @BeforeEach
    void setUp() {
        this.publisher = new InfrastructurePlanExecutionEventPublisher(new ObjectMapper());
    }

    /**
     * Should greet new clients and broadcast plan updates, the QUEUED state included.
     */
    @Test
    void broadcastsPlanUpdates() {
        RecordingEmitter emitter = new RecordingEmitter();
        this.publisher.register(emitter);
        UUID planId = UUID.randomUUID();

        this.publisher.publishPlanUpdated(planId, InfrastructurePlanExecutionState.QUEUED, null);

        assertEquals(TWO_EVENTS, emitter.sent.size());
        assertTrue(emitter.sent.get(0).startsWith(CONNECTED_EVENT));
        assertTrue(emitter.sent.get(1).startsWith(PLAN_UPDATED_EVENT));
        assertTrue(emitter.sent.get(1).contains(planId.toString()));
        assertTrue(emitter.sent.get(1).contains(QUEUED));
    }

    /**
     * Should send a comment to every open stream and drop the clients that are gone.
     */
    @Test
    void heartbeatKeepsOpenStreamsAndDropsClosedOnes() {
        RecordingEmitter open = new RecordingEmitter();
        RecordingEmitter closed = new RecordingEmitter();
        this.publisher.register(open);
        this.publisher.register(closed);
        closed.broken = true;

        this.publisher.sendHeartbeat();
        this.publisher.sendHeartbeat();
        closed.broken = false;
        this.publisher.publishPlanUpdated(UUID.randomUUID(), InfrastructurePlanExecutionState.RUNNING, null);

        assertEquals(List.of(CONNECTED_EVENT, HEARTBEAT_COMMENT, HEARTBEAT_COMMENT, PLAN_UPDATED_EVENT), this.firstLines(open));
        assertEquals(List.of(CONNECTED_EVENT), this.firstLines(closed));
    }

    private List<String> firstLines(RecordingEmitter emitter) {
        return emitter.sent.stream().map(event -> event.lines().findFirst().orElse(NO_LINE)).toList();
    }
}
