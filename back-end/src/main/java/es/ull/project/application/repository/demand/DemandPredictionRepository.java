package es.ull.project.application.repository.demand;

import es.ull.project.domain.entity.DemandPrediction;
import java.util.Optional;
import java.util.UUID;

/**
 * Output port that stores the daily demand prediction of each infrastructure plan.
 */
public interface DemandPredictionRepository {

    /**
     * Stores a prediction, replacing the one of the same plan.
     *
     * @param prediction prediction to store
     * @return stored prediction
     */
    DemandPrediction save(DemandPrediction prediction);

    /**
     * Returns the prediction of a plan.
     *
     * @param infrastructurePlanId plan identifier
     * @return prediction, or empty
     */
    Optional<DemandPrediction> findByInfrastructurePlanId(UUID infrastructurePlanId);

    /**
     * Deletes the prediction of a plan, if any.
     *
     * @param infrastructurePlanId plan identifier
     */
    void deleteByInfrastructurePlanId(UUID infrastructurePlanId);
}
