package es.ull.project.adapter.memory;

import es.ull.project.application.repository.algorithm.PendingAlgorithmExecutionRepository;
import es.ull.project.domain.valueobject.algorithm.AlgorithmJsonPayload;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory repository of the algorithm inputs waiting for a demand prediction (profile
 * {@code memory} and tests; not durable).
 */
public class InMemoryPendingAlgorithmExecutionRepository implements PendingAlgorithmExecutionRepository {

    private final Map<UUID, AlgorithmJsonPayload> store = new ConcurrentHashMap<>();

    /**
     * Stores the algorithm input of a plan, replacing the previous one.
     *
     * @param infrastructurePlanId plan identifier
     * @param payload              algorithm input JSON
     */
    @Override
    public void save(UUID infrastructurePlanId, AlgorithmJsonPayload payload) {
        this.store.put(infrastructurePlanId, payload);
    }

    /**
     * Returns the algorithm input stored for a plan.
     *
     * @param infrastructurePlanId plan identifier
     * @return algorithm input, or empty
     */
    @Override
    public Optional<AlgorithmJsonPayload> findByInfrastructurePlanId(UUID infrastructurePlanId) {
        return Optional.ofNullable(this.store.get(infrastructurePlanId));
    }

    /**
     * Deletes the algorithm input stored for a plan, if any.
     *
     * @param infrastructurePlanId plan identifier
     */
    @Override
    public void deleteByInfrastructurePlanId(UUID infrastructurePlanId) {
        this.store.remove(infrastructurePlanId);
    }
}
