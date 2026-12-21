package es.ull.project.application.repository.observability;

/**
 * Output port that records traces and metrics of algorithm executions, so that execution
 * times can be compared between runs, problem sizes and runner implementations
 * (docker today, a message broker in the future).
 */
public interface AlgorithmExecutionTelemetry {

    /**
     * Starts observing an algorithm execution on the current thread.
     *
     * @param descriptor size of the problem being solved
     * @return observation to close when the execution ends
     */
    AlgorithmExecutionObservation startExecution(AlgorithmExecutionDescriptor descriptor);
}
