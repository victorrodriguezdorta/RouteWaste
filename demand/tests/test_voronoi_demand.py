"""Discrete Voronoi demand prediction on a synthetic grid of ~100 m cells."""

from __future__ import annotations

import math

import pytest

from routewaste_demand.domain.model import (
    ContainerInput,
    DemandParameters,
    DemandRequest,
    DemandRequestError,
)
from routewaste_demand.domain.voronoi_demand import VoronoiDemandPredictor

from conftest import cell_centre, square_grid

RESIDUAL = "RESIDUAL"
GLASS = "GLASS"
DEFAULT_RATE = 7.2
LARGE_RADIUS = 5_000.0


def container(identifier: str, row: int, column: int, waste_type: str | None = RESIDUAL,
              capacity: float = 1000.0, offset=(0.0, 0.0)) -> ContainerInput:
    longitude, latitude = cell_centre(row, column)
    return ContainerInput(identifier, capacity, latitude + offset[1], longitude + offset[0],
                          waste_type=waste_type)


def predict(grid, containers, radius=LARGE_RADIUS, **parameters):
    request = DemandRequest(tuple(containers), DemandParameters(radius_meters=radius, **parameters))
    return VoronoiDemandPredictor(grid).predict(request)


def by_id(prediction):
    return {item.container.id: item for item in prediction.containers}


def test_each_cell_goes_to_the_nearest_container():
    prediction = predict(square_grid(1, 4), [container("west", 0, 0), container("east", 0, 3)])

    demands = by_id(prediction)
    assert demands["west"].population == pytest.approx(200)
    assert demands["east"].population == pytest.approx(200)
    assert demands["west"].daily_demand_liters_per_day == pytest.approx(200 * DEFAULT_RATE)


def test_cells_beyond_the_radius_belong_to_nobody():
    prediction = predict(square_grid(1, 4), [container("west", 0, 0)], radius=150)

    assert by_id(prediction)["west"].population == pytest.approx(200)
    assigned = [cell for cell in prediction.cells if cell.assignments]
    assert len(assigned) == 2
    assert prediction.area_population == pytest.approx(400)


def test_colocated_containers_share_one_site_by_capacity():
    prediction = predict(square_grid(1, 4), [
        container("small", 0, 0, capacity=1000),
        container("large", 0, 0, capacity=3000, offset=(0.00001, 0.0)),
    ])

    demands = by_id(prediction)
    assert len(prediction.sites) == 1
    assert demands["small"].site_index == demands["large"].site_index
    assert demands["small"].capacity_share == pytest.approx(0.25)
    assert demands["small"].population == pytest.approx(100)
    assert demands["large"].population == pytest.approx(300)
    assert demands["large"].daily_demand_liters_per_day == pytest.approx(300 * DEFAULT_RATE)


def test_containers_farther_than_the_tolerance_compete_for_the_cells():
    prediction = predict(square_grid(1, 4), [
        container("first", 0, 0),
        container("second", 0, 0, offset=(0.0002, 0.0)),
    ], colocation_tolerance_meters=5)

    demands = by_id(prediction)
    assert len(prediction.sites) == 2
    assert demands["first"].population == pytest.approx(100)
    assert demands["second"].population == pytest.approx(300)


def test_colocated_containers_without_capacity_share_equally():
    prediction = predict(square_grid(1, 2), [
        container("a", 0, 0, capacity=0),
        container("b", 0, 0, capacity=0),
    ])

    demands = by_id(prediction)
    assert demands["a"].capacity_share == pytest.approx(0.5)
    assert demands["b"].population == pytest.approx(100)


def test_waste_types_do_not_matter_all_containers_compete_together():
    prediction = predict(square_grid(1, 4), [
        container("residual-west", 0, 0, capacity=3000),
        container("glass-west", 0, 0, waste_type=GLASS, capacity=1000),
        container("east", 0, 3, waste_type=None),
    ])

    demands = by_id(prediction)
    assert len(prediction.sites) == 2
    assert demands["glass-west"].site_index == demands["residual-west"].site_index
    assert demands["glass-west"].population == pytest.approx(50)
    assert demands["residual-west"].population == pytest.approx(150)
    assert demands["east"].population == pytest.approx(200)
    assert demands["east"].container.waste_type is None
    assert prediction.covered_population == pytest.approx(400)


@pytest.mark.parametrize("subdivisions", [1, 3, 5])
def test_subdivisions_keep_the_population(subdivisions):
    prediction = predict(square_grid(3, 3), [
        container("a", 0, 0), container("b", 2, 2), container("c", 1, 2),
    ], cell_subdivisions=subdivisions)

    assert sum(item.population for item in prediction.containers) == pytest.approx(900)


