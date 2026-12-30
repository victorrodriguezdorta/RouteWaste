"""Shared fixtures: a small synthetic grid and the real Tenerife grid."""

from __future__ import annotations

import os
from pathlib import Path

import numpy as np
import pytest
import shapely

from routewaste_demand.adapter.geojson_population_grid import load_population_grid
from routewaste_demand.domain.population_grid import PopulationGrid
from routewaste_demand.settings import DEFAULT_GRID_PATH

#: Origin of the synthetic grid (La Laguna).
ORIGIN_LONGITUDE = -16.3159
ORIGIN_LATITUDE = 28.4874
#: About 98 m east-west and 111 m north-south at this latitude.
CELL_DEGREES = 0.001
CONTRACT_DIR_VARIABLE = "ROUTEWASTE_CONTRACT_DIR"


def square_grid(rows: int, columns: int, population: float = 100.0) -> PopulationGrid:
    """Grid of ``rows x columns`` square cells of ``CELL_DEGREES`` starting at the origin."""
    ids, populations, longitudes, latitudes, geometries = [], [], [], [], []
    for row in range(rows):
        for column in range(columns):
            west = ORIGIN_LONGITUDE + column * CELL_DEGREES
            south = ORIGIN_LATITUDE + row * CELL_DEGREES
            ids.append(f"r{row}c{column}")
            populations.append(population)
            longitudes.append(west + CELL_DEGREES / 2)
            latitudes.append(south + CELL_DEGREES / 2)
            geometries.append(shapely.box(west, south, west + CELL_DEGREES, south + CELL_DEGREES))
    return PopulationGrid("synthetic", ids, np.array(populations), np.array(longitudes),
                          np.array(latitudes), np.array(geometries, dtype=object))


def cell_centre(row: int, column: int) -> tuple[float, float]:
    """``(longitude, latitude)`` of the centre of a cell of :func:`square_grid`."""
    return (ORIGIN_LONGITUDE + (column + 0.5) * CELL_DEGREES,
            ORIGIN_LATITUDE + (row + 0.5) * CELL_DEGREES)


@pytest.fixture(scope="session")
def tenerife_grid() -> PopulationGrid:
    """The bundled 250 m grid of Tenerife."""
    return load_population_grid(DEFAULT_GRID_PATH)


@pytest.fixture(scope="session")
def contract_dir() -> Path:
    """``contract/`` at the repository root (``ROUTEWASTE_CONTRACT_DIR`` to change it)."""
    default = Path(__file__).resolve().parents[2] / "contract"
    return Path(os.environ.get(CONTRACT_DIR_VARIABLE, default))
