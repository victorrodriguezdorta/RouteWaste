"""JSON bodies of the demand messaging contract (``contract/schemas/demand-*.schema.json``)."""

from __future__ import annotations

import json
from typing import Any, Mapping

from ..domain.model import (
    DEFAULT_CELL_SUBDIVISIONS,
    DEFAULT_COLOCATION_TOLERANCE_METERS,
    DEFAULT_LITERS_PER_INHABITANT_PER_DAY,
    ContainerInput,
    DemandParameters,
    DemandPrediction,
    DemandRequest,
    DemandRequestError,
)
from ..domain.population_grid import PopulationGrid

ENCODING = "utf-8"
BYTE_ORDER_MARK = "\ufeff"

RADIUS_METERS = "radiusMeters"
CELL_SUBDIVISIONS = "cellSubdivisions"
COLOCATION_TOLERANCE_METERS = "colocationToleranceMeters"
LITERS_PER_INHABITANT_PER_DAY = "litersPerInhabitantPerDay"
CONTAINERS = "containers"
ID = "id"
NAME = "name"
WASTE_TYPE = "wasteType"
CAPACITY_LITERS = "capacityLiters"
LATITUDE = "latitude"
LONGITUDE = "longitude"

ERR_NOT_JSON = "The demand request is not valid JSON: {detail}"
ERR_NOT_OBJECT = "The demand request must be a JSON object"
ERR_REQUIRED = "Field {field} is required"
ERR_NUMBER = "Field {field} must be a number"
ERR_INTEGER = "Field {field} must be an integer"
ERR_TEXT = "Field {field} must be a string"
ERR_OBJECT = "Field {field} must be an object"
ERR_ARRAY = "Field {field} must be an array"


def decode_request(body: bytes | str) -> DemandRequest:
    """Parses and validates a request body."""
    text = body.decode(ENCODING) if isinstance(body, (bytes, bytearray)) else body
    try:
        document = json.loads(text.lstrip(BYTE_ORDER_MARK))
    except json.JSONDecodeError as error:
        raise DemandRequestError(ERR_NOT_JSON.format(detail=error.msg)) from error
    return request_from_dict(document)


def request_from_dict(document: Any) -> DemandRequest:
    """Builds a request from an already parsed JSON document."""
    if not isinstance(document, Mapping):
        raise DemandRequestError(ERR_NOT_OBJECT)
    parameters = DemandParameters(
        radius_meters=_number(document, RADIUS_METERS),
        cell_subdivisions=_integer(document, CELL_SUBDIVISIONS, DEFAULT_CELL_SUBDIVISIONS),
        colocation_tolerance_meters=_number(
            document, COLOCATION_TOLERANCE_METERS, DEFAULT_COLOCATION_TOLERANCE_METERS
        ),
        liters_per_inhabitant_per_day=_number(
            document, LITERS_PER_INHABITANT_PER_DAY, DEFAULT_LITERS_PER_INHABITANT_PER_DAY
        ),
    )
    raw_containers = document.get(CONTAINERS)
    if not isinstance(raw_containers, list):
        raise DemandRequestError(ERR_ARRAY.format(field=CONTAINERS))
    containers = []
    for index, raw in enumerate(raw_containers):
        field = f"{CONTAINERS}[{index}]"
        if not isinstance(raw, Mapping):
            raise DemandRequestError(ERR_OBJECT.format(field=field))
        containers.append(ContainerInput(
            id=_text(raw, ID, prefix=field),
            name=_optional_text(raw, NAME, prefix=field),
            waste_type=_optional_text(raw, WASTE_TYPE, prefix=field),
            capacity_liters=_number(raw, CAPACITY_LITERS, prefix=field),
            latitude=_number(raw, LATITUDE, prefix=field),
            longitude=_number(raw, LONGITUDE, prefix=field),
        ))
    return DemandRequest(tuple(containers), parameters)


def encode_prediction(
    prediction: DemandPrediction, grid: PopulationGrid, predict_millis: int | None = None
) -> bytes:
    """Serializes a prediction as the ``demand.completed`` body."""
    return json.dumps(
        prediction_to_dict(prediction, grid, predict_millis), separators=(",", ":"), ensure_ascii=False
    ).encode(ENCODING)


