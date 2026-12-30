import { readFileSync } from 'fs';
import { fileURLToPath } from 'url';
import { describe, expect, it } from 'vitest';
import { DemandPredictionDetailMapper } from '@/adapter/http/mapper/demand-prediction-detail-mapper';
import type { DemandPredictionJsonResponse } from '@/adapter/http/response/demand-prediction/demand-prediction-json-response';
import {
  DemandContainerStatus,
  POPULATION_RAMP,
  coveredPopulation,
  demandContainerStatus,
  emptyDemandContainerFilter,
  escapeHtml,
  executionDemand,
  filterPredictionContainers,
  isDemandContainerFilterActive,
  normalizeText,
  populationClasses,
  populationColor,
  predictionWasteTypes,
  roundToSignificant,
  siteIndexesOf,
} from '@/adapter/vuejs/utils/demand-prediction-map';
import type {
  DemandPredictionCell,
  DemandPredictionContainer,
  DemandPredictionDetail,
} from '@/domain/read-model/demand-prediction';

/** Prediction document of the messaging contract (contract/examples), produced by the demand worker. */
const CONTRACT_EXAMPLE = new URL('../../../../../../contract/examples/demand-result.example.json', import.meta.url);
const PLAN_ID = '11111111-2222-4333-8444-555555555555';
const PREDICTED_AT = '2026-12-29T10:00:00Z';
const ORGANIC = 'ORGANIC';
const PACKAGING = 'PACKAGING';
const SMALL_ID = '5a1c2e3f-4b5d-4c6e-8f7a-9b0c1d2e3f40';
const LARGE_ID = '6b2d3f4a-5c6e-4d7f-9a8b-0c1d2e3f4a51';
const EAST_ID = '7c3e4a5b-6d7f-4e8a-8b9c-1d2e3f4a5b62';
const PACKAGING_ID = '8d4f5b6c-7e8a-4f9b-9c0d-2e3f4a5b6c73';
const PREVIOUS_DEMAND = 100;
const SMALL_PREDICTED = 5718.78;
const LARGE_PREDICTED = 17156.34;
const GENERATION_RATE = 6.5;
const COVERED_POPULATION = 5603.75;

function examplePrediction(): DemandPredictionDetail {
  const response: DemandPredictionJsonResponse = {
    infrastructurePlanId: PLAN_ID,
    predictedAt: PREDICTED_AT,
    appliedContainers: 2,
    containerUpdates: [{
      containerId: SMALL_ID,
      previousDailyDemandLitersPerDay: PREVIOUS_DEMAND,
      predictedDailyDemandLitersPerDay: SMALL_PREDICTED,
      outOfCoverage: false,
      applied: true,
    }, {
      containerId: PACKAGING_ID,
      previousDailyDemandLitersPerDay: PREVIOUS_DEMAND,
      predictedDailyDemandLitersPerDay: 4684.88,
      outOfCoverage: false,
      applied: true,
    }],
    prediction: JSON.parse(readFileSync(fileURLToPath(CONTRACT_EXAMPLE), 'utf8')),
  };
  return DemandPredictionDetailMapper.toReadModel(response);
}

function containerOf(prediction: DemandPredictionDetail, containerId: string): DemandPredictionContainer {
  const container = prediction.containers.find((candidate) => candidate.containerId === containerId);
  if (!container) {
    throw new Error(containerId);
  }
  return container;
}

