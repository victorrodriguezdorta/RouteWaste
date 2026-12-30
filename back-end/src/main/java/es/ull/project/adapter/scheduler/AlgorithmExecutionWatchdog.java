package es.ull.project.adapter.scheduler;

import es.ull.project.application.usecase.algorithm.FailStaleAlgorithmExecutionsUseCase;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically fails algorithm executions that have been queued or running for longer than
 * {@code algorithm.execution.timeout} (15 minutes by default), so a lost execution never leaves
 * its plan "in progress" forever. A result that arrives later is ignored.
 */
@Component
public class AlgorithmExecutionWatchdog {

    private static final Logger logger = LoggerFactory.getLogger(AlgorithmExecutionWatchdog.class);
    private static final String TIMEOUT_REASON_PREFIX = "The algorithm execution did not finish within ";
    private static final String TIMEOUT_REASON_SUFFIX = " minutes";
    private static final int NONE = 0;

    private final FailStaleAlgorithmExecutionsUseCase failStaleAlgorithmExecutionsUseCase;
    private final Duration timeout;
    private final Clock clock;

    /**
     * Creates the watchdog.
     *
     * @param failStaleAlgorithmExecutionsUseCase fails the stale executions
     * @param timeout                             maximum duration of an execution
     * @param algorithmExecutionClock             source of the current time
     */
    public AlgorithmExecutionWatchdog(
            FailStaleAlgorithmExecutionsUseCase failStaleAlgorithmExecutionsUseCase,
            @Value("${algorithm.execution.timeout:15m}") Duration timeout,
            Clock algorithmExecutionClock) {
        this.failStaleAlgorithmExecutionsUseCase = failStaleAlgorithmExecutionsUseCase;
        this.timeout = timeout;
        this.clock = algorithmExecutionClock;
    }

    /**
     * Fails the executions accepted more than {@code timeout} ago that are still in progress.
     */
    @Scheduled(
            fixedDelayString = "${algorithm.execution.watchdog-interval:60s}",
            initialDelayString = "${algorithm.execution.watchdog-interval:60s}")
    public void failTimedOutExecutions() {
        try {
            int failed = this.failStaleAlgorithmExecutionsUseCase.failExecutionsAcceptedBefore(
                    this.clock.instant().minus(this.timeout),
                    new InfrastructurePlanFailureReason(TIMEOUT_REASON_PREFIX + this.timeout.toMinutes() + TIMEOUT_REASON_SUFFIX));
            if (failed > NONE) {
                logger.warn("{} algorithm execution(s) timed out", failed);
            }
        } catch (RuntimeException exception) {
            logger.warn("Algorithm execution watchdog failed: {}", exception.getMessage());
        }
    }
}
