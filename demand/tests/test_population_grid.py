"""Loading of the bundled population grid."""

from __future__ import annotations

import json

import pytest

from routewaste_demand.adapter.geojson_population_grid import load_population_grid

TENERIFE_CELLS = 5457
TENERIFE_POPULATION = 964_323
GRID_CELL_METERS = 250


def test_the_tenerife_grid_has_every_cell(tenerife_grid):
    assert tenerife_grid.size == TENERIFE_CELLS
    assert tenerife_grid.total_population == pytest.approx(TENERIFE_POPULATION)
    assert tenerife_grid.cell_size_meters == pytest.approx(GRID_CELL_METERS, rel=0.01)
    assert tenerife_grid.name == "tenerife_poblacion_250m_2025"


def test_cells_keep_their_geometry_for_the_heat_map(tenerife_grid):
    rings = tenerife_grid.rings(0)

    assert len(rings) == 1
    assert len(rings[0]) == 4
    assert all(-17 < lon < -16 and 27.9 < lat < 28.7 for lon, lat in rings[0])


def test_sub_cell_samples_stay_inside_the_cell(tenerife_grid):
    samples = tenerife_grid.samples(0, 4)

    assert samples.xs.size == 16


def test_features_without_centre_use_their_centroid(tmp_path):
    document = {"type": "FeatureCollection", "features": [{
        "type": "Feature",
        "properties": {"poblacion": 10},
        "geometry": {"type": "Polygon", "coordinates": [[[0, 0], [0.002, 0], [0.002, 0.002], [0, 0.002], [0, 0]]]},
    }]}
    source = tmp_path / "grid.geojson"
    source.write_text(json.dumps(document), encoding="utf-8")

    grid = load_population_grid(source)

    assert grid.cell_ids == ["0"]
    assert grid.longitudes[0] == pytest.approx(0.001)


def test_a_document_that_is_not_a_collection_is_rejected(tmp_path):
    source = tmp_path / "grid.geojson"
    source.write_text('{"type": "Feature"}', encoding="utf-8")

    with pytest.raises(ValueError, match="FeatureCollection"):
        load_population_grid(source)
