package es.ull.project.application.repository.observability;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * One algorithm execution being observed. Must be closed on the thread that started it,
 * which records the total duration and its outcome.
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
