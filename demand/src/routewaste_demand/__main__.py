"""Entry point of the demand worker: ``python -m routewaste_demand``."""

from __future__ import annotations

import logging
import signal
import sys
import time

from .adapter.geojson_population_grid import load_population_grid
from .domain.voronoi_demand import VoronoiDemandPredictor
from .logging_config import configure_logging
from .messaging.health import HealthServer, WorkerHealth
from .messaging.request_handler import DemandRequestHandler
from .messaging.worker import DemandWorker
from .settings import WorkerSettings

LOGGER = logging.getLogger("routewaste_demand")
EXIT_CONFIGURATION_ERROR = 2
SECONDS_TO_MILLIS = 1_000


def main() -> int:
    """Loads the population grid, starts the health server and consumes requests."""
    settings = WorkerSettings.from_environment()
    configure_logging(settings.log_format, settings.worker_name)
    started = time.perf_counter()
    try:
        grid = load_population_grid(settings.grid_path)
    except (OSError, ValueError) as error:
        LOGGER.error("Could not load the population grid %s: %s", settings.grid_path, error)
        return EXIT_CONFIGURATION_ERROR
    LOGGER.info(
        "Population grid %s loaded: %d cells, %.0f inhabitants, %.0f m cells (%.0f ms)",
        grid.name, grid.size, grid.total_population, grid.cell_size_meters,
        (time.perf_counter() - started) * SECONDS_TO_MILLIS,
    )
    health = WorkerHealth()
    health_server = HealthServer(health, settings.health_port)
    health_server.start()
    worker = DemandWorker(settings, DemandRequestHandler(VoronoiDemandPredictor(grid), settings.worker_name), health)

    def shutdown(signum, _frame) -> None:
        LOGGER.info("Signal %d received, stopping", signum)
        worker.stop()

    signal.signal(signal.SIGTERM, shutdown)
    signal.signal(signal.SIGINT, shutdown)
    try:
        worker.run()
    finally:
        health_server.stop()
    return 0


if __name__ == "__main__":
    sys.exit(main())