def prediction_to_dict(
    prediction: DemandPrediction, grid: PopulationGrid, predict_millis: int | None = None
) -> dict[str, Any]:
    """The ``demand.completed`` body as a JSON-compatible dictionary."""
    parameters = prediction.parameters
    document: dict[str, Any] = {
        "dataset": {
            "name": grid.name,
            "cells": grid.size,
            "population": round(grid.total_population, 2),
            "cellSizeMeters": round(grid.cell_size_meters, 1),
        },
        "parameters": {
            RADIUS_METERS: parameters.radius_meters,
            CELL_SUBDIVISIONS: parameters.cell_subdivisions,
            COLOCATION_TOLERANCE_METERS: parameters.colocation_tolerance_meters,
            LITERS_PER_INHABITANT_PER_DAY: parameters.liters_per_inhabitant_per_day,
        },
        "summary": {
            "containers": len(prediction.containers),
            "sites": len(prediction.sites),
            "containersOutOfCoverage": sum(1 for item in prediction.containers if item.out_of_coverage),
            "areaPopulation": prediction.area_population,
            "coveredPopulation": prediction.covered_population,
            "dailyDemandLitersPerDay": round(
                sum(item.daily_demand_liters_per_day for item in prediction.containers), 2
            ),
        },
        "containers": [
            {
                "containerId": item.container.id,
                NAME: item.container.name,
                WASTE_TYPE: item.container.waste_type,
                LATITUDE: item.container.latitude,
                LONGITUDE: item.container.longitude,
                CAPACITY_LITERS: item.container.capacity_liters,
                "siteIndex": item.site_index,
                "capacityShare": item.capacity_share,
                "population": item.population,
                "dailyDemandLitersPerDay": item.daily_demand_liters_per_day,
                "outOfCoverage": item.out_of_coverage,
            }
            for item in prediction.containers
        ],
        "sites": [
            {
                "index": site.index,
                LATITUDE: site.latitude,
                LONGITUDE: site.longitude,
                "containerIds": list(site.container_ids),
                "population": site.population,
                "dailyDemandLitersPerDay": site.daily_demand_liters_per_day,
                "assignedCells": site.assigned_cells,
                "polygon": [list(point) for point in site.polygon],
            }
            for site in prediction.sites
        ],
        "cells": [
            {
                ID: cell.cell_id,
                "population": cell.population,
                LONGITUDE: cell.longitude,
                LATITUDE: cell.latitude,
                "rings": [[list(point) for point in ring] for ring in cell.rings],
                "assignments": [[site, population] for site, population in cell.assignments],
            }
            for cell in prediction.cells
        ],
        "warnings": list(prediction.warnings),
    }
    if predict_millis is not None:
        document["executionMetrics"] = {"predictMillis": int(predict_millis)}
    return document


def _field_name(field: str, prefix: str | None) -> str:
    return f"{prefix}.{field}" if prefix else field


def _number(document: Mapping, field: str, default: float | None = None, prefix: str | None = None) -> float:
    value = document.get(field)
    if value is None:
        if default is None:
            raise DemandRequestError(ERR_REQUIRED.format(field=_field_name(field, prefix)))
        return float(default)
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise DemandRequestError(ERR_NUMBER.format(field=_field_name(field, prefix)))
    return float(value)


def _integer(document: Mapping, field: str, default: int) -> int:
    value = document.get(field)
    if value is None:
        return default
    if isinstance(value, bool) or not isinstance(value, (int, float)) or int(value) != value:
        raise DemandRequestError(ERR_INTEGER.format(field=field))
    return int(value)


def _text(document: Mapping, field: str, prefix: str | None = None) -> str:
    value = document.get(field)
    if value is None:
        raise DemandRequestError(ERR_REQUIRED.format(field=_field_name(field, prefix)))
    if not isinstance(value, str):
        raise DemandRequestError(ERR_TEXT.format(field=_field_name(field, prefix)))
    return value


def _optional_text(document: Mapping, field: str, prefix: str | None = None) -> str | None:
    value = document.get(field)
    if value is None:
        return None
    if not isinstance(value, str):
        raise DemandRequestError(ERR_TEXT.format(field=_field_name(field, prefix)))
    return value
