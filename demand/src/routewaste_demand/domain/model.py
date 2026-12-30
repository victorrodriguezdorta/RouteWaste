"""Input and output model of a demand prediction."""

from __future__ import annotations

from dataclasses import dataclass

#: Default litres of waste generated per inhabitant and day. For now every container is treated
#: the same, as if nothing were recycled: all the waste of a resident goes to the nearest
#: container. Orientative value: the sum of the volumes of the usual streams (mixed 4.0, packaging
#: 1.6, paper and cardboard 0.9, organic 0.5, glass 0.2), i.e. the yearly kilograms per inhabitant
#: collected in Spain for each stream divided by a typical bulk density in the container. Every
#: request can override it.
DEFAULT_LITERS_PER_INHABITANT_PER_DAY = 7.2

MIN_RADIUS_METERS = 1.0
MAX_RADIUS_METERS = 10_000.0
DEFAULT_CELL_SUBDIVISIONS = 1
MIN_CELL_SUBDIVISIONS = 1
MAX_CELL_SUBDIVISIONS = 10
DEFAULT_COLOCATION_TOLERANCE_METERS = 5.0
MAX_COLOCATION_TOLERANCE_METERS = 100.0
MAX_LITERS_PER_INHABITANT_PER_DAY = 1_000.0
MAX_CONTAINERS = 50_000
MIN_LATITUDE = -90.0
MAX_LATITUDE = 90.0
MIN_LONGITUDE = -180.0
MAX_LONGITUDE = 180.0

ERR_NO_CONTAINERS = "The request must contain at least one container"
ERR_TOO_MANY_CONTAINERS = "The request contains more than {max} containers"
ERR_RADIUS = "radiusMeters must be between {min} and {max}"
ERR_SUBDIVISIONS = "cellSubdivisions must be an integer between {min} and {max}"
ERR_TOLERANCE = "colocationToleranceMeters must be between 0 and {max}"
ERR_RATE = "litersPerInhabitantPerDay must be between 0 and {max}"
ERR_CONTAINER_ID = "Every container needs an id"
ERR_DUPLICATED_CONTAINER = "Container {id} appears more than once"
ERR_CAPACITY = "Container {id} has a negative capacity"
ERR_LATITUDE = "Container {id} has an invalid latitude"
ERR_LONGITUDE = "Container {id} has an invalid longitude"


class DemandRequestError(ValueError):
    """The request cannot be solved: the message explains why (it is shown to the user)."""


@dataclass(frozen=True)
class ContainerInput:
    """A container whose daily demand is predicted.

    The waste type does not take part in the prediction (every container is treated the same);
    it is only echoed in the result so the map can filter by it.
    """

    id: str
    capacity_liters: float
    latitude: float
    longitude: float
    name: str | None = None
    waste_type: str | None = None

    def __post_init__(self) -> None:
        if not self.id:
            raise DemandRequestError(ERR_CONTAINER_ID)
        if self.capacity_liters < 0:
            raise DemandRequestError(ERR_CAPACITY.format(id=self.id))
        if not MIN_LATITUDE <= self.latitude <= MAX_LATITUDE:
            raise DemandRequestError(ERR_LATITUDE.format(id=self.id))
        if not MIN_LONGITUDE <= self.longitude <= MAX_LONGITUDE:
            raise DemandRequestError(ERR_LONGITUDE.format(id=self.id))


@dataclass(frozen=True)
class DemandParameters:
    """How the population is turned into demand."""

    radius_meters: float
    cell_subdivisions: int = DEFAULT_CELL_SUBDIVISIONS
    colocation_tolerance_meters: float = DEFAULT_COLOCATION_TOLERANCE_METERS
    liters_per_inhabitant_per_day: float = DEFAULT_LITERS_PER_INHABITANT_PER_DAY

    def __post_init__(self) -> None:
        if not MIN_RADIUS_METERS <= self.radius_meters <= MAX_RADIUS_METERS:
            raise DemandRequestError(ERR_RADIUS.format(min=MIN_RADIUS_METERS, max=MAX_RADIUS_METERS))
        if (
            isinstance(self.cell_subdivisions, bool)
            or not isinstance(self.cell_subdivisions, int)
            or not MIN_CELL_SUBDIVISIONS <= self.cell_subdivisions <= MAX_CELL_SUBDIVISIONS
        ):
            raise DemandRequestError(
                ERR_SUBDIVISIONS.format(min=MIN_CELL_SUBDIVISIONS, max=MAX_CELL_SUBDIVISIONS)
            )
        if not 0 <= self.colocation_tolerance_meters <= MAX_COLOCATION_TOLERANCE_METERS:
            raise DemandRequestError(ERR_TOLERANCE.format(max=MAX_COLOCATION_TOLERANCE_METERS))
        if not 0 <= self.liters_per_inhabitant_per_day <= MAX_LITERS_PER_INHABITANT_PER_DAY:
            raise DemandRequestError(ERR_RATE.format(max=MAX_LITERS_PER_INHABITANT_PER_DAY))


@dataclass(frozen=True)
class DemandRequest:
    """Containers and parameters of one prediction."""

    containers: tuple[ContainerInput, ...]
    parameters: DemandParameters

    def __post_init__(self) -> None:
        if not self.containers:
            raise DemandRequestError(ERR_NO_CONTAINERS)
        if len(self.containers) > MAX_CONTAINERS:
            raise DemandRequestError(ERR_TOO_MANY_CONTAINERS.format(max=MAX_CONTAINERS))
        seen: set[str] = set()
        for container in self.containers:
            if container.id in seen:
                raise DemandRequestError(ERR_DUPLICATED_CONTAINER.format(id=container.id))
            seen.add(container.id)


@dataclass(frozen=True)
class ContainerDemand:
    """Predicted demand of one container."""

    container: ContainerInput
    site_index: int
    capacity_share: float
    population: float
    daily_demand_liters_per_day: float
    out_of_coverage: bool


@dataclass(frozen=True)
class DemandSite:
    """Containers at the same point (whatever their waste type): they share one Voronoi region."""

    index: int
    longitude: float
    latitude: float
    container_ids: tuple[str, ...]
    population: float
    daily_demand_liters_per_day: float
    assigned_cells: int
    #: Exterior ring ``[(lon, lat), ...]`` of the Voronoi region clipped by the radius.
    polygon: tuple[tuple[float, float], ...]


@dataclass(frozen=True)
class CellAssignment:
    """A population cell of the map area and how its population was shared out."""

    cell_id: str
    population: float
    longitude: float
    latitude: float
    #: Exterior rings ``[[(lon, lat), ...], ...]`` of the cell (several for multipolygons).
    rings: tuple[tuple[tuple[float, float], ...], ...]
    #: ``(site index, population)`` pairs; several when the samples of the cell (``cellSubdivisions``)
    #: fall in different Voronoi regions.
    assignments: tuple[tuple[int, float], ...]


@dataclass(frozen=True)
class DemandPrediction:
    """Result of a prediction."""

    parameters: DemandParameters
    containers: tuple[ContainerDemand, ...]
    sites: tuple[DemandSite, ...]
    cells: tuple[CellAssignment, ...]
    #: Inhabitants of the cells drawn on the map.
    area_population: float
    #: Inhabitants assigned to some container (within the radius of its site).
    covered_population: float
    warnings: tuple[str, ...]
