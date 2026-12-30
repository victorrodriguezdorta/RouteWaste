import { describe, expect, it } from 'vitest';
import {
  DEFAULT_DEMAND_RADIUS_METERS,
  DEFAULT_LITERS_PER_INHABITANT_PER_DAY,
  DEMAND_CELL_SUBDIVISIONS_MAX,
  DEMAND_RATE_MAX,
  DEMAND_RADIUS_MAX_METERS,
  defaultDemandPredictionSettings,
  isDemandCellSubdivisionsValid,
  isDemandPredictionSettingsValid,
  isDemandRadiusValid,
  isDemandRateValid,
  parseDemandPredictionSettings,
  toDemandPredictionCommand,
} from '@/adapter/vuejs/utils/demand-prediction-settings';

const RADIUS = 450;
const SUBDIVISIONS = 3;
const RATE = 6.5;
const MIXED_WASTE_RATE = 7.2;

describe('demand prediction settings', () => {
  it('starts disabled with the default radius and the mixed waste rate', () => {
    const settings = defaultDemandPredictionSettings();
    expect(settings.enabled).toBe(false);
    expect(settings.radiusMeters).toBe(DEFAULT_DEMAND_RADIUS_METERS);
    expect(settings.cellSubdivisions).toBe(1);
    expect(settings.litersPerInhabitantPerDay).toBe(DEFAULT_LITERS_PER_INHABITANT_PER_DAY);
    expect(DEFAULT_LITERS_PER_INHABITANT_PER_DAY).toBe(MIXED_WASTE_RATE);
  });

  it('returns independent default settings', () => {
    const first = defaultDemandPredictionSettings();
    first.litersPerInhabitantPerDay = RATE;
    expect(defaultDemandPredictionSettings().litersPerInhabitantPerDay).toBe(DEFAULT_LITERS_PER_INHABITANT_PER_DAY);
  });

  it('validates the radius, the subdivisions and the rates', () => {
    expect(isDemandRadiusValid(RADIUS)).toBe(true);
    expect(isDemandRadiusValid(0)).toBe(false);
    expect(isDemandRadiusValid(DEMAND_RADIUS_MAX_METERS + 1)).toBe(false);
    expect(isDemandRadiusValid(Number.NaN)).toBe(false);
    expect(isDemandCellSubdivisionsValid(SUBDIVISIONS)).toBe(true);
    expect(isDemandCellSubdivisionsValid(1.5)).toBe(false);
    expect(isDemandCellSubdivisionsValid(DEMAND_CELL_SUBDIVISIONS_MAX + 1)).toBe(false);
    expect(isDemandRateValid(0)).toBe(true);
    expect(isDemandRateValid(-1)).toBe(false);
    expect(isDemandRateValid(DEMAND_RATE_MAX + 1)).toBe(false);
    expect(isDemandRateValid(Number.NaN)).toBe(false);
  });

  it('ignores invalid values while the prediction is disabled', () => {
    const settings = defaultDemandPredictionSettings();
    settings.radiusMeters = 0;
    expect(isDemandPredictionSettingsValid(settings)).toBe(true);
    settings.enabled = true;
    expect(isDemandPredictionSettingsValid(settings)).toBe(false);
    settings.radiusMeters = RADIUS;
    settings.litersPerInhabitantPerDay = -1;
    expect(isDemandPredictionSettingsValid(settings)).toBe(false);
  });

  it('builds the command only when enabled', () => {
    const settings = defaultDemandPredictionSettings();
    expect(toDemandPredictionCommand(settings)).toBeUndefined();
    settings.enabled = true;
    settings.radiusMeters = RADIUS;
    settings.cellSubdivisions = SUBDIVISIONS;
    settings.litersPerInhabitantPerDay = RATE;
    expect(toDemandPredictionCommand(settings)).toEqual({
      radiusMeters: RADIUS,
      cellSubdivisions: SUBDIVISIONS,
      litersPerInhabitantPerDay: RATE,
    });
  });

  it('reads the options of a stored execution request', () => {
    const settings = parseDemandPredictionSettings({
      radiusMeters: RADIUS,
      cellSubdivisions: SUBDIVISIONS,
      litersPerInhabitantPerDay: RATE,
    });
    expect(settings.enabled).toBe(true);
    expect(settings.radiusMeters).toBe(RADIUS);
    expect(settings.cellSubdivisions).toBe(SUBDIVISIONS);
    expect(settings.litersPerInhabitantPerDay).toBe(RATE);
  });

  it('uses the default rate when the stored one is not a valid number', () => {
    const byWasteType = parseDemandPredictionSettings({ radiusMeters: RADIUS, litersPerInhabitantPerDay: { ORGANIC: 1 } });
    expect(byWasteType.enabled).toBe(true);
    expect(byWasteType.litersPerInhabitantPerDay).toBe(DEFAULT_LITERS_PER_INHABITANT_PER_DAY);
    expect(parseDemandPredictionSettings({ radiusMeters: RADIUS, litersPerInhabitantPerDay: -1 }).litersPerInhabitantPerDay)
      .toBe(DEFAULT_LITERS_PER_INHABITANT_PER_DAY);
  });

  it('falls back to the disabled defaults for missing or disabled options', () => {
    expect(parseDemandPredictionSettings(undefined).enabled).toBe(false);
    expect(parseDemandPredictionSettings({ enabled: false, radiusMeters: RADIUS }).enabled).toBe(false);
    expect(parseDemandPredictionSettings({ radiusMeters: 0 }).enabled).toBe(false);
  });
});
