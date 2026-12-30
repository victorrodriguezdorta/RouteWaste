/**
 * Container of the prediction document produced by the demand worker
 * (contract/schemas/demand-result.schema.json).
 */
export interface DemandResultContainerJson {
  containerId: string;
  name?: string | null;
  wasteType?: string | null;
  latitude: number;
  longitude: number;
  capacityLiters: number;
  siteIndex: number;
  capacityShare: number;
  population: number;
  dailyDemandLitersPerDay: number;
  outOfCoverage: boolean;
}

/**
 * Site of the prediction document.
 */
export interface DemandResultSiteJson {
  index: number;
  latitude: number;
  longitude: number;
  containerIds: string[];
  population: number;
  dailyDemandLitersPerDay: number;
  assignedCells: number;
  polygon: number[][];
}

/**
 * Grid cell of the prediction document.
 */
export interface DemandResultCellJson {
  id: string;
  population: number;
  longitude: number;
  latitude: number;
  rings: number[][][];
  assignments: number[][];
}

/**
 * Prediction document produced by the demand worker.
 */
export interface DemandResultJson {
  dataset?: { name?: string; cells?: number; population?: number; cellSizeMeters?: number };
  parameters?: { radiusMeters?: number; cellSubdivisions?: number; litersPerInhabitantPerDay?: number };
  summary?: { areaPopulation?: number; coveredPopulation?: number; dailyDemandLitersPerDay?: number };
  containers?: DemandResultContainerJson[];
  sites?: DemandResultSiteJson[];
  cells?: DemandResultCellJson[];
}

/**
 * Demand of one container in the execution request and the predicted one, as stored by the back-end.
 */
export interface ContainerDemandUpdateJson {
  containerId: string;
  previousDailyDemandLitersPerDay: number;
  predictedDailyDemandLitersPerDay: number;
  outOfCoverage: boolean;
  applied: boolean;
}

/**
 * Response of GET /infrastructure-plans/{id}/demand-prediction.
 */
export interface DemandPredictionJsonResponse {
  infrastructurePlanId: string;
  predictedAt: string;
  appliedContainers: number;
  containerUpdates: ContainerDemandUpdateJson[];
  prediction: DemandResultJson;
}
