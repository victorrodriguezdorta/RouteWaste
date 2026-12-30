package es.ull.project.adapter.memory;

import es.ull.project.application.repository.demand.DemandPredictionRepository;
import es.ull.project.domain.entity.DemandPrediction;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory repository of demand predictions (profile {@code memory} and tests).
 */
public class InMemoryDemandPredictionRepository implements DemandPredictionRepository {

    private final Map<UUID, DemandPrediction> store = new ConcurrentHashMap<>();

    /**
     * Stores a prediction, replacing the one of the same plan.
     *
     * @param prediction prediction to store
     * @return stored prediction
     */
    @Override
    public DemandPrediction save(DemandPrediction prediction) {
        this.store.put(prediction.getInfrastructurePlanId(), prediction);
        return prediction;
    }

    /**
     * Returns the prediction of a plan.
     *
     * @param infrastructurePlanId plan identifier
     * @return prediction, or empty
     */
    @Override
    public Optional<DemandPrediction> findByInfrastructurePlanId(UUID infrastructurePlanId) {
        return Optional.ofNullable(this.store.get(infrastructurePlanId));
    }

    /**
     * Deletes the prediction of a plan, if any.
     *
     * @param infrastructurePlanId plan identifier
     */
    @Override
    public void deleteByInfrastructurePlanId(UUID infrastructurePlanId) {
        this.store.remove(infrastructurePlanId);
    }
}
