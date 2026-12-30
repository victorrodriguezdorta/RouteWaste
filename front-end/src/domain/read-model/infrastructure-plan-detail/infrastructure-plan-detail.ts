import { FacilityStatus } from '@/domain/enumerate/facility-status';
import {
  type InfrastructurePlanExecutionState,
  isInfrastructurePlanExecutionInProgress,
} from '@/domain/enumerate/infrastructure-plan-execution-state';
import type { InfrastructurePlanValidityState } from '@/domain/enumerate/infrastructure-plan-validity-state';
import type { InfrastructurePlanContainerDailyStateDetail } from '@/domain/read-model/infrastructure-plan-detail/details/infrastructure-plan-container-daily-state-detail';
import type { InfrastructurePlanDailyPlanDetail } from '@/domain/read-model/infrastructure-plan-detail/details/infrastructure-plan-daily-plan-detail';
import type { InfrastructurePlanFacilityDetail } from '@/domain/read-model/infrastructure-plan-detail/details/infrastructure-plan-facility-detail';
import type { InfrastructurePlanMetricsDetail } from '@/domain/read-model/infrastructure-plan-detail/details/infrastructure-plan-metrics-detail';
import type { InfrastructurePlanGreedyWeights } from '@/domain/read-model/infrastructure-plan-detail/infrastructure-plan-greedy-weights';
import { UllUUID } from '@ull-tfg/ull-tfg-typescript';

/**
 * Read-only infrastructure plan detail consumed by the views.
 */
export class InfrastructurePlanDetail {
  constructor(
    public readonly id: UllUUID | null,
    public readonly executedAt: string,
    public readonly period: number | null,
    public readonly numberOfDays: number | null,
    public readonly status: FacilityStatus | null,
    public readonly metrics: InfrastructurePlanMetricsDetail,
    public readonly facilities: InfrastructurePlanFacilityDetail[],
    public readonly containerStateMonitoring: InfrastructurePlanContainerDailyStateDetail[],
    public readonly validityState: InfrastructurePlanValidityState,
    public readonly executionState: InfrastructurePlanExecutionState,
    public readonly failureReason: string | null,
    public readonly executionRequestJson: string | null,
    public readonly collectionStartTime: string | null = null,
    public readonly averageTransferTimeMinutes: number | null = null,
    public readonly greedyWeights: InfrastructurePlanGreedyWeights | null = null,
    public readonly maxDailyDistanceKilometers: number | null = null,
  ) {}

  /**
   * @returns Whether the algorithm has not finished yet for this plan (queued or running)
   */
  isExecutionInProgress(): boolean {
    return isInfrastructurePlanExecutionInProgress(this.executionState);
  }

  /**
   * Flatten all daily plans from the facilities.
   *
   * @returns All daily plans across every facility
   */
  getDailyPlans(): InfrastructurePlanDailyPlanDetail[] {
    return this.facilities.flatMap((facility) => facility.dailyPlans);
  }

  /**
   * Return all daily plans that belong to a plan day.
   *
   * @param planDay The planning day within the execution horizon
   * @returns Daily plans scheduled for the given day
   */
  getDailyPlansForDay(planDay: number): InfrastructurePlanDailyPlanDetail[] {
    return this.getDailyPlans().filter((dailyPlan) => dailyPlan.planDay === planDay);
  }

  /**
   * Return the facilities that have daily plans on the provided day.
   *
   * @param planDay The planning day within the execution horizon
   * @returns Facilities with at least one daily plan on the given day
   */
  getFacilitiesForDay(planDay: number): InfrastructurePlanFacilityDetail[] {
    const dailyPlanFacilityIds = new Set(
      this.getDailyPlansForDay(planDay).map((dailyPlan) => dailyPlan.facilityId.getValue()),
    );

    return this.facilities.filter((facility) => dailyPlanFacilityIds.has(facility.id.getValue()));
  }

  /**
   * Return the facility that matches the provided identifier.
   *
   * @param facilityId Facility identifier as UUID value object or string
   * @returns Matching facility detail, or undefined when not found
   */
  getFacilityById(facilityId: UllUUID | string): InfrastructurePlanFacilityDetail | undefined {
    const targetId = typeof facilityId === 'string' ? facilityId : facilityId.getValue();
    return this.facilities.find((facility) => facility.id.getValue() === targetId);
  }

  /**
   * Return all monitoring rows that overflow.
   *
   * @returns Container daily state rows in OVERFLOWED status
   */
  getOverflowedContainerStates(): InfrastructurePlanContainerDailyStateDetail[] {
    return this.containerStateMonitoring.filter((state) => state.status === 'OVERFLOWED');
  }
}
