"""Command-line predictor: ``python -m routewaste_demand.cli [request.json] [--grid file]``.

Reads a ``demand.request`` body from the file (or stdin) and writes the ``demand.completed`` body
to stdout. Useful to try the predictor without RabbitMQ.
"""

from __future__ import annotations

import argparse
import sys
import time
from pathlib import Path

from .adapter.geojson_population_grid import load_population_grid
from .adapter.json_codec import decode_request, encode_prediction
from .domain.model import DemandRequestError
from .domain.voronoi_demand import VoronoiDemandPredictor
from .settings import DEFAULT_GRID_PATH

EXIT_INVALID_REQUEST = 1
NANOS_PER_MILLI = 1_000_000


def main(arguments: list[str] | None = None) -> int:
    """Runs one prediction."""
    parser = argparse.ArgumentParser(description="Predicts the daily demand of containers.")
    parser.add_argument("request", nargs="?", help="request JSON file (stdin when omitted)")
    parser.add_argument("--grid", default=str(DEFAULT_GRID_PATH), help="population grid GeoJSON")
    options = parser.parse_args(arguments)
    body = Path(options.request).read_bytes() if options.request else sys.stdin.buffer.read()
    grid = load_population_grid(options.grid)
    started = time.perf_counter_ns()
    try:
        prediction = VoronoiDemandPredictor(grid).predict(decode_request(body))
    except DemandRequestError as error:
        print(error, file=sys.stderr)
        return EXIT_INVALID_REQUEST
    elapsed = (time.perf_counter_ns() - started) // NANOS_PER_MILLI
    sys.stdout.buffer.write(encode_prediction(prediction, grid, elapsed))
    sys.stdout.buffer.write(b"\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
