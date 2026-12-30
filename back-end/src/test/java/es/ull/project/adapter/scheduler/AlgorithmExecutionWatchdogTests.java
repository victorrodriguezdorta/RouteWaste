package es.ull.project.adapter.scheduler;

import es.ull.project.application.usecase.algorithm.FailStaleAlgorithmExecutionsUseCase;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.mockito.ArgumentMatchers.any;
import org.mockito.Mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AlgorithmExecutionWatchdogTests {

    private static final String REASON = "The algorithm execution did not finish within 15 minutes";
    private static final String MONGO_DOWN = "MongoDB is down";
    private static final long NOW_EPOCH_SECONDS = 1_800_000_000L;
    private static final long TIMEOUT_MINUTES = 15L;

    @Mock
    private FailStaleAlgorithmExecutionsUseCase failStaleAlgorithmExecutionsUseCase;

    private AlgorithmExecutionWatchdog watchdog;

    /**
     * Should build the watchdog with a fixed clock.
     */
    @BeforeEach
    void setUp() {
        this.watchdog = new AlgorithmExecutionWatchdog(
                this.failStaleAlgorithmExecutionsUseCase,
                Duration.ofMinutes(TIMEOUT_MINUTES),
                Clock.fixed(Instant.ofEpochSecond(NOW_EPOCH_SECONDS), ZoneOffset.UTC));
    }

    /**
     * Should fail the executions accepted more than the timeout ago.
     */
    @Test
    void failsExecutionsOlderThanTheTimeout() {
        this.watchdog.failTimedOutExecutions();

        verify(this.failStaleAlgorithmExecutionsUseCase).failExecutionsAcceptedBefore(
                Instant.ofEpochSecond(NOW_EPOCH_SECONDS).minus(Duration.ofMinutes(TIMEOUT_MINUTES)),
                new InfrastructurePlanFailureReason(REASON));
    }

    /**
     * Should not let an error stop the scheduled task.
     */
    @Test
    void errorsDoNotEscapeTheScheduledTask() {
        when(this.failStaleAlgorithmExecutionsUseCase.failExecutionsAcceptedBefore(any(), any()))
                .thenThrow(new IllegalStateException(MONGO_DOWN));

        this.watchdog.failTimedOutExecutions();
    }
}
