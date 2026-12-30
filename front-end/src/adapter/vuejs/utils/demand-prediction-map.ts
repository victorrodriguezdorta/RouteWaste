import type {
  DemandPredictionCell,
  DemandPredictionContainer,
  DemandPredictionDetail,
} from '@/domain/read-model/demand-prediction';
import { wasteTypeValues } from '@/domain/enumerate/waste-type';

/**
 * Sequential one-hue ramp (light -> dark) for the population of the grid cells: steps 100 to 700
 * of the blue ramp of the data-visualization palette. The lightest class means "few inhabitants".
 */
export const POPULATION_RAMP: readonly string[] = Object.freeze([
  '#cce3fd',
  '#9dc8f7',
  '#6aabf1',
  '#338ced',
  '#2370cd',
  '#1757ac',
  '#0e3d7e',
]);

const SIGNIFICANT_DIGITS = 2;
const ZERO = 0;
const ONE = 1;
/** Smallest difference, in litres per day, between two demands that tells them apart. */
const DEMAND_TOLERANCE = 1e-9;
const EMPTY_TEXT = '';

/**
 * What the prediction meant for one container in its execution.
 */
export const DemandContainerStatus = Object.freeze({
  /** The algorithm received a predicted demand different from the one of the request. */
  APPLIED: 'applied',
  /** The predicted demand is the one of the request. */
  UNCHANGED: 'unchanged',
  /** The container lies outside the population grid: the algorithm used the demand of the request. */
  OUT_OF_COVERAGE: 'outOfCoverage',
} as const);

/** Value of {@link DemandContainerStatus}. */
export type DemandContainerStatus = typeof DemandContainerStatus[keyof typeof DemandContainerStatus];

/** Statuses in the order they are offered as filters. */
export const DEMAND_CONTAINER_STATUSES: readonly DemandContainerStatus[] = Object.freeze(
  Object.values(DemandContainerStatus),
);

/**
 * Optional filters of the containers shown on the map and in the table. Empty values show every
 * container; the prediction itself (heatmap and Voronoi regions) always involves all of them.
 */
export interface DemandContainerFilter {
  /** Text the container name must contain (case and accents ignored). */
  name: string;
  /** Waste types to show (empty = every type). */
  wasteTypes: readonly string[];
  /** Statuses to show (empty = every status). */
  statuses: readonly DemandContainerStatus[];
}

/**
 * One class of the population legend: cells with population in (lower, upper].
 */
export interface PopulationClass {
  /** Lower bound (exclusive, 0 for the first class). */
  lower: number;
  /** Upper bound (inclusive; the last class reaches the maximum). */
  upper: number;
  /** Fill colour of the class. */
  color: string;
}

/**
 * Rounds a positive number to two significant digits, so legend bounds read as round numbers.
 */
export function roundToSignificant(value: number): number {
  if (value <= ZERO) {
    return ZERO;
  }
  const magnitude = Math.pow(10, Math.floor(Math.log10(value)) - SIGNIFICANT_DIGITS + ONE);
  return Math.round(value / magnitude) * magnitude;
}

/**
 * Splits the populated cells into classes of (roughly) the same number of cells (quantiles), one
 * per step of {@link POPULATION_RAMP}. Fewer classes are returned when the values repeat.
 *
 * @param populations population of every cell drawn
 * @returns classes in ascending order (empty when no cell is populated)
 */
export function populationClasses(populations: number[]): PopulationClass[] {
  const sorted = populations.filter((value) => value > ZERO).sort((a, b) => a - b);
  if (sorted.length === ZERO) {
    return [];
  }
  const maximum = sorted[sorted.length - ONE];
  const steps = POPULATION_RAMP.length;
  const bounds: number[] = [];
  for (let step = ONE; step < steps; step++) {
    const bound = roundToSignificant(sorted[Math.floor((step * sorted.length) / steps)]);
    if (bound > ZERO && bound < maximum && (bounds.length === ZERO || bound > bounds[bounds.length - ONE])) {
      bounds.push(bound);
    }
  }
  bounds.push(maximum);
  const offset = steps - bounds.length;
  return bounds.map((upper, index) => ({
    lower: index === ZERO ? ZERO : bounds[index - ONE],
    upper,
    color: POPULATION_RAMP[index + offset],
  }));
}

