package es.ull.project.adapter.docker;

import es.ull.project.application.exception.AlgorithmExecutionException;
import es.ull.project.application.repository.observability.AlgorithmExecutionDescriptor;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTimeline;
import es.ull.project.application.usecase.algorithm.CompleteAlgorithmExecutionUseCase;
import es.ull.project.application.usecase.algorithm.FailStaleAlgorithmExecutionsUseCase;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import org.mockito.InOrder;
import org.mockito.Mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DockerAlgorithmExecutionDispatcherTests {

    private static final String RUNNER_NAME = "docker-image";
    private static final String PAYLOAD = "{\"facilitiesWithVehicles\":[]}";
    private static final String SOLUTION = "{\"clusters\":[]}";
    private static final String CONTAINER_ERROR = "The algorithm container did not finish within PT10M";
    private static final String FAILURE_PREFIX = "Algorithm execution failed: ";
    private static final String RESTART_REASON = "The back-end restarted while the execution was in progress (Docker runner)";
    private static final String MONGO_DOWN = "MongoDB is down";
    private static final long NOW_EPOCH_SECONDS = 1_800_000_000L;
    private static final int ONE = 1;

    @Mock
    private AlgorithmDockerRunner runner;

    @Mock
    private CompleteAlgorithmExecutionUseCase completeAlgorithmExecutionUseCase;

    @Mock
    private FailStaleAlgorithmExecutionsUseCase failStaleAlgorithmExecutionsUseCase;

    private DockerAlgorithmExecutionDispatcher dispatcher;

    /**
     * Should run the executions on the calling thread, so the outcome is checked synchronously.
     */
    @BeforeEach
    void setUp() {
        this.dispatcher = new DockerAlgorithmExecutionDispatcher(
                this.runner,
                this.completeAlgorithmExecutionUseCase,
                this.failStaleAlgorithmExecutionsUseCase,
                Runnable::run,
                Clock.fixed(Instant.ofEpochSecond(NOW_EPOCH_SECONDS), ZoneOffset.UTC));
    }

    /**
     * Should mark the plan as running, run the container and complete the plan with its output.
     */
    @Test
    void dispatchRunsTheContainerAndCompletesThePlan() {
        AlgorithmExecutionTicket ticket = this.ticket();
        when(this.runner.run(PAYLOAD)).thenReturn(SOLUTION);

        this.dispatcher.dispatch(ticket, new AlgorithmJsonPayload(PAYLOAD));

        InOrder order = inOrder(this.completeAlgorithmExecutionUseCase, this.runner);
        order.verify(this.completeAlgorithmExecutionUseCase).markStarted(ticket.planId());
        order.verify(this.runner).run(PAYLOAD);
        ArgumentCaptor<AlgorithmExecutionTicket> finished = ArgumentCaptor.forClass(AlgorithmExecutionTicket.class);
        order.verify(this.completeAlgorithmExecutionUseCase).complete(finished.capture(), eq(new AlgorithmJsonPayload(SOLUTION)));
        assertNotNull(finished.getValue().timeline().algorithmStartedAt());
        assertNotNull(finished.getValue().timeline().algorithmFinishedAt());
    }

    /**
     * Should fail the plan when the container fails.
     */
    @Test
    void containerFailureFailsThePlan() {
        when(this.runner.run(PAYLOAD)).thenThrow(new AlgorithmExecutionException(CONTAINER_ERROR));

        this.dispatcher.dispatch(this.ticket(), new AlgorithmJsonPayload(PAYLOAD));

        verify(this.completeAlgorithmExecutionUseCase)
                .fail(any(), eq(new InfrastructurePlanFailureReason(FAILURE_PREFIX + CONTAINER_ERROR)));
    }

    /**
     * Should keep running the container when the plan cannot be marked as running, and swallow
     * reporting errors (there is nobody to retry them).
     */
    @Test
    void reportingErrorsDoNotEscapeThePoolThread() {
        doThrow(new IllegalStateException(MONGO_DOWN)).when(this.completeAlgorithmExecutionUseCase).markStarted(any());
        doThrow(new IllegalStateException(MONGO_DOWN)).when(this.completeAlgorithmExecutionUseCase).complete(any(), any());
        when(this.runner.run(PAYLOAD)).thenReturn(SOLUTION);

        this.dispatcher.dispatch(this.ticket(), new AlgorithmJsonPayload(PAYLOAD));

        verify(this.runner).run(PAYLOAD);
    }

    /**
     * Should fail every execution left in progress by a previous run of the back-end.
     */
    @Test
    void startupFailsExecutionsInterruptedByARestart() {
        this.dispatcher.failExecutionsInterruptedByRestart();

        ArgumentCaptor<Instant> threshold = ArgumentCaptor.forClass(Instant.class);
        verify(this.failStaleAlgorithmExecutionsUseCase)
                .failExecutionsAcceptedBefore(threshold.capture(), eq(new InfrastructurePlanFailureReason(RESTART_REASON)));
        assertEquals(Instant.ofEpochSecond(NOW_EPOCH_SECONDS), threshold.getValue());
    }

    /**
     * Should take the runner name from the container runner.
     */
    @Test
    void runnerNameComesFromTheContainerRunner() {
        when(this.runner.getRunnerName()).thenReturn(RUNNER_NAME);

        assertEquals(RUNNER_NAME, this.dispatcher.getRunnerName());
    }

    private AlgorithmExecutionTicket ticket() {
        return new AlgorithmExecutionTicket(
                new AlgorithmExecutionDescriptor(UUID.randomUUID(), RUNNER_NAME, ONE, ONE, ONE, ONE),
                AlgorithmExecutionTimeline.acceptedAt(Instant.ofEpochSecond(NOW_EPOCH_SECONDS)));
    }
}
