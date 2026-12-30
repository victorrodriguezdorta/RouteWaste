"""Daily demand of each container: discrete Voronoi diagram of the population grid.

For now every container is treated the same, whatever its waste type, as if nothing were
recycled: a resident takes all the waste to the nearest container.

1. Containers at the same point (closer than ``colocationToleranceMeters``) are grouped into a
   *site*. The ``cKDTree`` is built over sites, so co-located containers do not compete for the
   same cells: their site collects the population and shares it out by capacity.
2. Each cell of the grid (or each of its ``n x n`` sub-cell samples, carrying ``1/n^2`` of its
   population) is assigned to its nearest site with a ``cKDTree`` query limited to the radius. This
   is a discrete Voronoi diagram clipped by the radius: cells farther than the radius from every
   site belong to nobody.
3. The population of a site times the litres per inhabitant and day is the daily demand of the
   site, shared out between its containers in proportion to their capacity.

The exact Voronoi region of each site, clipped by the radius, is computed with Shapely so the map
can draw it over the grid; the demand only depends on the discrete assignment.
"""

from __future__ import annotations

from collections import defaultdict

import numpy as np
import shapely
from scipy.spatial import cKDTree

from .model import (
    CellAssignment,
    ContainerDemand,
    DemandPrediction,
    DemandRequest,
    DemandSite,
)
from .population_grid import COORDINATE_DECIMALS, PopulationGrid

#: Cells shown around the sites, beyond the radius, so the heat map has some context.
DISPLAY_MARGIN_METERS = 500.0
#: Vertices per quarter circle of the radius disk.
DISK_QUAD_SEGMENTS = 16
#: Includes the samples lying exactly on the radius.
RADIUS_TOLERANCE = 1.0 + 1e-9
POPULATION_DECIMALS = 2
DEMAND_DECIMALS = 2
SHARE_DECIMALS = 4
ENVELOPE_FACTOR = 4.0

WARN_OUT_OF_COVERAGE = (
    "{count} container(s) lie outside the area of the population grid {grid}: "
    "their demand is not reliable and is not used"
)
WARN_NO_POPULATION = "{count} container(s) have no population within {radius} m"


