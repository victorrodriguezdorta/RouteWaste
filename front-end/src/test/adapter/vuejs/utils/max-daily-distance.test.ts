import { describe, expect, it } from 'vitest';
import {
  DEFAULT_MAX_DAILY_DISTANCE_KILOMETERS,
  MAX_DAILY_DISTANCE_MAX_KILOMETERS,
  isMaxDailyDistanceValid,
  readSnapshotNumber,
  readSnapshotTime,
} from '@/adapter/vuejs/utils/max-daily-distance';

const SIM1_DISTANCE = 19;
const BACKEND_DEFAULT_DISTANCE = 30;
const SAVED_DAYS = 7;
const START_TIME = '06:00';
const START_TIME_WITH_SECONDS = '06:00:00';

describe('max daily distance', () => {
  it('defaults to the same distance as the back-end', () => {
    expect(DEFAULT_MAX_DAILY_DISTANCE_KILOMETERS).toBe(BACKEND_DEFAULT_DISTANCE);
  });

  it('accepts distances greater than 0 and up to 1000 km', () => {
    expect(isMaxDailyDistanceValid(SIM1_DISTANCE)).toBe(true);
    expect(isMaxDailyDistanceValid(0.5)).toBe(true);
    expect(isMaxDailyDistanceValid(MAX_DAILY_DISTANCE_MAX_KILOMETERS)).toBe(true);
    expect(isMaxDailyDistanceValid(0)).toBe(false);
    expect(isMaxDailyDistanceValid(-1)).toBe(false);
    expect(isMaxDailyDistanceValid(MAX_DAILY_DISTANCE_MAX_KILOMETERS + 1)).toBe(false);
    expect(isMaxDailyDistanceValid(Number.NaN)).toBe(false);
    expect(isMaxDailyDistanceValid(Number.POSITIVE_INFINITY)).toBe(false);
  });
});

describe('saved execution request fields', () => {
  it('reads numbers stored plain or as back-end value objects', () => {
    expect(readSnapshotNumber(SAVED_DAYS)).toBe(SAVED_DAYS);
    expect(readSnapshotNumber({ value: SAVED_DAYS })).toBe(SAVED_DAYS);
    expect(readSnapshotNumber({ value: SIM1_DISTANCE })).toBe(SIM1_DISTANCE);
  });

  it('ignores missing or non numeric fields', () => {
    expect(readSnapshotNumber(undefined)).toBeNull();
    expect(readSnapshotNumber(null)).toBeNull();
    expect(readSnapshotNumber('7')).toBeNull();
    expect(readSnapshotNumber({ amount: SAVED_DAYS })).toBeNull();
    expect(readSnapshotNumber(Number.NaN)).toBeNull();
  });

  it('reads times stored as strings or as back-end value objects', () => {
    expect(readSnapshotTime(START_TIME)).toBe(START_TIME);
    expect(readSnapshotTime(START_TIME_WITH_SECONDS)).toBe(START_TIME);
    expect(readSnapshotTime({ value: START_TIME_WITH_SECONDS, formatted: START_TIME })).toBe(START_TIME);
    expect(readSnapshotTime({ value: START_TIME_WITH_SECONDS })).toBe(START_TIME);
  });

  it('ignores invalid times', () => {
    expect(readSnapshotTime('25:00')).toBeNull();
    expect(readSnapshotTime('six')).toBeNull();
    expect(readSnapshotTime({ formatted: 'later' })).toBeNull();
    expect(readSnapshotTime(undefined)).toBeNull();
  });
});
