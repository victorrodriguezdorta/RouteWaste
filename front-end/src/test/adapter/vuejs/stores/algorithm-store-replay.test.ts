import { useAlgorithmStore } from '@/adapter/vuejs/stores/algorithm-store';
import { DEFAULT_MAX_DAILY_DISTANCE_KILOMETERS } from '@/adapter/vuejs/utils/max-daily-distance';
import { createPinia, setActivePinia } from 'pinia';
import { beforeEach, describe, expect, it } from 'vitest';

const FACILITY_ID = '6f1c2a4e-0d5b-4c3a-9b8e-1a2b3c4d5e6f';
const VEHICLE_ID = '7a2d3b5f-1e6c-4d4b-8c9f-2b3c4d5e6f70';
const CONTAINER_ID = '8b3e4c60-2f7d-4e5c-9d0a-3c4d5e6f7081';
const DAYS = 5;
const PICKUP_MINUTES = 3;
const START_TIME = '06:00';
const TRANSFER_MINUTES = 4;
const DISTANCE_WEIGHT = 0.8;
const FILL_WEIGHT = 0.2;
const DAILY_DISTANCE_KILOMETERS = 19;
const BUDGET = 5000;

const selection = {
  facilitiesWithVehicles: [{ facilityId: FACILITY_ID, selectedVehicleIds: [VEHICLE_ID] }],
  selectedContainerIds: [CONTAINER_ID],
};

/** Request as the back-end stores it with the plan: value objects serialized as objects. */
const backendSnapshot = JSON.stringify({
  ...selection,
  numberOfDays: { value: DAYS },
  averagePickupTimeMinutes: { value: PICKUP_MINUTES },
  collectionStartTime: { value: `${START_TIME}:00`, formatted: START_TIME },
  averageTransferTimeMinutes: { value: TRANSFER_MINUTES },
  greedyWeights: { distanceWeight: DISTANCE_WEIGHT, fillWeight: FILL_WEIGHT },
  maxDailyDistanceKilometers: { value: DAILY_DISTANCE_KILOMETERS },
  maxBudget: { amount: BUDGET, currency: { code: 'EUR' } },
  demandPrediction: null,
});

/** Request as the front-end sends it: plain numbers and strings, flat weights. */
const frontendRequest = JSON.stringify({
  ...selection,
  numberOfDays: DAYS,
  averagePickupTimeMinutes: PICKUP_MINUTES,
  collectionStartTime: START_TIME,
  averageTransferTimeMinutes: TRANSFER_MINUTES,
  distanceWeight: DISTANCE_WEIGHT,
  fillWeight: FILL_WEIGHT,
  maxDailyDistanceKilometers: DAILY_DISTANCE_KILOMETERS,
  maxBudget: { amount: BUDGET, currency: 'EUR' },
});

describe('algorithm store replay of a saved execution request', () => {
  beforeEach(() => {
    setActivePinia(createPinia());
  });

  it.each([
    ['back-end snapshot', backendSnapshot],
    ['front-end request', frontendRequest],
  ])('restores every parameter from a %s', (_, json) => {
    const store = useAlgorithmStore();

    expect(store.applyExecutionRequestFromJson(json)).toBe(true);

    expect(store.facilitiesWithVehicles).toEqual(selection.facilitiesWithVehicles);
    expect(store.selectedContainerIds).toEqual(selection.selectedContainerIds);
    expect(store.extraData).toEqual({
      numberOfDays: DAYS,
      averagePickupTimeMinutes: PICKUP_MINUTES,
      maxBudgetAmount: BUDGET,
      collectionStartTime: START_TIME,
      averageTransferTimeMinutes: TRANSFER_MINUTES,
      distanceWeight: DISTANCE_WEIGHT,
      fillWeight: FILL_WEIGHT,
      maxDailyDistanceKilometers: DAILY_DISTANCE_KILOMETERS,
    });
  });

  it('uses the default daily distance when the saved request has none', () => {
    const store = useAlgorithmStore();
    store.setMaxDailyDistanceKilometers(DAILY_DISTANCE_KILOMETERS);
    const withoutDistance = JSON.parse(backendSnapshot) as Record<string, unknown>;
    withoutDistance.maxDailyDistanceKilometers = null;

    expect(store.applyExecutionRequestFromJson(JSON.stringify(withoutDistance))).toBe(true);

    expect(store.extraData.maxDailyDistanceKilometers).toBe(DEFAULT_MAX_DAILY_DISTANCE_KILOMETERS);
  });

  it('rejects an invalid daily distance in the form', () => {
    const store = useAlgorithmStore();
    store.applyExecutionRequestFromJson(frontendRequest);

    store.setMaxDailyDistanceKilometers(0);

    expect(store.isFormValid).toBe(false);
  });
});
