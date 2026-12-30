package es.ull.project.application.repository.observability;

import java.time.Instant;

/**
 * Output port that records traces and metrics of algorithm executions, so that execution
 * times can be compared between runs, problem sizes and runner implementations
 * (one Docker container per execution, or long-lived RabbitMQ workers).
 */
public interface AlgorithmExecutionTelemetry {

    /**
     * Starts observing an algorithm execution on the current thread.
     *
     * <p>Executions are observed when their result arrives, which may be on another thread (or
     * after a back-end restart) than the one that accepted them: the observation starts in the
     * past, at {@code startedAt}, and the phases already finished are recorded with
     * {@link AlgorithmExecutionObservation#recordPhase}.
     *
     * @param descriptor plan, runner and size of the problem being solved
     * @param startedAt  time the execution request was accepted
     * @return observation to close when the execution ends
     */
    AlgorithmExecutionObservation startExecution(AlgorithmExecutionDescriptor descriptor, Instant startedAt);
}
