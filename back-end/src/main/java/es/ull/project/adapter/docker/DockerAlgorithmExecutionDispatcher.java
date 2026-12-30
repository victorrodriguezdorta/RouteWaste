package es.ull.project.adapter.docker;

import es.ull.project.application.repository.algorithm.AlgorithmExecutionDispatcher;
import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.application.usecase.algorithm.CompleteAlgorithmExecutionUseCase;
import es.ull.project.application.usecase.algorithm.FailStaleAlgorithmExecutionsUseCase;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import es.ull.project.domain.valueobject.infrastructureplan.InfrastructurePlanFailureReason;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Runner {@code docker-image} / {@code docker-compose}, only used when explicitly requested
 * ({@code algorithm.runner=docker}) to compare it with the RabbitMQ workers: runs one algorithm
 * container per execution on a bounded thread pool of the back-end.
 *
 * <p>Executions waiting for a thread live in the memory of the back-end, so they are lost if it
 * restarts; on start-up their plans are failed instead of staying in progress forever.
 */
@Component
@ConditionalOnProperty(prefix = "algorithm", name = "runner", havingValue = "docker")
public class DockerAlgorithmExecutionDispatcher implements AlgorithmExecutionDispatcher {

    /** Name of the thread pool bean that runs the containers. */
    public static final String EXECUTOR_BEAN_NAME = "dockerAlgorithmExecutor";

    private static final Logger logger = LoggerFactory.getLogger(DockerAlgorithmExecutionDispatcher.class);
    private static final String ALGORITHM_FAILURE_PREFIX = "Algorithm execution failed: ";
    private static final String RESTART_FAILURE_REASON =
            "The back-end restarted while the execution was in progress (Docker runner)";

    private final AlgorithmDockerRunner runner;
    private final CompleteAlgorithmExecutionUseCase completeAlgorithmExecutionUseCase;
    private final FailStaleAlgorithmExecutionsUseCase failStaleAlgorithmExecutionsUseCase;
    private final Executor executor;
    private final Clock clock;

    /**
     * Creates the dispatcher.
     *
     * @param runner                              runs the algorithm container
     * @param completeAlgorithmExecutionUseCase   applies the outcome of each execution
     * @param failStaleAlgorithmExecutionsUseCase fails executions lost by a restart
     * @param executor                            bounded pool running the containers
     * @param algorithmExecutionClock             clock for the execution milestones
     */
    public DockerAlgorithmExecutionDispatcher(
            AlgorithmDockerRunner runner,
            CompleteAlgorithmExecutionUseCase completeAlgorithmExecutionUseCase,
            FailStaleAlgorithmExecutionsUseCase failStaleAlgorithmExecutionsUseCase,
            @Qualifier(EXECUTOR_BEAN_NAME) Executor executor,
            Clock algorithmExecutionClock) {
        this.runner = runner;
        this.completeAlgorithmExecutionUseCase = completeAlgorithmExecutionUseCase;
        this.failStaleAlgorithmExecutionsUseCase = failStaleAlgorithmExecutionsUseCase;
        this.executor = executor;
        this.clock = algorithmExecutionClock;
    }

    /**
     * Returns the runner name ({@code docker-image} in Docker, {@code docker-compose} locally).
     *
     * @return runner name
     */
    @Override
    public String getRunnerName() {
        return this.runner.getRunnerName();
    }

    /**
     * Queues the execution on the pool. Throws {@link java.util.concurrent.RejectedExecutionException}
     * when the pool queue is full.
     *
     * @param ticket  execution identity and timeline
     * @param payload algorithm input JSON
     */
    @Override
    public void dispatch(AlgorithmExecutionTicket ticket, AlgorithmJsonPayload payload) {
        this.executor.execute(() -> this.run(ticket, payload));
    }

    /**
     * Fails the plans left in progress by a previous run of the back-end: with this runner their
     * executions only existed in its memory.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void failExecutionsInterruptedByRestart() {
        int failed = this.failStaleAlgorithmExecutionsUseCase.failExecutionsAcceptedBefore(
                this.clock.instant(), new InfrastructurePlanFailureReason(RESTART_FAILURE_REASON));
        if (failed > 0) {
            logger.warn("{} algorithm execution(s) interrupted by the back-end restart were failed", failed);
        }
    }

    /**
     * Runs one execution on a pool thread and reports its outcome.
     *
     * @param ticket  execution identity and timeline
     * @param payload algorithm input JSON
     */
    private void run(AlgorithmExecutionTicket ticket, AlgorithmJsonPayload payload) {
        try {
            this.completeAlgorithmExecutionUseCase.markStarted(ticket.planId());
        } catch (RuntimeException exception) {
            logger.warn("Could not mark plan {} as RUNNING: {}", ticket.planId(), exception.getMessage());
        }
        Instant startedAt = this.clock.instant();
        String output;
        try {
            output = this.runner.run(payload.getJson());
        } catch (RuntimeException exception) {
            AlgorithmExecutionTicket failed = ticket.withTimeline(
                    ticket.timeline().withAlgorithmRun(startedAt, this.clock.instant()));
            String detail = exception.getMessage() != null ? exception.getMessage() : exception.getClass().getSimpleName();
            this.report(() -> this.completeAlgorithmExecutionUseCase.fail(
                    failed, new InfrastructurePlanFailureReason(ALGORITHM_FAILURE_PREFIX + detail)), ticket);
            return;
        }
        AlgorithmExecutionTicket finished = ticket.withTimeline(
                ticket.timeline().withAlgorithmRun(startedAt, this.clock.instant()));
        this.report(() -> this.completeAlgorithmExecutionUseCase.complete(finished, new AlgorithmJsonPayload(output)),
                ticket);
    }

    /**
     * Reports an outcome, logging errors: there is nobody to retry it (the watchdog fails the plan).
     *
     * @param outcome report to run
     * @param ticket  execution being reported
     */
    private void report(Runnable outcome, AlgorithmExecutionTicket ticket) {
        try {
            outcome.run();
        } catch (RuntimeException exception) {
            logger.error("Could not report the outcome of plan {}", ticket.planId(), exception);
        }
    }
}
