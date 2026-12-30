package es.ull.project.application.repository.algorithm;

import es.ull.project.application.usecase.algorithm.AlgorithmExecutionTicket;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;

/**
 * Output port that hands an algorithm execution to a runner and returns without waiting for it.
 *
 * <p>The runner reports back through
 * {@link es.ull.project.application.usecase.algorithm.CompleteAlgorithmExecutionUseCase}: when it
 * starts solving ({@code markStarted}), and with the solution ({@code complete}) or the error
 * ({@code fail}). Implementations:
 * <ul>
 *   <li>{@code rabbitmq} (default): publishes the request to a durable queue consumed by
 *       long-lived algorithm workers; results come back through another queue.</li>
 *   <li>{@code docker-image} / {@code docker-compose}: runs one algorithm container per execution
 *       on a bounded thread pool (kept to compare both approaches).</li>
 * </ul>
 */
public interface AlgorithmExecutionDispatcher {

    /**
     * Returns the name of the runner, recorded with every measurement.
     *
     * @return runner name
     */
    String getRunnerName();

    /**
     * Hands the execution to the runner. Returns as soon as the runner has accepted it.
     *
     * @param ticket  execution identity and timeline
     * @param payload algorithm input JSON
     * @throws RuntimeException when the runner cannot accept the execution (broker unreachable,
     *                          pool saturated...); the execution has not started
     */
    void dispatch(AlgorithmExecutionTicket ticket, AlgorithmJsonPayload payload);
}
