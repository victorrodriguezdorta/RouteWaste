import { describe, expect, it } from 'vitest';
import {
  InfrastructurePlanExecutionState,
  infrastructurePlanExecutionStateColor,
  infrastructurePlanExecutionStateFromString,
  infrastructurePlanExecutionStateLabel,
  infrastructurePlanExecutionStateLocaleKey,
  infrastructurePlanPlanStatusChipColor,
  isInfrastructurePlanExecutionInProgress,
} from '@/domain/enumerate/infrastructure-plan-execution-state';
import { InfrastructurePlanValidityState } from '@/domain/enumerate/infrastructure-plan-validity-state';

const I18N_PREFIX = 'infrastructurePlan.list.table.execution';
const translate = (key: string): string => key;

describe('InfrastructurePlanExecutionState', () => {
  it('should parse every backend value, QUEUED included', () => {
    expect(infrastructurePlanExecutionStateFromString('QUEUED')).toBe(InfrastructurePlanExecutionState.QUEUED);
    expect(infrastructurePlanExecutionStateFromString(' queued ')).toBe(InfrastructurePlanExecutionState.QUEUED);
    expect(infrastructurePlanExecutionStateFromString('running')).toBe(InfrastructurePlanExecutionState.RUNNING);
    expect(infrastructurePlanExecutionStateFromString('FAILED')).toBe(InfrastructurePlanExecutionState.FAILED);
    expect(infrastructurePlanExecutionStateFromString('COMPLETED')).toBe(InfrastructurePlanExecutionState.COMPLETED);
  });

  it('should default to COMPLETED for missing or legacy values', () => {
    expect(infrastructurePlanExecutionStateFromString(undefined)).toBe(InfrastructurePlanExecutionState.COMPLETED);
    expect(infrastructurePlanExecutionStateFromString(null)).toBe(InfrastructurePlanExecutionState.COMPLETED);
    expect(infrastructurePlanExecutionStateFromString('  ')).toBe(InfrastructurePlanExecutionState.COMPLETED);
    expect(infrastructurePlanExecutionStateFromString('UNKNOWN')).toBe(InfrastructurePlanExecutionState.COMPLETED);
  });

  it('should treat QUEUED and RUNNING as in progress', () => {
    expect(isInfrastructurePlanExecutionInProgress(InfrastructurePlanExecutionState.QUEUED)).toBe(true);
    expect(isInfrastructurePlanExecutionInProgress('RUNNING')).toBe(true);
    expect(isInfrastructurePlanExecutionInProgress(InfrastructurePlanExecutionState.COMPLETED)).toBe(false);
    expect(isInfrastructurePlanExecutionInProgress('FAILED')).toBe(false);
    expect(isInfrastructurePlanExecutionInProgress(null)).toBe(false);
  });

  it('should expose locale keys and labels', () => {
    expect(infrastructurePlanExecutionStateLocaleKey(InfrastructurePlanExecutionState.QUEUED)).toBe('queued');
    expect(infrastructurePlanExecutionStateLocaleKey(InfrastructurePlanExecutionState.RUNNING)).toBe('running');
    expect(infrastructurePlanExecutionStateLocaleKey(InfrastructurePlanExecutionState.FAILED)).toBe('failed');
    expect(infrastructurePlanExecutionStateLabel(translate, 'QUEUED')).toBe(`${I18N_PREFIX}.queued`);
    expect(infrastructurePlanExecutionStateLabel(translate, InfrastructurePlanExecutionState.COMPLETED)).toBeNull();
  });

  it('should expose Vuetify colors per execution state', () => {
    expect(infrastructurePlanExecutionStateColor(InfrastructurePlanExecutionState.QUEUED)).toBe('info');
    expect(infrastructurePlanExecutionStateColor('RUNNING')).toBe('warning');
    expect(infrastructurePlanExecutionStateColor('FAILED')).toBe('error');
    expect(infrastructurePlanExecutionStateColor('COMPLETED')).toBeNull();
  });

  it('should show queued plans with the queued color even though their validity is RUNNING', () => {
    expect(infrastructurePlanPlanStatusChipColor(InfrastructurePlanValidityState.RUNNING, 'QUEUED')).toBe('info');
    expect(infrastructurePlanPlanStatusChipColor(InfrastructurePlanValidityState.RUNNING, 'RUNNING')).toBe('warning');
    expect(infrastructurePlanPlanStatusChipColor(InfrastructurePlanValidityState.VALID, 'FAILED')).toBe('error');
    expect(infrastructurePlanPlanStatusChipColor(InfrastructurePlanValidityState.VALID)).toBe('success');
  });
});
