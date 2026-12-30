import type { GetDemandPredictionCommand } from '@/application/model/infrastructure-plan-management/get-demand-prediction/get-demand-prediction-command';
import type { GetDemandPredictionResult } from '@/application/model/infrastructure-plan-management/get-demand-prediction/get-demand-prediction-result';
import type { DataError, Either } from '@ull-tfg/ull-tfg-typescript';

/**
 * Use case for obtaining the daily demand prediction (population heatmap and Voronoi regions)
 * computed before the algorithm execution of an infrastructure plan.
 */
export interface GetDemandPredictionUseCase {
  /**
   * Retrieves the demand prediction of a plan.
   * @param command Data containing the plan identifier
   * @returns Either a DataError or the prediction (null when the plan has none)
   */
  execute(command: GetDemandPredictionCommand): Promise<Either<DataError, GetDemandPredictionResult>>;
}

export type { GetDemandPredictionCommand } from '@/application/model/infrastructure-plan-management/get-demand-prediction/get-demand-prediction-command';
export type { GetDemandPredictionResult } from '@/application/model/infrastructure-plan-management/get-demand-prediction/get-demand-prediction-result';
