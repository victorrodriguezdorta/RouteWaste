/**
 * AlgorithmDemandPredictionCommand
 *
 * Asks the back-end to predict the daily demand of the selected containers from the population
 * grid (discrete Voronoi clipped by a radius) before running the algorithm.
 */
export interface AlgorithmDemandPredictionCommand {
  /** Distance a resident walks to a container, in metres (1-10000). */
  radiusMeters: number;
  /** Samples per side of every 250 m grid cell (1 assigns each cell as a whole, up to 10). */
  cellSubdivisions: number;
  /**
   * Litres generated per inhabitant and day (0-1000), the same for every container: the
   * prediction does not separate waste types (mixed waste, as if nothing were recycled).
   */
  litersPerInhabitantPerDay: number;
}
