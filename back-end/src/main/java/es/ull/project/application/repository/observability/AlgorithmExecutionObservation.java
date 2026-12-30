package es.ull.project.application.repository.observability;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;

/**
 * One algorithm execution being observed. Must be closed on the thread that started it,
 * which records the total duration (from the acceptance of the request) and its outcome.
 */
public interface AlgorithmExecutionObservation extends AutoCloseable {

    /**
     * Runs an operation as a measured phase of the execution.
     *
     * @param phase     phase being measured
     * @param operation operation to run
     * @param <T>       result type
     * @return the operation result
     */
    <T> T observePhase(AlgorithmExecutionPhase phase, Supplier<T> operation);

    /**
     * Records a phase that already happened, possibly on another thread or process (for instance
     * the time a request waited in the queue, or the time a worker spent solving it).
     * Phases whose end is before their start (clock skew between hosts) are ignored.
     *
     * @param phase phase being recorded
     * @param start time the phase started
     * @param end   time the phase ended
     */
    void recordPhase(AlgorithmExecutionPhase phase, Instant start, Instant end);

    /**
     * Records the duration of a phase measured outside the back-end (by the algorithm process).
     *
     * @param phase    phase reported by the algorithm
     * @param duration measured duration
     */
    void recordReportedPhase(AlgorithmExecutionPhase phase, Duration duration);

    /**
     * Marks the execution as failed.
     *
     * @param cause failure that stopped the execution
     */
    void markFailed(Throwable cause);

    /**
     * Ends the observation, recording the total duration and the outcome.
     */
    @Override
    void close();
}
