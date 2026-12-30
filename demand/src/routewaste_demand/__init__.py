"""RouteWaste daily demand predictor.

Estimates the daily waste demand of each container from a population grid: every grid cell
(or sub-cell sample) is assigned to its nearest container site of the same waste type within a
radius (a discrete Voronoi diagram clipped by the radius, computed with a SciPy ``cKDTree``), and
the population of each site becomes litres per day through a per-capita generation rate.

The package has the same layout as the other RouteWaste modules:

* ``domain``: model, geometry and the predictor itself (no I/O).
* ``adapter``: GeoJSON population grid loader and JSON codec of the messaging contract.
* ``messaging``: RabbitMQ topology, request handler, worker and health server.
"""

__version__ = "1.0.0"