def test_subdivisions_let_two_containers_share_a_cell():
    containers = [
        container("west", 0, 0, offset=(-0.0004, 0.0)),
        container("east", 0, 0, offset=(0.0004, 0.0)),
    ]

    whole = by_id(predict(square_grid(1, 1), containers, cell_subdivisions=1))
    split = by_id(predict(square_grid(1, 1), containers, cell_subdivisions=4))

    assert sorted([whole["west"].population, whole["east"].population]) == pytest.approx([0, 100])
    assert split["west"].population == pytest.approx(50)
    assert split["east"].population == pytest.approx(50)


def test_containers_outside_the_grid_are_flagged():
    prediction = predict(square_grid(2, 2), [
        container("inside", 0, 0),
        container("far", 0, 0, offset=(0.1, 0.0)),
    ], radius=300)

    demands = by_id(prediction)
    assert not demands["inside"].out_of_coverage
    assert demands["far"].out_of_coverage
    assert any("outside the area" in warning for warning in prediction.warnings)


def test_voronoi_polygons_contain_their_site_and_respect_the_radius():
    radius = 250.0
    prediction = predict(square_grid(3, 5), [container("west", 1, 0), container("east", 1, 4)], radius=radius)

    for site in prediction.sites:
        assert len(site.polygon) >= 3
        farthest = max(_meters(site.longitude, site.latitude, lon, lat) for lon, lat in site.polygon)
        assert farthest <= radius * 1.01
    west, east = prediction.sites
    assert max(lon for lon, _ in west.polygon) <= min(lon for lon, _ in east.polygon) + 1e-6


def test_cells_report_who_took_their_population():
    prediction = predict(square_grid(1, 4), [container("west", 0, 0), container("east", 0, 3)])

    assignments = {cell.cell_id: cell.assignments for cell in prediction.cells}
    west_site = by_id(prediction)["west"].site_index
    assert assignments["r0c1"] == ((west_site, 100.0),)
    assert all(len(cell.rings[0]) == 4 for cell in prediction.cells)


def test_the_generation_rate_can_be_overridden():
    prediction = predict(square_grid(1, 1), [container("any", 0, 0, waste_type="BATTERIES")],
                         liters_per_inhabitant_per_day=5.0)

    assert by_id(prediction)["any"].daily_demand_liters_per_day == pytest.approx(500.0)
    assert prediction.parameters.liters_per_inhabitant_per_day == 5.0


def test_the_default_rate_is_the_mixed_waste_of_one_inhabitant():
    assert DemandParameters(radius_meters=100).liters_per_inhabitant_per_day == DEFAULT_RATE


@pytest.mark.parametrize("arguments", [
    {"radius_meters": 0},
    {"radius_meters": 100, "cell_subdivisions": 0},
    {"radius_meters": 100, "cell_subdivisions": 11},
    {"radius_meters": 100, "colocation_tolerance_meters": -1},
    {"radius_meters": 100, "liters_per_inhabitant_per_day": -1},
    {"radius_meters": 100, "liters_per_inhabitant_per_day": 1001},
])
def test_invalid_parameters_are_rejected(arguments):
    with pytest.raises(DemandRequestError):
        DemandParameters(**arguments)


def test_duplicated_containers_are_rejected():
    with pytest.raises(DemandRequestError, match="more than once"):
        DemandRequest((container("a", 0, 0), container("a", 0, 1)), DemandParameters(radius_meters=100))


def test_tenerife_grid_predicts_la_laguna(tenerife_grid):
    request = DemandRequest(
        (ContainerInput("laguna", 1000, 28.4874, -16.3159, waste_type=RESIDUAL),),
        DemandParameters(radius_meters=300),
    )

    prediction = VoronoiDemandPredictor(tenerife_grid).predict(request)

    demand = prediction.containers[0]
    assert not demand.out_of_coverage
    assert 0 < demand.population < tenerife_grid.total_population
    assert demand.daily_demand_liters_per_day == pytest.approx(demand.population * DEFAULT_RATE, abs=0.05)


def _meters(lon1, lat1, lon2, lat2) -> float:
    """Equirectangular distance, enough for a few hundred metres."""
    x = math.radians(lon2 - lon1) * math.cos(math.radians((lat1 + lat2) / 2))
    y = math.radians(lat2 - lat1)
    return 6_371_008.8 * math.hypot(x, y)
