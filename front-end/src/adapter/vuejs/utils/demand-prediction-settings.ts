import type { AlgorithmDemandPredictionCommand } from '@/application/model/algorithm-management/create-algorithm/algorithm-demand-prediction-command';

/**
 * Daily demand prediction options of the execute-algorithm stepper (step 3).
 */
export interface DemandPredictionSettings {
  /** Whether the demand of the containers is predicted before running the algorithm. */
  enabled: boolean;
  /** Distance a resident walks to a container, in metres. */
  radiusMeters: number;
  /** Samples per side of every grid cell (1 = whole cells). */
  cellSubdivisions: number;
  /** Litres generated per inhabitant and day, the same for every container. */
  litersPerInhabitantPerDay: number;
}

/** Smallest radius accepted by the back-end, in metres. */
export const DEMAND_RADIUS_MIN_METERS = 1;
/** Largest radius accepted by the back-end, in metres. */
export const DEMAND_RADIUS_MAX_METERS = 10000;
/** Radius proposed by default, in metres (a bit more than one 250 m grid cell). */
export const DEFAULT_DEMAND_RADIUS_METERS = 300;
/** Smallest number of samples per side of a cell. */
export const DEMAND_CELL_SUBDIVISIONS_MIN = 1;
/** Largest number of samples per side of a cell. */
export const DEMAND_CELL_SUBDIVISIONS_MAX = 10;
/** Smallest generation rate accepted by the back-end (litres per inhabitant and day). */
export const DEMAND_RATE_MIN = 0;
/** Largest generation rate accepted by the back-end (litres per inhabitant and day). */
export const DEMAND_RATE_MAX = 1000;

/**
 * Generation rate used when no other is given, in litres per inhabitant and day: the mixed waste
 * of one inhabitant (residual 4.0 + packaging 1.6 + paper and cardboard 0.9 + organic 0.5 +
 * glass 0.2), as the prediction treats every container the same, as if nothing were recycled.
 */
export const DEFAULT_LITERS_PER_INHABITANT_PER_DAY = 7.2;

/**
 * Returns the default options: prediction disabled, 300 m, whole cells and the default rate.
 */
export function defaultDemandPredictionSettings(): DemandPredictionSettings {
  return {
    enabled: false,
    radiusMeters: DEFAULT_DEMAND_RADIUS_METERS,
    cellSubdivisions: DEMAND_CELL_SUBDIVISIONS_MIN,
    litersPerInhabitantPerDay: DEFAULT_LITERS_PER_INHABITANT_PER_DAY,
  };
}

/**
 * Tells whether the radius is accepted by the back-end.
 */
export function isDemandRadiusValid(radiusMeters: number): boolean {
  return Number.isFinite(radiusMeters) && radiusMeters >= DEMAND_RADIUS_MIN_METERS && radiusMeters <= DEMAND_RADIUS_MAX_METERS;
}

/**
 * Tells whether the number of samples per side of a cell is accepted by the back-end.
 */
export function isDemandCellSubdivisionsValid(cellSubdivisions: number): boolean {
  return Number.isInteger(cellSubdivisions)
    && cellSubdivisions >= DEMAND_CELL_SUBDIVISIONS_MIN
    && cellSubdivisions <= DEMAND_CELL_SUBDIVISIONS_MAX;
}

/**
 * Tells whether a generation rate is accepted by the back-end.
 */
export function isDemandRateValid(rate: number): boolean {
  return Number.isFinite(rate) && rate >= DEMAND_RATE_MIN && rate <= DEMAND_RATE_MAX;
}

/**
 * Tells whether the options can be sent (always true when the prediction is disabled).
 */
export function isDemandPredictionSettingsValid(settings: DemandPredictionSettings): boolean {
  if (!settings.enabled) {
    return true;
  }
  return isDemandRadiusValid(settings.radiusMeters)
    && isDemandCellSubdivisionsValid(settings.cellSubdivisions)
    && isDemandRateValid(settings.litersPerInhabitantPerDay);
}

/**
 * Builds the command sent to the back-end, or undefined when the prediction is disabled.
 */
export function toDemandPredictionCommand(settings: DemandPredictionSettings): AlgorithmDemandPredictionCommand | undefined {
  if (!settings.enabled) {
    return undefined;
  }
  return {
    radiusMeters: settings.radiusMeters,
    cellSubdivisions: settings.cellSubdivisions,
    litersPerInhabitantPerDay: settings.litersPerInhabitantPerDay,
  };
}

/**
 * Reads the {@code demandPrediction} object of a stored execution request (replay of a plan).
 *
 * @param raw value of {@code demandPrediction} in the stored request (may be missing)
 * @returns the enabled options, or the defaults (disabled) when the request had no prediction; a
 *   rate that is not a valid number (such as the rates by waste type of older requests) becomes
 *   the default rate
 */
export function parseDemandPredictionSettings(raw: unknown): DemandPredictionSettings {
  const settings = defaultDemandPredictionSettings();
  if (!raw || typeof raw !== 'object') {
    return settings;
  }
  const object = raw as Record<string, unknown>;
  if (object.enabled === false || typeof object.radiusMeters !== 'number' || !isDemandRadiusValid(object.radiusMeters)) {
    return settings;
  }
  settings.enabled = true;
  settings.radiusMeters = object.radiusMeters;
  if (typeof object.cellSubdivisions === 'number' && isDemandCellSubdivisionsValid(object.cellSubdivisions)) {
    settings.cellSubdivisions = object.cellSubdivisions;
  }
  const rate = object.litersPerInhabitantPerDay;
  if (typeof rate === 'number' && isDemandRateValid(rate)) {
    settings.litersPerInhabitantPerDay = rate;
  }
  return settings;
}
