/**
 * Longitude / latitude pair (GeoJSON order) of a polygon vertex.
 */
export type DemandPredictionCoordinate = [longitude: number, latitude: number];

/**
 * Demand predicted for one container, with the demand it had in the execution request.
 */
export interface DemandPredictionContainer {
  /** Container identifier. */
  containerId: string;
  /** Container name. */
  name: string;
  /**
   * Waste type (enum value, e.g. ORGANIC), only to filter: the prediction treats every container
   * the same.
   */
  wasteType: string | null;
  /** Latitude of the container. */
  latitude: number;
  /** Longitude of the container. */
  longitude: number;
  /** Capacity in litres. */
  capacityLiters: number;
  /** Site (group of co-located containers, whatever their type) the container belongs to. */
  siteIndex: number;
  /** Share of the site demand the container takes (by capacity). */
  capacityShare: number;
  /** Inhabitants assigned to the container. */
  population: number;
  /** Daily demand predicted from the population grid (litres per day). */
  predictedDemandLitersPerDay: number;
  /** Daily demand the container had in the execution request, when known (litres per day). */
  previousDemandLitersPerDay: number | null;
  /**
   * True when the algorithm received the predicted demand of the container in this execution
   * (the container entity itself keeps its demand).
   */
  applied: boolean;
  /** True when the container lies outside the population grid (the execution used its demand). */
  outOfCoverage: boolean;
}

/**
 * Group of co-located containers (whatever their waste type) and its Voronoi region.
 */
export interface DemandPredictionSite {
  /** Site index (referenced by containers and cell assignments). */
  index: number;
  /** Latitude of the site. */
  latitude: number;
  /** Longitude of the site. */
  longitude: number;
  /** Containers of the site. */
  containerIds: string[];
  /** Inhabitants assigned to the site. */
  population: number;
  /** Daily demand of the site (litres per day). */
  dailyDemandLitersPerDay: number;
  /** Grid cells (or sub-cell samples) assigned to the site. */
  assignedCells: number;
  /** Voronoi region of the site clipped by the radius (outer ring, may be empty). */
  polygon: DemandPredictionCoordinate[];
}

/**
 * Share of a grid cell assigned to a site.
 */
export interface DemandPredictionCellAssignment {
  /** Site index. */
  siteIndex: number;
  /** Inhabitants of the cell assigned to that site. */
  population: number;
}

/**
 * Cell of the population grid drawn behind the regions.
 */
export interface DemandPredictionCell {
  /** Cell identifier of the dataset. */
  id: string;
  /** Inhabitants of the cell. */
  population: number;
  /** Centroid longitude. */
  longitude: number;
  /** Centroid latitude. */
  latitude: number;
  /** Outer rings of the cell (one per part). */
  rings: DemandPredictionCoordinate[][];
  /** Sites the cell population was assigned to (empty when out of every radius). */
  assignments: DemandPredictionCellAssignment[];
}

/**
 * Daily demand prediction of an infrastructure plan: population grid, Voronoi regions and, for
 * every container, the demand of the execution request and the predicted one the algorithm used.
 */
export interface DemandPredictionDetail {
  /** Plan whose execution used the prediction. */
  infrastructurePlanId: string;
  /** Time the prediction was received (ISO-8601). */
  predictedAt: string;
  /** Number of containers whose predicted demand the algorithm received. */
  appliedContainers: number;
  /** Name of the population dataset. */
  datasetName: string;
  /** Size of a grid cell in metres. */
  cellSizeMeters: number;
  /** Radius used, in metres. */
  radiusMeters: number;
  /** Samples per side of a cell. */
  cellSubdivisions: number;
  /** Generation rate used, the same for every container (litres per inhabitant and day). */
  litersPerInhabitantPerDay: number;
  /** Inhabitants of the cells drawn. */
  areaPopulation: number;
  /** Inhabitants within the radius of some container. */
  coveredPopulation: number;
  /** Daily demand of every container (litres per day). */
  totalDailyDemandLitersPerDay: number;
  /** Containers of the prediction. */
  containers: DemandPredictionContainer[];
  /** Sites and their Voronoi regions. */
  sites: DemandPredictionSite[];
  /** Grid cells around the containers. */
  cells: DemandPredictionCell[];
}