class VoronoiDemandPredictor:
    """Predicts the daily demand of containers from a :class:`PopulationGrid`."""

    def __init__(self, grid: PopulationGrid) -> None:
        self.grid = grid

    def predict(self, request: DemandRequest) -> DemandPrediction:
        """Computes the demand of every container of the request."""
        parameters = request.parameters
        radius = parameters.radius_meters
        containers = request.containers
        projection = self.grid.projection
        container_xs, container_ys = projection.forward(
            [container.longitude for container in containers],
            [container.latitude for container in containers],
        )
        covered = self.grid.covers(container_xs, container_ys)

        sites = self._build_sites(request, container_xs, container_ys)
        site_count = len(sites)
        site_xy = np.array([[site.x, site.y] for site in sites])

        sample_xs, sample_ys, sample_weights, sample_cells = self._samples(
            site_xy, radius, parameters.cell_subdivisions
        )
        site_population = np.zeros(site_count)
        site_cells = np.zeros(site_count, dtype=int)
        cell_assignments: dict[int, list[tuple[int, float]]] = defaultdict(list)
        polygons = self._voronoi_polygons(site_xy, radius)

        if sample_xs.size:
            distances, nearest = cKDTree(site_xy).query(
                np.column_stack((sample_xs, sample_ys)),
                k=1,
                distance_upper_bound=radius * RADIUS_TOLERANCE,
            )
            assigned = np.isfinite(distances)
            if np.any(assigned):
                owners = nearest[assigned]
                weights = sample_weights[assigned]
                cells = sample_cells[assigned]
                site_population += np.bincount(owners, weights=weights, minlength=site_count)
                keys = cells.astype(np.int64) * site_count + owners
                unique_keys, inverse = np.unique(keys, return_inverse=True)
                sums = np.bincount(inverse, weights=weights)
                for key, population in zip(unique_keys.tolist(), sums.tolist()):
                    cell, site = divmod(key, site_count)
                    cell_assignments[cell].append((site, population))
                    site_cells[site] += 1

        rate = parameters.liters_per_inhabitant_per_day
        demand_sites = []
        container_demands: dict[int, ContainerDemand] = {}
        for site in sites:
            population = float(site_population[site.index])
            demand = population * rate
            longitude, latitude = projection.inverse(site.x, site.y)
            demand_sites.append(DemandSite(
                index=site.index,
                longitude=round(float(longitude), COORDINATE_DECIMALS),
                latitude=round(float(latitude), COORDINATE_DECIMALS),
                container_ids=tuple(containers[member].id for member in site.members),
                population=round(population, POPULATION_DECIMALS),
                daily_demand_liters_per_day=round(demand, DEMAND_DECIMALS),
                assigned_cells=int(site_cells[site.index]),
                polygon=polygons[site.index],
            ))
            for member, share in zip(site.members, self._capacity_shares(containers, site.members)):
                container_demands[member] = ContainerDemand(
                    container=containers[member],
                    site_index=site.index,
                    capacity_share=round(share, SHARE_DECIMALS),
                    population=round(population * share, POPULATION_DECIMALS),
                    daily_demand_liters_per_day=round(demand * share, DEMAND_DECIMALS),
                    out_of_coverage=not bool(covered[member]),
                )

        ordered_demands = tuple(container_demands[index] for index in range(len(containers)))
        covered_sites = [site.index for site in sites if any(covered[member] for member in site.members)]
        display_xy = site_xy[covered_sites] if covered_sites else site_xy
        cells = self._display_cells(display_xy, radius, cell_assignments)
        return DemandPrediction(
            parameters=parameters,
            containers=ordered_demands,
            sites=tuple(demand_sites),
            cells=cells,
            area_population=round(sum(cell.population for cell in cells), POPULATION_DECIMALS),
            covered_population=round(float(site_population.sum()), POPULATION_DECIMALS),
            warnings=self._warnings(ordered_demands, radius),
        )

    @staticmethod
    def _build_sites(request: DemandRequest, xs: np.ndarray, ys: np.ndarray) -> list["_Site"]:
        """Groups the containers that are at the same point, whatever their waste type."""
        tolerance = request.parameters.colocation_tolerance_meters
        return [
            _Site(
                index=index,
                members=tuple(group),
                x=float(np.mean(xs[group])),
                y=float(np.mean(ys[group])),
            )
            for index, group in enumerate(_colocated_groups(xs, ys, tolerance))
        ]

    def _samples(
        self, site_xy: np.ndarray, radius: float, subdivisions: int
    ) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
        """Population samples of the cells that can lie within the radius of some site."""
        reach = radius * RADIUS_TOLERANCE
        if subdivisions > 1:
            reach += self.grid.max_sample_reach_meters
        neighbours = self.grid.tree.query_ball_point(site_xy, r=reach)
        candidate_cells = sorted({cell for cells in neighbours for cell in cells})
        xs: list[np.ndarray] = []
        ys: list[np.ndarray] = []
        weights: list[np.ndarray] = []
        owners: list[np.ndarray] = []
        for cell in candidate_cells:
            samples = self.grid.samples(cell, subdivisions)
            count = samples.xs.size
            xs.append(samples.xs)
            ys.append(samples.ys)
            weights.append(np.full(count, self.grid.population[cell] / count))
            owners.append(np.full(count, cell, dtype=np.int64))
        if not xs:
            empty = np.array([])
            return empty, empty, empty, np.array([], dtype=np.int64)
        return np.concatenate(xs), np.concatenate(ys), np.concatenate(weights), np.concatenate(owners)

    def _voronoi_polygons(
        self, site_xy: np.ndarray, radius: float
    ) -> list[tuple[tuple[float, float], ...]]:
        """Voronoi region of each site, clipped by its radius disk (in the order of the sites)."""
        points = shapely.points(site_xy)
        disks = shapely.buffer(points, radius, quad_segs=DISK_QUAD_SEGMENTS)
        if len(site_xy) == 1:
            regions = disks
        else:
            envelope = shapely.buffer(
                shapely.envelope(shapely.multipoints(site_xy)), radius * ENVELOPE_FACTOR
            )
            diagram = shapely.voronoi_polygons(
                shapely.multipoints(site_xy), extend_to=envelope, ordered=True
            )
            regions = shapely.intersection(np.asarray(shapely.get_parts(diagram)), disks)
        return [self._ring(_largest_polygon(region, disk)) for region, disk in zip(regions, disks)]

    def _ring(self, polygon) -> tuple[tuple[float, float], ...]:
        lonlat = shapely.transform(polygon, self.grid.projection.inverse_coordinates)
        coordinates = shapely.get_coordinates(shapely.get_exterior_ring(lonlat))[:-1]
        return tuple(
            (round(float(lon), COORDINATE_DECIMALS), round(float(lat), COORDINATE_DECIMALS))
            for lon, lat in coordinates
        )

    def _display_cells(
        self,
        site_xy: np.ndarray,
        radius: float,
        cell_assignments: dict[int, list[tuple[int, float]]],
    ) -> tuple[CellAssignment, ...]:
        """Cells of the map area: the bounding box of the sites inside the grid coverage, grown by
        the radius and a margin."""
        margin = radius + DISPLAY_MARGIN_METERS
        min_x, min_y = site_xy.min(axis=0) - margin
        max_x, max_y = site_xy.max(axis=0) + margin
        grid = self.grid
        inside = (grid.xs >= min_x) & (grid.xs <= max_x) & (grid.ys >= min_y) & (grid.ys <= max_y)
        cells = []
        for cell in np.flatnonzero(inside).tolist():
            cells.append(CellAssignment(
                cell_id=grid.cell_ids[cell],
                population=round(float(grid.population[cell]), POPULATION_DECIMALS),
                longitude=round(float(grid.longitudes[cell]), COORDINATE_DECIMALS),
                latitude=round(float(grid.latitudes[cell]), COORDINATE_DECIMALS),
                rings=grid.rings(cell),
                assignments=tuple(
                    (site, round(population, POPULATION_DECIMALS))
                    for site, population in sorted(cell_assignments.get(cell, []))
                ),
            ))
        return tuple(cells)

    @staticmethod
    def _capacity_shares(containers, members: tuple[int, ...]) -> list[float]:
        """Share of the site demand of each container: proportional to its capacity."""
        capacities = [max(containers[member].capacity_liters, 0.0) for member in members]
        total = sum(capacities)
        if total <= 0:
            return [1.0 / len(members)] * len(members)
        return [capacity / total for capacity in capacities]

    def _warnings(self, demands: tuple[ContainerDemand, ...], radius: float) -> tuple[str, ...]:
        warnings = []
        out_of_coverage = sum(1 for demand in demands if demand.out_of_coverage)
        if out_of_coverage:
            warnings.append(WARN_OUT_OF_COVERAGE.format(count=out_of_coverage, grid=self.grid.name))
        without_population = sum(
            1 for demand in demands if not demand.out_of_coverage and demand.population <= 0
        )
        if without_population:
            warnings.append(WARN_NO_POPULATION.format(count=without_population, radius=round(radius)))
        return tuple(warnings)


