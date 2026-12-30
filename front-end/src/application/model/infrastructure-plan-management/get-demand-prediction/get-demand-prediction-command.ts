import type { UllUUID } from '@ull-tfg/ull-tfg-typescript';

/** Command object for retrieving the daily demand prediction of an infrastructure plan. */
export interface GetDemandPredictionCommand {
  planId: UllUUID;
}
