package es.ull.project.application.usecase.algorithm;

import es.ull.project.application.repository.observability.AlgorithmExecutionDescriptor;
import java.util.UUID;

/**
 * Identifies one algorithm execution while it travels from the request to the result: which plan
 * it computes, which runner solves it, how big it is and when each milestone happened.
 *
 * <p>Runners keep no state between dispatching a request and receiving its result; they hand the
 * ticket back with the result (the RabbitMQ runner carries it in message headers).
 *
 * @param descriptor plan, runner and problem size
 * @param timeline   milestones reached so far
 */
public record AlgorithmExecutionTicket(AlgorithmExecutionDescriptor descriptor, AlgorithmExecutionTimeline timeline) {

    private static final String ERROR_DESCRIPTOR_NOT_DEFINED = "The algorithm execution descriptor is not defined";
    private static final String ERROR_PLAN_NOT_DEFINED = "The algorithm execution plan is not defined";
    private static final String ERROR_TIMELINE_NOT_DEFINED = "The algorithm execution timeline is not defined";

    /**
     * Validates that the ticket identifies a plan and has a timeline.
     */
    public AlgorithmExecutionTicket {
        if (descriptor == null) {
            throw new IllegalArgumentException(ERROR_DESCRIPTOR_NOT_DEFINED);
        }
        if (descriptor.planId() == null) {
            throw new IllegalArgumentException(ERROR_PLAN_NOT_DEFINED);
        }
        if (timeline == null) {
            throw new IllegalArgumentException(ERROR_TIMELINE_NOT_DEFINED);
        }
    }

    /**
     * Returns the plan computed by this execution.
     *
     * @return plan identifier
     */
    public UUID planId() {
        return this.descriptor.planId();
    }

    /**
     * Returns a copy with another timeline.
     *
     * @param newTimeline updated timeline
     * @return updated ticket
     */
    public AlgorithmExecutionTicket withTimeline(AlgorithmExecutionTimeline newTimeline) {
        return new AlgorithmExecutionTicket(this.descriptor, newTimeline);
    }
}
