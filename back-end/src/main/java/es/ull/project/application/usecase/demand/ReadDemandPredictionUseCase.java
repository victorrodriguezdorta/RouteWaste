package es.ull.project.application.usecase.demand;

import es.ull.project.domain.entity.DemandPrediction;
import java.util.Optional;
import java.util.UUID;

/**
 * Input port that returns the daily demand prediction computed for an infrastructure plan.
 */
public interface ReadDemandPredictionUseCase {

    /**
     * Returns the demand prediction of a plan.
     *
     * @param infrastructurePlanId plan identifier
     * @return prediction, or empty when the plan was executed without one
     */
    Optional<DemandPrediction> findByInfrastructurePlanId(UUID infrastructurePlanId);
}
