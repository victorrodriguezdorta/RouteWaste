"""Local metric projection used to measure distances in metres."""

from __future__ import annotations

import math

import numpy as np

#: Mean Earth radius (IUGG), in metres.
EARTH_RADIUS_METERS = 6_371_008.8
DEGREES_TO_RADIANS = math.pi / 180.0


class LocalProjection:
    """Equirectangular projection centred on an origin, in metres.

    ``x`` grows to the east and ``y`` to the north. Over an island the size of Tenerife (about
    0.6 degrees of latitude) the scale error stays below 0.3 %, a few decimetres for a radius of
    a few hundred metres, which is negligible for a demand estimate and keeps the service free of
    a projection library.
    """

    def __init__(self, origin_longitude: float, origin_latitude: float) -> None:
        self.origin_longitude = float(origin_longitude)
        self.origin_latitude = float(origin_latitude)
        self._meters_per_degree_y = EARTH_RADIUS_METERS * DEGREES_TO_RADIANS
        self._meters_per_degree_x = self._meters_per_degree_y * math.cos(
            self.origin_latitude * DEGREES_TO_RADIANS
        )

    def forward(self, longitudes, latitudes) -> tuple[np.ndarray, np.ndarray]:
        """Projects longitudes and latitudes (degrees) to ``x``/``y`` (metres)."""
        lon = np.asarray(longitudes, dtype=float)
        lat = np.asarray(latitudes, dtype=float)
        x = (lon - self.origin_longitude) * self._meters_per_degree_x
        y = (lat - self.origin_latitude) * self._meters_per_degree_y
        return x, y

    def inverse(self, xs, ys) -> tuple[np.ndarray, np.ndarray]:
        """Converts ``x``/``y`` (metres) back to longitudes and latitudes (degrees)."""
        x = np.asarray(xs, dtype=float)
        y = np.asarray(ys, dtype=float)
        lon = x / self._meters_per_degree_x + self.origin_longitude
        lat = y / self._meters_per_degree_y + self.origin_latitude
        return lon, lat

    def forward_coordinates(self, coordinates: np.ndarray) -> np.ndarray:
        """Projects an ``(n, 2)`` array of ``(lon, lat)`` pairs (for ``shapely.transform``)."""
        x, y = self.forward(coordinates[:, 0], coordinates[:, 1])
        return np.column_stack((x, y))

    def inverse_coordinates(self, coordinates: np.ndarray) -> np.ndarray:
        """Converts an ``(n, 2)`` array of ``(x, y)`` pairs back to ``(lon, lat)``."""
        lon, lat = self.inverse(coordinates[:, 0], coordinates[:, 1])
        return np.column_stack((lon, lat))
