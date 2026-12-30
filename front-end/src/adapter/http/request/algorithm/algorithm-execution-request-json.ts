import type { FacilityVehicleJson } from './facility-vehicle-json';
import type { FacilityVehicleCommand } from '@/adapter/http/request/algorithm/facility-vehicle-command';
import type { CreateAlgorithmCommand } from '@/application/model/algorithm-management/create-algorithm/create-algorithm-command';

/**
 * AlgorithmExecutionRequestJson
 *
 * Represents the JSON body sent to the backend when executing the algorithm.
 * Contains primitive types only so it can be serialized directly to JSON.
 */
export class AlgorithmExecutionRequestJson {
  /**
   * Array of facilities with their respective selected vehicles
   */
  facilitiesWithVehicles: FacilityVehicleJson[];

  /**
   * Array of container IDs to include in the algorithm execution
   */
  selectedContainerIds: string[];

  /**
   * Number of days for the algorithm to plan deliveries
   */
  numberOfDays: number;

  /**
   * Average pickup time in minutes for collecting a container
   */
  averagePickupTimeMinutes: number;

  /**
   * Time when the collection workday starts, expressed as "HH:mm"
   */
  collectionStartTime: string;

  /**
   * Average time in minutes a vehicle takes to move between two points
   */
  averageTransferTimeMinutes: number;

  /**
   * Greedy scoring weight for the distance component
   */
  distanceWeight: number;

  /**
   * Greedy scoring weight for the fill component
   */
  fillWeight: number;

  /**
   * Maximum distance in kilometres every truck may drive per day (straight-line, return included)
   */
  maxDailyDistanceKilometers: number;

  /**
   * Optional maximum budget to send to backend
   */
  maxBudget?: {
    amount: number;
    currency: string;
  };

  /**
   * Optional daily demand prediction from the population heatmap
   */
  demandPrediction?: {
    radiusMeters: number;
    cellSubdivisions: number;
    litersPerInhabitantPerDay: number;
  };

  constructor(
    facilitiesWithVehicles: FacilityVehicleJson[],
    selectedContainerIds: string[],
    numberOfDays: number,
    averagePickupTimeMinutes: number,
    collectionStartTime: string,
    averageTransferTimeMinutes: number,
    distanceWeight: number,
    fillWeight: number,
    maxDailyDistanceKilometers: number,
    maxBudget?: { amount: number; currency: string },
    demandPrediction?: { radiusMeters: number; cellSubdivisions: number; litersPerInhabitantPerDay: number }
  ) {
    this.facilitiesWithVehicles = facilitiesWithVehicles;
    this.selectedContainerIds = selectedContainerIds;
    this.numberOfDays = numberOfDays;
    this.averagePickupTimeMinutes = averagePickupTimeMinutes;
    this.collectionStartTime = collectionStartTime;
    this.averageTransferTimeMinutes = averageTransferTimeMinutes;
    this.distanceWeight = distanceWeight;
    this.fillWeight = fillWeight;
    this.maxDailyDistanceKilometers = maxDailyDistanceKilometers;
    this.maxBudget = maxBudget;
    this.demandPrediction = demandPrediction;
  }

  /**
   * Map a CreateAlgorithmCommand (domain input) into this DTO.
   * Converts UllUUID objects to string representations for JSON serialization.
   * @param data The CreateAlgorithmCommand containing UllUUID objects to convert.
   * @returns A new AlgorithmExecutionRequestJson instance with string values for serialization.
   */
  public static toRequest(data: CreateAlgorithmCommand): AlgorithmExecutionRequestJson {
    const facilitiesWithVehicles: FacilityVehicleJson[] = data.facilitiesWithVehicles.map(
      (facility: FacilityVehicleCommand) => ({
        facilityId: facility.facilityId.toString(),
        selectedVehicleIds: facility.selectedVehicleIds.map((id) => id.toString()),
      })
    );

    const selectedContainerIds = data.selectedContainerIds.map((id) => id.toString());

    const maxBudget = data.maxBudget ? { amount: data.maxBudget.amount, currency: data.maxBudget.currency } : undefined;
    const demandPrediction = data.demandPrediction
      ? {
          radiusMeters: data.demandPrediction.radiusMeters,
          cellSubdivisions: data.demandPrediction.cellSubdivisions,
          litersPerInhabitantPerDay: data.demandPrediction.litersPerInhabitantPerDay,
        }
      : undefined;

    return new AlgorithmExecutionRequestJson(
      facilitiesWithVehicles,
      selectedContainerIds,
      data.numberOfDays,
      data.averagePickupTimeMinutes,
      data.collectionStartTime,
      data.averageTransferTimeMinutes,
      data.greedyWeights.distanceWeight,
      data.greedyWeights.fillWeight,
      data.maxDailyDistanceKilometers,
      maxBudget,
      demandPrediction
    );
  }
}