describe('DemandPredictionDetailMapper', () => {
  it('maps the prediction document of the contract', () => {
    const prediction = examplePrediction();
    expect(prediction.infrastructurePlanId).toBe(PLAN_ID);
    expect(prediction.radiusMeters).toBe(300);
    expect(prediction.cellSubdivisions).toBe(2);
    expect(prediction.areaPopulation).toBe(27584);
    expect(prediction.coveredPopulation).toBe(COVERED_POPULATION);
    expect(prediction.litersPerInhabitantPerDay).toBe(GENERATION_RATE);
    expect(prediction.appliedContainers).toBe(2);
    expect(prediction.containers).toHaveLength(4);
    expect(prediction.sites).toHaveLength(3);
    expect(prediction.cells).toHaveLength(47);
  });

  it('joins the demand every container had in the execution request', () => {
    const prediction = examplePrediction();
    const small = containerOf(prediction, SMALL_ID);
    const large = containerOf(prediction, LARGE_ID);
    expect(small.previousDemandLitersPerDay).toBe(PREVIOUS_DEMAND);
    expect(small.applied).toBe(true);
    expect(large.previousDemandLitersPerDay).toBeNull();
    expect(large.applied).toBe(false);
  });

  it('groups co-located containers of any waste type in one site', () => {
    const prediction = examplePrediction();
    expect(containerOf(prediction, SMALL_ID).siteIndex).toBe(containerOf(prediction, LARGE_ID).siteIndex);
    expect(containerOf(prediction, LARGE_ID).capacityShare).toBe(0.75);
    expect(containerOf(prediction, PACKAGING_ID).wasteType).toBe(PACKAGING);
  });

  it('turns the cell assignments into site and population pairs', () => {
    const prediction = examplePrediction();
    const assigned = prediction.cells.flatMap((cell) => cell.assignments);
    expect(assigned.length).toBeGreaterThan(0);
    assigned.forEach((assignment) => {
      expect(prediction.sites.some((site) => site.index === assignment.siteIndex)).toBe(true);
      expect(assignment.population).toBeGreaterThan(0);
    });
    expect(prediction.sites.every((site) => site.polygon.length > 0)).toBe(true);
  });

  it('tolerates an empty prediction document', () => {
    const prediction = DemandPredictionDetailMapper.toReadModel({
      infrastructurePlanId: PLAN_ID,
      predictedAt: PREDICTED_AT,
      appliedContainers: 0,
      containerUpdates: [],
      prediction: { containers: [{
        containerId: SMALL_ID,
        latitude: 28.4874,
        longitude: -16.3159,
        capacityLiters: 1000,
        siteIndex: 0,
        capacityShare: 1,
        population: 0,
        dailyDemandLitersPerDay: 0,
        outOfCoverage: false,
      }] },
    });
    expect(prediction.containers[0].wasteType).toBeNull();
    expect(prediction.containers[0].name).toBe(SMALL_ID);
    expect(prediction.cells).toEqual([]);
    expect(prediction.radiusMeters).toBe(0);
  });
});

