package es.ull.project.application.service.demand;

import es.ull.project.application.repository.demand.DemandPredictionRepository;
import es.ull.project.application.usecase.demand.ReadDemandPredictionUseCase;
import es.ull.project.domain.entity.DemandPrediction;
import java.util.Optional;
import java.util.UUID;

/**
 * Returns the daily demand prediction stored for an infrastructure plan.
 */
public class ReadDemandPredictionService implements ReadDemandPredictionUseCase {

    private static final String ERR_PLAN_NOT_DEFINED = "The infrastructure plan identifier is not defined";

    private final DemandPredictionRepository demandPredictionRepository;

    /**
     * Creates the service.
     *
     * @param demandPredictionRepository repository of predictions
     */
    public ReadDemandPredictionService(DemandPredictionRepository demandPredictionRepository) {
        this.demandPredictionRepository = demandPredictionRepository;
    }

    /**
     * Returns the demand prediction of a plan.
     *
     * @param infrastructurePlanId plan identifier
     * @return prediction, or empty when the plan was executed without one
     */
    @Override
    public Optional<DemandPrediction> findByInfrastructurePlanId(UUID infrastructurePlanId) {
        if (infrastructurePlanId == null) {
            throw new IllegalArgumentException(ERR_PLAN_NOT_DEFINED);
        }
        return this.demandPredictionRepository.findByInfrastructurePlanId(infrastructurePlanId);
    }
}
