import type { InfrastructurePlanRepository } from '@/application/repository/infrastructure-plan-repository';
import type {
  GetDemandPredictionCommand,
  GetDemandPredictionResult,
  GetDemandPredictionUseCase,
} from '@/application/usecase/infrastructure-plan-management/get-demand-prediction/get-demand-prediction-use-case';
import type { DataError, Either } from '@ull-tfg/ull-tfg-typescript';

/**
 * Service implementing the GetDemandPrediction use case.
 */
export class GetDemandPredictionService implements GetDemandPredictionUseCase {
  /** Repository used to query the prediction of a plan. */
  private readonly infrastructurePlanRepository: InfrastructurePlanRepository;

  /**
   * Construct the service with a repository.
   * @param infrastructurePlanRepository Repository used to query the prediction.
   */
  constructor(infrastructurePlanRepository: InfrastructurePlanRepository) {
    this.infrastructurePlanRepository = infrastructurePlanRepository;
  }

  /**
   * Retrieves the demand prediction of a plan.
   * @param command Data containing the plan identifier.
   * @returns Either a DataError or the prediction (null when the plan has none).
   */
  async execute(command: GetDemandPredictionCommand): Promise<Either<DataError, GetDemandPredictionResult>> {
    return this.infrastructurePlanRepository.getDemandPrediction(command);
  }
}
