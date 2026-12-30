"""Loads a population grid from a GeoJSON ``FeatureCollection``.

The bundled dataset is the 250 m grid of Tenerife (INE, 2025): one ``MultiPolygon`` per populated
cell with the properties ``geocode`` (cell id), ``poblacion`` (inhabitants) and ``lon``/``lat``
(cell centre). Any other area can be used with a GeoJSON with the same properties; the property
names can be changed with the arguments of :func:`load_population_grid`.
"""

from __future__ import annotations

import json
from pathlib import Path

import numpy as np
import shapely

from ..domain.population_grid import PopulationGrid

DEFAULT_ID_PROPERTY = "geocode"
DEFAULT_POPULATION_PROPERTY = "poblacion"
DEFAULT_LONGITUDE_PROPERTY = "lon"
DEFAULT_LATITUDE_PROPERTY = "lat"
FEATURES = "features"
PROPERTIES = "properties"
GEOMETRY = "geometry"
FEATURE_COLLECTION = "FeatureCollection"
TYPE = "type"
NAME = "name"
FILE_ENCODING = "utf-8-sig"

ERR_NOT_A_COLLECTION = "{path} is not a GeoJSON FeatureCollection"
ERR_MISSING_POPULATION = "Feature {index} of {path} has no '{property}' property"


def load_population_grid(
    path: str | Path,
    id_property: str = DEFAULT_ID_PROPERTY,
    population_property: str = DEFAULT_POPULATION_PROPERTY,
    longitude_property: str = DEFAULT_LONGITUDE_PROPERTY,
    latitude_property: str = DEFAULT_LATITUDE_PROPERTY,
) -> PopulationGrid:
    """Reads the GeoJSON file and builds the grid.

    Cells without a centre in their properties use the centroid of their geometry, and cells
    without an id are numbered.
    """
    source = Path(path)
    with source.open(encoding=FILE_ENCODING) as stream:
        document = json.load(stream)
    if document.get(TYPE) != FEATURE_COLLECTION or not isinstance(document.get(FEATURES), list):
        raise ValueError(ERR_NOT_A_COLLECTION.format(path=source))
    features = [feature for feature in document[FEATURES] if feature.get(GEOMETRY)]
    geometries = shapely.from_geojson([json.dumps(feature[GEOMETRY]) for feature in features])
    centroids = shapely.centroid(geometries)
    ids: list[str] = []
    population = np.empty(len(features))
    longitudes = np.empty(len(features))
    latitudes = np.empty(len(features))
    for index, feature in enumerate(features):
        properties = feature.get(PROPERTIES) or {}
        if properties.get(population_property) is None:
            raise ValueError(ERR_MISSING_POPULATION.format(
                index=index, path=source, property=population_property))
        population[index] = float(properties[population_property])
        ids.append(str(properties.get(id_property, index)))
        longitude = properties.get(longitude_property)
        latitude = properties.get(latitude_property)
        if longitude is None or latitude is None:
            longitude, latitude = shapely.get_x(centroids[index]), shapely.get_y(centroids[index])
        longitudes[index] = float(longitude)
        latitudes[index] = float(latitude)
    name = str(document.get(NAME) or source.stem)
    return PopulationGrid(name, ids, population, longitudes, latitudes, geometries)