class _Site:
    """Site being built: containers at one point."""

    __slots__ = ("index", "members", "x", "y")

    def __init__(self, index: int, members: tuple[int, ...], x: float, y: float):
        self.index = index
        self.members = members
        self.x = x
        self.y = y


def _colocated_groups(xs: np.ndarray, ys: np.ndarray, tolerance: float) -> list[list[int]]:
    """Connected groups of points closer than ``tolerance`` (union-find over ``query_pairs``)."""
    count = len(xs)
    parent = list(range(count))

    def find(item: int) -> int:
        while parent[item] != item:
            parent[item] = parent[parent[item]]
            item = parent[item]
        return item

    if count > 1:
        for first, second in cKDTree(np.column_stack((xs, ys))).query_pairs(r=tolerance):
            root_first, root_second = find(first), find(second)
            if root_first != root_second:
                parent[max(root_first, root_second)] = min(root_first, root_second)
    groups: dict[int, list[int]] = defaultdict(list)
    for item in range(count):
        groups[find(item)].append(item)
    return [groups[root] for root in sorted(groups)]


def _largest_polygon(region, fallback):
    """The region as one polygon: the largest part, or the fallback when it is empty."""
    if region is None or shapely.is_empty(region):
        return fallback
    parts = [part for part in shapely.get_parts(region) if shapely.get_type_id(part) == 3]
    if not parts:
        return fallback
    return max(parts, key=shapely.area)
