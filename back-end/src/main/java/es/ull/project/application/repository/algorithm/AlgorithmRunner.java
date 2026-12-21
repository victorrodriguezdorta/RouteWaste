package es.ull.project.application.repository.algorithm;

/**
 * AlgorithmRunner
 *
 * Defines the contract required to execute the external algorithm process and
 * retrieve the JSON produced by it.
 */
public interface AlgorithmRunner {

    /**
     * Name used when the runner does not identify itself.
     */
    String UNKNOWN_RUNNER_NAME = "unknown";

    /**
     * Identifies how the algorithm is run (e.g. docker-image, docker-compose), so telemetry
     * can compare execution times between runner implementations.
     *
     * @return short runner name
     */
    default String getRunnerName() {
        return UNKNOWN_RUNNER_NAME;
    }

    /**
     * Executes the external algorithm with the provided processed JSON payload.
     *
     * @param processedJson JSON payload that will be passed to the algorithm
     * @return raw JSON returned by the algorithm process
     */
    String run(String processedJson);
}
