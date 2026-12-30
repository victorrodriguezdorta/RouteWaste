package es.ull.project.application.repository.algorithm;

import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import java.util.Optional;
import java.util.UUID;

/**
 * Output port that keeps the algorithm input of an execution while something else has to happen
 * before it is dispatched (the daily demand prediction of its containers).
 *
 * <p>It must be durable: the prediction result may arrive after a back-end restart.
 */
public interface PendingAlgorithmExecutionRepository {

    /**
     * Stores the algorithm input of a plan, replacing the previous one.
     *
     * @param infrastructurePlanId plan identifier
     * @param payload              algorithm input JSON
     */
    void save(UUID infrastructurePlanId, AlgorithmJsonPayload payload);

    /**
     * Returns the algorithm input stored for a plan.
     *
     * @param infrastructurePlanId plan identifier
     * @return algorithm input, or empty when it was already dispatched (or never stored)
     */
    Optional<AlgorithmJsonPayload> findByInfrastructurePlanId(UUID infrastructurePlanId);

    /**
     * Deletes the algorithm input stored for a plan, if any.
     *
     * @param infrastructurePlanId plan identifier
     */
    void deleteByInfrastructurePlanId(UUID infrastructurePlanId);
}
