package es.ull.project.application.usecase.algorithm;

import java.time.Instant;

/**
 * Milestones of one algorithm execution, used to measure its phases once it finishes.
 *
 * <p>The execution crosses threads and processes (request thread, message broker, worker,
 * result listener), so instead of keeping an open measurement the timeline travels with the
 * execution and the phases are computed at the end:
 * <ul>
 *   <li>resolve-entities: {@code acceptedAt} → {@code entitiesResolvedAt}</li>
 *   <li>serialize-payload: {@code entitiesResolvedAt} → {@code payloadSerializedAt}</li>
 *   <li>create-plan: {@code payloadSerializedAt} → {@code demandRequestedAt} (or {@code dispatchedAt}
 *       without demand prediction)</li>
 *   <li>predict-demand: {@code demandRequestedAt} → {@code dispatchedAt} (only with demand prediction)</li>
 *   <li>queue-wait: {@code dispatchedAt} → {@code algorithmStartedAt}</li>
 *   <li>run-algorithm: {@code algorithmStartedAt} → {@code algorithmFinishedAt}</li>
 *   <li>deliver-result: {@code algorithmFinishedAt} → reception of the result</li>
 * </ul>
 * Milestones not reached yet (or unknown) are null.
 *
 * @param acceptedAt          the execution request was accepted
 * @param entitiesResolvedAt  facilities, vehicles and containers were loaded
 * @param payloadSerializedAt the algorithm input JSON was built
 * @param dispatchedAt        the request was handed to the algorithm runner
 * @param algorithmStartedAt  the algorithm runner started solving
 * @param algorithmFinishedAt the algorithm runner finished solving
 * @param demandRequestedAt   the daily demand prediction was requested (null without prediction)
 */
public record AlgorithmExecutionTimeline(
        Instant acceptedAt,
        Instant entitiesResolvedAt,
        Instant payloadSerializedAt,
        Instant dispatchedAt,
        Instant algorithmStartedAt,
        Instant algorithmFinishedAt,
        Instant demandRequestedAt) {

    private static final String ERROR_ACCEPTED_AT_NOT_DEFINED = "The execution acceptance time is not defined";

    /**
     * Validates that the acceptance time, start of every measurement, is known.
     */
    public AlgorithmExecutionTimeline {
        if (acceptedAt == null) {
            throw new IllegalArgumentException(ERROR_ACCEPTED_AT_NOT_DEFINED);
        }
    }

    /**
     * Creates a timeline of an execution without demand prediction.
     *
     * @param acceptedAt          the execution request was accepted
     * @param entitiesResolvedAt  facilities, vehicles and containers were loaded
     * @param payloadSerializedAt the algorithm input JSON was built
     * @param dispatchedAt        the request was handed to the algorithm runner
     * @param algorithmStartedAt  the algorithm runner started solving
     * @param algorithmFinishedAt the algorithm runner finished solving
     */
    public AlgorithmExecutionTimeline(
            Instant acceptedAt,
            Instant entitiesResolvedAt,
            Instant payloadSerializedAt,
            Instant dispatchedAt,
            Instant algorithmStartedAt,
            Instant algorithmFinishedAt) {
        this(acceptedAt, entitiesResolvedAt, payloadSerializedAt, dispatchedAt, algorithmStartedAt,
                algorithmFinishedAt, null);
    }

    /**
     * Creates a timeline that only knows when the request was accepted.
     *
     * @param acceptedAt acceptance time
     * @return timeline
     */
    public static AlgorithmExecutionTimeline acceptedAt(Instant acceptedAt) {
        return new AlgorithmExecutionTimeline(acceptedAt, null, null, null, null, null, null);
    }

    /**
     * Returns a copy with the time the entities were resolved.
     *
     * @param instant milestone time
     * @return updated timeline
     */
    public AlgorithmExecutionTimeline withEntitiesResolvedAt(Instant instant) {
        return new AlgorithmExecutionTimeline(this.acceptedAt, instant, this.payloadSerializedAt,
                this.dispatchedAt, this.algorithmStartedAt, this.algorithmFinishedAt, this.demandRequestedAt);
    }

    /**
     * Returns a copy with the time the payload was serialized.
     *
     * @param instant milestone time
     * @return updated timeline
     */
    public AlgorithmExecutionTimeline withPayloadSerializedAt(Instant instant) {
        return new AlgorithmExecutionTimeline(this.acceptedAt, this.entitiesResolvedAt, instant,
                this.dispatchedAt, this.algorithmStartedAt, this.algorithmFinishedAt, this.demandRequestedAt);
    }

    /**
     * Returns a copy with the time the request was dispatched to the runner.
     *
     * @param instant milestone time
     * @return updated timeline
     */
    public AlgorithmExecutionTimeline withDispatchedAt(Instant instant) {
        return new AlgorithmExecutionTimeline(this.acceptedAt, this.entitiesResolvedAt, this.payloadSerializedAt,
                instant, this.algorithmStartedAt, this.algorithmFinishedAt, this.demandRequestedAt);
    }

    /**
     * Returns a copy with the times the runner started and finished solving.
     *
     * @param startedAt  time the algorithm started
     * @param finishedAt time the algorithm finished
     * @return updated timeline
     */
    public AlgorithmExecutionTimeline withAlgorithmRun(Instant startedAt, Instant finishedAt) {
        return new AlgorithmExecutionTimeline(this.acceptedAt, this.entitiesResolvedAt, this.payloadSerializedAt,
                this.dispatchedAt, startedAt, finishedAt, this.demandRequestedAt);
    }

    /**
     * Returns a copy with the time the daily demand prediction was requested.
     *
     * @param instant milestone time
     * @return updated timeline
     */
    public AlgorithmExecutionTimeline withDemandRequestedAt(Instant instant) {
        return new AlgorithmExecutionTimeline(this.acceptedAt, this.entitiesResolvedAt, this.payloadSerializedAt,
                this.dispatchedAt, this.algorithmStartedAt, this.algorithmFinishedAt, instant);
    }
}
