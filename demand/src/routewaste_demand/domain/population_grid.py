"""Population grid: cells with their population, centre and geometry."""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np
import shapely
from scipy.spatial import cKDTree

from .geo import LocalProjection

#: The grid covers the convex hull of its populated cells grown by this margin; containers outside
#: it are out of coverage (their demand cannot be estimated from this dataset).
COVERAGE_MARGIN_METERS = 1_000.0
COORDINATE_DECIMALS = 6
HALF = 0.5

ERR_EMPTY_GRID = "The population grid has no cells"
ERR_SIZES = "The population grid arrays must have the same length"
ERR_NEGATIVE_POPULATION = "The population grid has cells with negative population"


@dataclass(frozen=True)
class CellSamples:
    """Points that share out the population of one cell (its centre, or a sub-grid)."""

    xs: np.ndarray
    ys: np.ndarray


class PopulationGrid:
    """Grid of population cells, projected once to metres and indexed with a ``cKDTree``.

    The grid is loaded once when the worker starts and shared by every request. Cells keep their
    original geometry (to paint the heat map) and a projected copy (to draw sub-cell samples).
    """

    def __init__(
        self,
        name: str,
        cell_ids: list[str],
        population: np.ndarray,
        longitudes: np.ndarray,
        latitudes: np.ndarray,
        geometries: np.ndarray,
    ) -> None:
        count = len(cell_ids)
        if count == 0:
            raise ValueError(ERR_EMPTY_GRID)
        if not (len(population) == len(longitudes) == len(latitudes) == len(geometries) == count):
            raise ValueError(ERR_SIZES)
        if np.any(np.asarray(population) < 0):
            raise ValueError(ERR_NEGATIVE_POPULATION)
        self.name = name
        self.cell_ids = list(cell_ids)
        self.population = np.asarray(population, dtype=float)
        self.longitudes = np.asarray(longitudes, dtype=float)
        self.latitudes = np.asarray(latitudes, dtype=float)
        self.geometries = np.asarray(geometries, dtype=object)
        min_lon, min_lat, max_lon, max_lat = shapely.total_bounds(self.geometries)
        self.projection = LocalProjection(
            (min_lon + max_lon) * HALF, (min_lat + max_lat) * HALF
        )
        self.xs, self.ys = self.projection.forward(self.longitudes, self.latitudes)
        self.tree = cKDTree(np.column_stack((self.xs, self.ys)))
        self.projected_geometries = shapely.transform(
            self.geometries, self.projection.forward_coordinates
        )
        self.cell_size_meters = float(np.sqrt(np.median(shapely.area(self.projected_geometries))))
        self.max_sample_reach_meters = self._max_vertex_distance()
        self.coverage = shapely.buffer(
            shapely.convex_hull(shapely.multipoints(np.column_stack((self.xs, self.ys)))),
            COVERAGE_MARGIN_METERS,
        )
        shapely.prepare(self.coverage)
        self._rings: dict[int, tuple[tuple[tuple[float, float], ...], ...]] = {}
        self._samples: dict[tuple[int, int], CellSamples] = {}

    @property
    def size(self) -> int:
        """Number of cells."""
        return len(self.cell_ids)

    @property
    def total_population(self) -> float:
        """Population of the whole grid."""
        return float(self.population.sum())

    def covers(self, xs: np.ndarray, ys: np.ndarray) -> np.ndarray:
        """Tells, for projected points, whether they lie inside the area the grid describes."""
        return shapely.contains_xy(self.coverage, xs, ys)

    def rings(self, cell: int) -> tuple[tuple[tuple[float, float], ...], ...]:
        """Exterior rings of a cell in ``(lon, lat)``, rounded and without the closing point."""
        cached = self._rings.get(cell)
        if cached is None:
            geometry = self.geometries[cell]
            parts = shapely.get_parts(geometry)
            cached = tuple(
                tuple(
                    (round(float(lon), COORDINATE_DECIMALS), round(float(lat), COORDINATE_DECIMALS))
                    for lon, lat in shapely.get_coordinates(shapely.get_exterior_ring(part))[:-1]
                )
                for part in parts
            )
            self._rings[cell] = cached
        return cached

    def samples(self, cell: int, subdivisions: int) -> CellSamples:
        """Points sharing out the population of a cell.

        With one subdivision the cell is its centre (the published centroid). With ``n`` it is an
        ``n x n`` grid laid over the cell's oriented envelope (the 250 m square of the dataset
        grid, which is rotated with respect to the meridians) keeping the points that fall inside
        the cell, so cells cut by the coastline only spread their population over land.
        """
        if subdivisions <= 1:
            return CellSamples(np.array([self.xs[cell]]), np.array([self.ys[cell]]))
        key = (cell, subdivisions)
        cached = self._samples.get(key)
        if cached is None:
            cached = self._sub_grid(cell, subdivisions)
            self._samples[key] = cached
        return cached

    def _sub_grid(self, cell: int, subdivisions: int) -> CellSamples:
        polygon = self.projected_geometries[cell]
        corners = shapely.get_coordinates(shapely.oriented_envelope(polygon))[:4]
        if len(corners) < 4:
            return CellSamples(np.array([self.xs[cell]]), np.array([self.ys[cell]]))
        steps = (np.arange(subdivisions) + HALF) / subdivisions
        u, v = np.meshgrid(steps, steps)
        u = u.ravel()[:, None]
        v = v.ravel()[:, None]
        a, b, c, d = corners
        points = (1 - u) * (1 - v) * a + u * (1 - v) * b + u * v * c + (1 - u) * v * d
        inside = shapely.contains_xy(polygon, points[:, 0], points[:, 1])
        if not np.any(inside):
            return CellSamples(np.array([self.xs[cell]]), np.array([self.ys[cell]]))
        return CellSamples(points[inside, 0].copy(), points[inside, 1].copy())

    def _max_vertex_distance(self) -> float:
        coordinates, owners = shapely.get_coordinates(self.projected_geometries, return_index=True)
        dx = coordinates[:, 0] - self.xs[owners]
        dy = coordinates[:, 1] - self.ys[owners]
        return float(np.sqrt(dx * dx + dy * dy).max())
