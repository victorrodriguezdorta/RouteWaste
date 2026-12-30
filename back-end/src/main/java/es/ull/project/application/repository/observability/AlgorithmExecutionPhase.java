package es.ull.project.application.repository.observability;

/**
 * Measured phases of an algorithm execution job.
 *
 * <p>Back-end phases are timed by the back-end itself. Phases prefixed with {@code ALGORITHM_}
 * are reported by the algorithm process in the {@code executionMetrics} object of its JSON
 * output, so the time spent inside the algorithm can be told apart from the overhead of
 * starting it (container, JVM, stdin/stdout transfer).
 */
public enum AlgorithmExecutionPhase {

    /**
     * Loads the selected facilities, vehicles and containers from the repositories.
     */
    RESOLVE_ENTITIES("resolve-entities", null),

    /**
     * Builds the JSON payload sent to the algorithm.
     */
    SERIALIZE_PAYLOAD("serialize-payload", null),

    /**
     * Stores the QUEUED plan before handing the execution to the runner.
     */
    CREATE_PLAN("create-plan", null),

    /**
     * Predicts the daily demand of the selected containers from the population grid (demand worker
     * queue wait, Voronoi assignment, result delivery and container update), only when the
     * execution asks for it.
     */
    PREDICT_DEMAND("predict-demand", null),

    /**
     * From handing the execution to the runner until the runner starts solving it: waiting for a
     * free worker in the RabbitMQ queue, or for a free thread in the Docker runner pool.
     */
    QUEUE_WAIT("queue-wait", null),
    /**
     * Runs the algorithm (wall time seen by the runner: a whole container and JVM with the Docker
     * runner, only parse + solve + serialize in an already running RabbitMQ worker).
     */
    RUN_ALGORITHM("run-algorithm", null),
    /**
     * From the end of the algorithm until the back-end receives its result (result queue).
     */
    DELIVER_RESULT("deliver-result", null),

    /**
     * Transforms and stores the algorithm result.
     */
    PERSIST_RESULT("persist-result", null),

    /**
     * JVM startup of the algorithm process until its main method starts.
     */
    ALGORITHM_JVM_STARTUP("algorithm-jvm-startup", "jvmStartupMillis"),

    /**
     * Reading of the problem JSON from stdin inside the algorithm process.
     */
    ALGORITHM_READ_INPUT("algorithm-read-input", "readInputMillis"),

    /**
     * Parsing of the problem JSON into the algorithm domain.
     */
    ALGORITHM_PARSE("algorithm-parse", "parseMillis"),

    /**
     * Clusterization, greedy routing and monitoring (the algorithm itself).
     */
    ALGORITHM_SOLVE("algorithm-solve", "solveMillis"),

    /**
     * Conversion of the solution into JSON inside the algorithm process.
     */
    ALGORITHM_SERIALIZE("algorithm-serialize", "serializeMillis");

    private static final String ERROR_PHASE_NOT_DEFINED = "Algorithm execution phase is not defined";
    private static final String ERROR_PHASE_INVALID = "Algorithm execution phase is invalid";

    private final String name;
    private final String reportedKey;

    /**
     * Creates a phase.
     *
     * @param name        value used as metric attribute and span name suffix
     * @param reportedKey key inside the algorithm {@code executionMetrics} object, or null
     *                    when the phase is measured by the back-end
     */
    AlgorithmExecutionPhase(String name, String reportedKey) {
        this.name = name;
        this.reportedKey = reportedKey;
    }

    /**
     * Returns the phase name used in metrics and spans.
     *
     * @return kebab-case phase name
     */
    public String getName() {
        return this.name;
    }

    /**
     * Returns the key reported by the algorithm process for this phase.
     *
     * @return key in {@code executionMetrics}, or null when measured by the back-end
     */
    public String getReportedKey() {
        return this.reportedKey;
    }

    /**
     * Tells whether the duration of this phase is reported by the algorithm process.
     *
     * @return true when the algorithm reports this phase
     */
    public boolean isReportedByAlgorithm() {
        return this.reportedKey != null;
    }

    /**
     * Returns the phase that matches the given enum name or phase name.
     *
     * @param stringToCheck enum name (RUN_ALGORITHM) or phase name (run-algorithm)
     * @return matching phase
     */
    public static AlgorithmExecutionPhase fromString(String stringToCheck) {
        if (stringToCheck == null) {
            throw new IllegalArgumentException(ERROR_PHASE_NOT_DEFINED);
        }
        String trimmed = stringToCheck.trim();
        for (AlgorithmExecutionPhase value : values()) {
            if (value.name().equalsIgnoreCase(trimmed) || value.name.equalsIgnoreCase(trimmed)) {
                return value;
            }
        }
        throw new IllegalArgumentException(ERROR_PHASE_INVALID);
    }

    /**
     * Returns the index of the phase with the given name.
     *
     * @param stringToCheck enum name or phase name
     * @return zero-based enum index
     */
    public static int indexOf(String stringToCheck) {
        return fromString(stringToCheck).ordinal();
    }

    /**
     * Checks whether the given string is a valid phase.
     *
     * @param stringToCheck string to validate
     * @return true if the value matches a phase, false otherwise
     */
    public static boolean isValid(String stringToCheck) {
        if (stringToCheck == null) {
            return false;
        }
        String trimmed = stringToCheck.trim();
        for (AlgorithmExecutionPhase value : values()) {
            if (value.name().equalsIgnoreCase(trimmed) || value.name.equalsIgnoreCase(trimmed)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns a deterministic sample phase for tests.
     *
     * @return phase sample
     */
    public static AlgorithmExecutionPhase random() {
        return RUN_ALGORITHM;
    }
}
