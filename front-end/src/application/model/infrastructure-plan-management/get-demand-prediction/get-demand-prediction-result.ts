import type { DemandPredictionDetail } from '@/domain/read-model/demand-prediction';

/** Result of the use case: the prediction, or null when the plan was executed without one. */
export interface GetDemandPredictionResult {
  prediction: DemandPredictionDetail | null;
}