/**
 * Returns the fill colour of a population, or null for an empty cell.
 */
export function populationColor(population: number, classes: PopulationClass[]): string | null {
  if (population <= ZERO || classes.length === ZERO) {
    return null;
  }
  const match = classes.find((populationClass) => population <= populationClass.upper);
  return (match ?? classes[classes.length - ONE]).color;
}

/**
 * Returns the waste types of the containers of the prediction (to filter by), in the usual order.
 */
export function predictionWasteTypes(prediction: DemandPredictionDetail): string[] {
  const present = new Set(
    prediction.containers
      .map((container) => container.wasteType)
      .filter((wasteType): wasteType is string => wasteType !== null && wasteType !== EMPTY_TEXT),
  );
  const known: string[] = wasteTypeValues().filter((wasteType) => present.has(wasteType));
  const others = [...present].filter((wasteType) => !known.includes(wasteType)).sort();
  return [...known, ...others];
}

/**
 * Tells what the prediction meant for a container in its execution.
 */
export function demandContainerStatus(container: DemandPredictionContainer): DemandContainerStatus {
  if (container.outOfCoverage) {
    return DemandContainerStatus.OUT_OF_COVERAGE;
  }
  const previous = container.previousDemandLitersPerDay;
  if (container.applied && (previous === null
    || Math.abs(container.predictedDemandLitersPerDay - previous) > DEMAND_TOLERANCE)) {
    return DemandContainerStatus.APPLIED;
  }
  return DemandContainerStatus.UNCHANGED;
}

/**
 * Returns the filters that show every container.
 */
export function emptyDemandContainerFilter(): DemandContainerFilter {
  return { name: EMPTY_TEXT, wasteTypes: [], statuses: [] };
}

/**
 * Tells whether some filter hides containers.
 */
export function isDemandContainerFilterActive(filter: DemandContainerFilter): boolean {
  return normalizeText(filter.name) !== EMPTY_TEXT || filter.wasteTypes.length > ZERO || filter.statuses.length > ZERO;
}

/**
 * Returns the containers that pass the filters, highest predicted demand first.
 */
export function filterPredictionContainers(
  prediction: DemandPredictionDetail,
  filter: DemandContainerFilter,
): DemandPredictionContainer[] {
  const name = normalizeText(filter.name);
  return prediction.containers
    .filter((container) => name === EMPTY_TEXT || normalizeText(container.name).includes(name))
    .filter((container) => filter.wasteTypes.length === ZERO
      || (container.wasteType !== null && filter.wasteTypes.includes(container.wasteType)))
    .filter((container) => filter.statuses.length === ZERO
      || filter.statuses.includes(demandContainerStatus(container)))
    .sort((a, b) => b.predictedDemandLitersPerDay - a.predictedDemandLitersPerDay);
}

/**
 * Returns the sites of the given containers.
 */
export function siteIndexesOf(containers: readonly DemandPredictionContainer[]): Set<number> {
  return new Set(containers.map((container) => container.siteIndex));
}

/**
 * Returns the demand the algorithm received for the given containers in the execution: the
 * predicted one when applied, the one of the request otherwise (litres per day).
 */
export function executionDemand(containers: readonly DemandPredictionContainer[]): number {
  return containers.reduce((total, container) => total + (container.applied
    ? container.predictedDemandLitersPerDay
    : container.previousDemandLitersPerDay ?? ZERO), ZERO);
}

/**
 * Returns the population of a cell assigned to some container site (within the radius of one).
 */
export function coveredPopulation(cell: DemandPredictionCell): number {
  return cell.assignments.reduce((total, assignment) => total + assignment.population, ZERO);
}

/**
 * Lower-cases a text and drops its accents and surrounding spaces, to compare names.
 */
export function normalizeText(text: string): string {
  return text.normalize('NFD').replace(/[\u0300-\u036f]/g, EMPTY_TEXT).trim().toLowerCase();
}

/**
 * Escapes text placed in tooltip HTML (container names are user data).
 */
export function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}
