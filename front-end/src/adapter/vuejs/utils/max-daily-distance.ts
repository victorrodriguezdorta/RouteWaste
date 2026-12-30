/** Smallest daily distance accepted by the back-end (exclusive), in kilometres. */
export const MAX_DAILY_DISTANCE_MIN_EXCLUSIVE_KILOMETERS = 0;
/** Largest daily distance accepted by the back-end, in kilometres. */
export const MAX_DAILY_DISTANCE_MAX_KILOMETERS = 1000;
/** Smallest value offered by the step 3 input, in kilometres. */
export const MAX_DAILY_DISTANCE_INPUT_MIN_KILOMETERS = 0.5;
/** Increment of the step 3 input, in kilometres. */
export const MAX_DAILY_DISTANCE_INPUT_STEP_KILOMETERS = 0.5;

/**
 * Distance a truck may drive per day when no other is given, in kilometres (the same default
 * the back-end applies when the request omits it). Straight-line distance, return included.
 */
export const DEFAULT_MAX_DAILY_DISTANCE_KILOMETERS = 30;

/** Key that holds the value of a value object serialized by the back-end. */
const SNAPSHOT_VALUE_KEY = 'value';
/** Key that holds the "HH:mm" form of a time serialized by the back-end. */
const SNAPSHOT_FORMATTED_KEY = 'formatted';
/** Length of an "HH:mm" time. */
const HOURS_AND_MINUTES_LENGTH = 5;
/** Time pattern ("HH:mm" or "HH:mm:ss") accepted from a saved request. */
const SNAPSHOT_TIME_PATTERN = /^([01]\d|2[0-3]):[0-5]\d(:[0-5]\d)?$/;

/**
 * Tells whether a maximum daily distance is accepted by the back-end.
 *
 * @param kilometers Distance in kilometres
 * @returns true when it is a finite number greater than 0 and at most 1000
 */
export function isMaxDailyDistanceValid(kilometers: number): boolean {
  return Number.isFinite(kilometers)
    && kilometers > MAX_DAILY_DISTANCE_MIN_EXCLUSIVE_KILOMETERS
    && kilometers <= MAX_DAILY_DISTANCE_MAX_KILOMETERS;
}

/**
 * Reads a number from a saved execution request, which stores value objects either as plain
 * numbers (sent by the front-end) or as `{ "value": n }` (serialized by the back-end).
 *
 * @param raw Field of the saved request
 * @returns The number, or null when the field is missing or not numeric
 */
export function readSnapshotNumber(raw: unknown): number | null {
  if (typeof raw === 'number') {
    return Number.isFinite(raw) ? raw : null;
  }
  if (raw && typeof raw === 'object') {
    return readSnapshotNumber((raw as Record<string, unknown>)[SNAPSHOT_VALUE_KEY]);
  }
  return null;
}

/**
 * Reads an "HH:mm" time from a saved execution request, stored either as a string or as
 * `{ "value": "HH:mm:ss", "formatted": "HH:mm" }`.
 *
 * @param raw Field of the saved request
 * @returns The time as "HH:mm", or null when the field is missing or not a valid time
 */
export function readSnapshotTime(raw: unknown): string | null {
  if (typeof raw === 'string') {
    return SNAPSHOT_TIME_PATTERN.test(raw) ? raw.slice(0, HOURS_AND_MINUTES_LENGTH) : null;
  }
  if (raw && typeof raw === 'object') {
    const record = raw as Record<string, unknown>;
    return readSnapshotTime(record[SNAPSHOT_FORMATTED_KEY]) ?? readSnapshotTime(record[SNAPSHOT_VALUE_KEY]);
  }
  return null;
}