describe('demand prediction map helpers', () => {
  it('rounds legend bounds to two significant digits', () => {
    expect(roundToSignificant(1234)).toBe(1200);
    expect(roundToSignificant(87.6)).toBe(88);
    expect(roundToSignificant(0)).toBe(0);
  });

  it('splits the populated cells into ascending classes of the blue ramp', () => {
    const populations = Array.from({ length: 70 }, (_, index) => index + 1);
    const classes = populationClasses([0, ...populations]);
    expect(classes).toHaveLength(POPULATION_RAMP.length);
    expect(classes[0].lower).toBe(0);
    expect(classes[classes.length - 1].upper).toBe(70);
    expect(classes[classes.length - 1].color).toBe(POPULATION_RAMP[POPULATION_RAMP.length - 1]);
    for (let index = 1; index < classes.length; index++) {
      expect(classes[index].lower).toBe(classes[index - 1].upper);
      expect(classes[index].upper).toBeGreaterThan(classes[index - 1].upper);
    }
  });

  it('keeps the darkest steps when the values repeat', () => {
    const classes = populationClasses([5, 5, 5, 5]);
    expect(classes).toEqual([{ lower: 0, upper: 5, color: POPULATION_RAMP[POPULATION_RAMP.length - 1] }]);
    expect(populationClasses([0, 0])).toEqual([]);
  });

  it('colours a population by its class and leaves empty cells uncoloured', () => {
    const classes = populationClasses(Array.from({ length: 70 }, (_, index) => index + 1));
    expect(populationColor(0, classes)).toBeNull();
    expect(populationColor(1, classes)).toBe(classes[0].color);
    expect(populationColor(70, classes)).toBe(classes[classes.length - 1].color);
    expect(populationColor(1000, classes)).toBe(classes[classes.length - 1].color);
  });

  it('shows every container, highest predicted demand first, when no filter is set', () => {
    const prediction = examplePrediction();
    const filter = emptyDemandContainerFilter();
    expect(isDemandContainerFilterActive(filter)).toBe(false);
    const all = filterPredictionContainers(prediction, filter);
    expect(all).toHaveLength(prediction.containers.length);
    expect(all[0].containerId).toBe(LARGE_ID);
    expect(all[0].predictedDemandLitersPerDay).toBe(LARGE_PREDICTED);
    for (let index = 1; index < all.length; index++) {
      expect(all[index].predictedDemandLitersPerDay).toBeLessThanOrEqual(all[index - 1].predictedDemandLitersPerDay);
    }
    expect(predictionWasteTypes(prediction)).toEqual([ORGANIC, PACKAGING]);
  });

  it('filters the containers by name, ignoring case and accents', () => {
    const prediction = examplePrediction();
    const filter = { ...emptyDemandContainerFilter(), name: '  ORGÁNIC-e ' };
    expect(isDemandContainerFilterActive(filter)).toBe(true);
    expect(filterPredictionContainers(prediction, filter).map((container) => container.containerId)).toEqual([EAST_ID]);
    expect(normalizeText(' Contenedor Ñandú ')).toBe('contenedor nandu');
  });

  it('filters the containers by waste type and status', () => {
    const prediction = examplePrediction();
    const packaging = filterPredictionContainers(prediction, { ...emptyDemandContainerFilter(), wasteTypes: [PACKAGING] });
    expect(packaging.map((container) => container.containerId)).toEqual([PACKAGING_ID]);
    const applied = filterPredictionContainers(prediction, {
      ...emptyDemandContainerFilter(),
      statuses: [DemandContainerStatus.APPLIED],
    });
    expect(applied.map((container) => container.containerId)).toEqual([SMALL_ID, PACKAGING_ID].sort(
      (a, b) => containerOf(prediction, b).predictedDemandLitersPerDay - containerOf(prediction, a).predictedDemandLitersPerDay,
    ));
    expect(siteIndexesOf(applied)).toEqual(new Set([0, 2]));
  });

  it('tells what the prediction meant for every container', () => {
    const base: DemandPredictionContainer = containerOf(examplePrediction(), SMALL_ID);
    expect(demandContainerStatus(base)).toBe(DemandContainerStatus.APPLIED);
    expect(demandContainerStatus({ ...base, previousDemandLitersPerDay: SMALL_PREDICTED }))
      .toBe(DemandContainerStatus.UNCHANGED);
    expect(demandContainerStatus({ ...base, outOfCoverage: true, applied: false }))
      .toBe(DemandContainerStatus.OUT_OF_COVERAGE);
  });

  it('adds the demand the algorithm received in the execution', () => {
    const prediction = examplePrediction();
    const small = containerOf(prediction, SMALL_ID);
    const outside = { ...small, applied: false, outOfCoverage: true };
    expect(executionDemand([small])).toBe(SMALL_PREDICTED);
    expect(executionDemand([outside])).toBe(PREVIOUS_DEMAND);
    expect(executionDemand([])).toBe(0);
  });

  it('adds the population a cell gives to every site', () => {
    const cell: DemandPredictionCell = {
      id: 'cell',
      population: 100,
      longitude: -16.3,
      latitude: 28.4,
      rings: [],
      assignments: [{ siteIndex: 0, population: 60 }, { siteIndex: 2, population: 30 }],
    };
    expect(coveredPopulation(cell)).toBe(90);
    expect(coveredPopulation({ ...cell, assignments: [] })).toBe(0);
  });

  it('escapes user text placed in tooltips', () => {
    expect(escapeHtml('<b>"Contenedor" & \'1\'</b>'))
      .toBe('&lt;b&gt;&quot;Contenedor&quot; &amp; &#39;1&#39;&lt;/b&gt;');
  });
});
