import type {
  ContainerDemandUpdateJson,
  DemandPredictionJsonResponse,
  DemandResultCellJson,
  DemandResultContainerJson,
  DemandResultSiteJson,
} from '@/adapter/http/response/demand-prediction/demand-prediction-json-response';
import type {
  DemandPredictionCell,
  DemandPredictionContainer,
  DemandPredictionCoordinate,
  DemandPredictionDetail,
  DemandPredictionSite,
} from '@/domain/read-model/demand-prediction';

const LONGITUDE_INDEX = 0;
const LATITUDE_INDEX = 1;
const SITE_INDEX = 0;
const POPULATION_INDEX = 1;
const MIN_COORDINATE_LENGTH = 2;
const ZERO = 0;
const EMPTY_TEXT = '';

/**
 * Maps the demand prediction response of the back-end into the {@link DemandPredictionDetail}
 * read model, joining the prediction document of the demand worker with the demand every
 * container had in the execution request.
 */
export class DemandPredictionDetailMapper {
  /**
   * Builds the read model.
   *
   * @param data Response of GET /infrastructure-plans/{id}/demand-prediction
   * @returns Demand prediction detail
   */
  public static toReadModel(data: DemandPredictionJsonResponse): DemandPredictionDetail {
    const prediction = data.prediction ?? {};
    const updates = new Map<string, ContainerDemandUpdateJson>(
      (data.containerUpdates ?? []).map((update) => [update.containerId, update]),
    );
    return {
      infrastructurePlanId: data.infrastructurePlanId,
      predictedAt: data.predictedAt,
      appliedContainers: data.appliedContainers ?? ZERO,
      datasetName: prediction.dataset?.name ?? EMPTY_TEXT,
      cellSizeMeters: prediction.dataset?.cellSizeMeters ?? ZERO,
      radiusMeters: prediction.parameters?.radiusMeters ?? ZERO,
      cellSubdivisions: prediction.parameters?.cellSubdivisions ?? ZERO,
      litersPerInhabitantPerDay: prediction.parameters?.litersPerInhabitantPerDay ?? ZERO,
      areaPopulation: prediction.summary?.areaPopulation ?? ZERO,
      coveredPopulation: prediction.summary?.coveredPopulation ?? ZERO,
      totalDailyDemandLitersPerDay: prediction.summary?.dailyDemandLitersPerDay ?? ZERO,
      containers: (prediction.containers ?? []).map((container) =>
        DemandPredictionDetailMapper.toContainer(container, updates.get(container.containerId)),
      ),
      sites: (prediction.sites ?? []).map((site) => DemandPredictionDetailMapper.toSite(site)),
      cells: (prediction.cells ?? []).map((cell) => DemandPredictionDetailMapper.toCell(cell)),
    };
  }

  /**
   * Maps one container, with its demand in the execution request when the back-end stored it.
   */
  private static toContainer(
    container: DemandResultContainerJson,
    update: ContainerDemandUpdateJson | undefined,
  ): DemandPredictionContainer {
    return {
      containerId: container.containerId,
      name: container.name ?? container.containerId,
      wasteType: container.wasteType ?? null,
      latitude: container.latitude,
      longitude: container.longitude,
      capacityLiters: container.capacityLiters,
      siteIndex: container.siteIndex,
      capacityShare: container.capacityShare,
      population: container.population,
      predictedDemandLitersPerDay: container.dailyDemandLitersPerDay,
      previousDemandLitersPerDay: update ? update.previousDailyDemandLitersPerDay : null,
      applied: update?.applied ?? false,
      outOfCoverage: container.outOfCoverage,
    };
  }

  /**
   * Maps one site and its Voronoi region.
   */
  private static toSite(site: DemandResultSiteJson): DemandPredictionSite {
    return {
      index: site.index,
      latitude: site.latitude,
      longitude: site.longitude,
      containerIds: [...(site.containerIds ?? [])],
      population: site.population,
      dailyDemandLitersPerDay: site.dailyDemandLitersPerDay,
      assignedCells: site.assignedCells,
      polygon: DemandPredictionDetailMapper.toRing(site.polygon ?? []),
    };
  }

  /**
   * Maps one grid cell and its assignments.
   */
  private static toCell(cell: DemandResultCellJson): DemandPredictionCell {
    return {
      id: cell.id,
      population: cell.population,
      longitude: cell.longitude,
      latitude: cell.latitude,
      rings: (cell.rings ?? []).map((ring) => DemandPredictionDetailMapper.toRing(ring)),
      assignments: (cell.assignments ?? []).map((assignment) => ({
        siteIndex: assignment[SITE_INDEX],
        population: assignment[POPULATION_INDEX],
      })),
    };
  }

  /**
   * Keeps the valid longitude / latitude pairs of a ring.
   */
  private static toRing(points: number[][]): DemandPredictionCoordinate[] {
    return points
      .filter((point) => Array.isArray(point) && point.length >= MIN_COORDINATE_LENGTH)
      .map((point) => [point[LONGITUDE_INDEX], point[LATITUDE_INDEX]] as DemandPredictionCoordinate);
  }
}
