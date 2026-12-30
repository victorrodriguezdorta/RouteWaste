# RouteWaste demand prediction worker

Python microservice that estimates the **daily demand of each container** (litres per day) from a population grid. Before an algorithm execution, the back-end can ask for this estimate and run the algorithm with it. The predicted demand only lives in **that execution**: it replaces the demand of the containers in the algorithm request, and the containers themselves are not changed. The stepper has a checkbox for this in step 3: *"Predecir la demanda diaria con el mapa de calor de población"*.

⬅️ [Back to the main README](../README.md) · 📜 [Messaging contract](../contract/README.md) · 📓 [Work log (Spanish)](../docs/DIARIO.md)

## Method

For now **every container is treated the same, whatever its waste type**, as if nothing were recycled: all the containers of the request compete in one Voronoi diagram and the generation rate is that of mixed waste. The waste type travels in the request and the result only so the map can filter by it.

1. **Sites.** Containers that are at the same point (closer than 5 m, `colocationToleranceMeters`), whatever their type, are grouped into one *site* with union-find over `cKDTree.query_pairs`. Without this step, one co-located container would take the whole population and the others would get nothing.
2. **Discrete Voronoi clipped by the radius.** Each cell of the grid is assigned to its nearest site with a SciPy `cKDTree` query bounded by `radiusMeters` (`distance_upper_bound`). A cell farther than the radius from every site belongs to nobody. With `cellSubdivisions = n` each 250 m cell is split into `n × n` samples, each carrying `1/n²` of its population, so a cell on a boundary can be shared between sites.
3. **Demand.** The population of a site × litres per inhabitant and day = daily demand of the site. It is shared between the containers of the site **in proportion to their capacity**. If every capacity is 0, it is shared equally.
4. **Regions for the map.** The exact Voronoi region of each site is computed with Shapely (`voronoi_polygons`) and intersected with the radius disk. It is only drawn, because the demand depends only on the discrete assignment of step 2.

Coordinates are projected to metres with a local equirectangular projection centred on the grid, which is accurate enough at the scale of an island. A container outside the area of the dataset (the convex hull of the populated cells plus 1 km) is reported with `outOfCoverage: true`. The execution then uses the demand the container already had.

The generation rate (`litersPerInhabitantPerDay`, one number) defaults to **7.2 L per inhabitant and day**: the mixed waste of one inhabitant, the sum of approximate per-stream rates (residual 4.0 + packaging 1.6 + paper and cardboard 0.9 + organic 0.5 + glass 0.2). Those come from the kilograms per inhabitant collected in Spain each year for each stream, divided by a typical bulk density inside the container. It is a starting value to tune, not an official figure, and it can be changed per request and from the stepper.

## Dataset

[`data/tenerife_poblacion_250m_2025.geojson`](data/) is the 250 m population grid of Tenerife (2025): 5,457 populated cells and 964,323 inhabitants. Each feature is a cell polygon with the properties `geocode`, `poblacion`, `lon` and `lat`.

The GeoJSON was chosen over the CSV of the same data because it carries the **geometry of each cell**. The map draws the real cells, which are slightly rotated because the grid comes from a projected reference system. It also gives the cell size used to split cells into samples. The CSV only has the centres. Any other area can be used with a GeoJSON with the same properties (`DEMAND_POPULATION_GRID_PATH`).

## Messaging

The worker consumes `demand.requests` and answers on the `routewaste.demand` exchange (`demand.completed` with the prediction, `demand.failed` with a reason), copying the `routewaste-*` headers of the request. Quorum queues with a delivery limit send poison messages to `*.dead-letter`. The back-end listens there and fails the plan. The contract (AsyncAPI, JSON Schemas, examples) is [`../contract/demand-asyncapi.yaml`](../contract/demand-asyncapi.yaml).

Full flow with the back-end:

```
POST /algorithms/execute {…, demandPrediction: {radiusMeters, cellSubdivisions, litersPerInhabitantPerDay}}
 └─ back-end: plan QUEUED, algorithm payload kept in `pendingalgorithmexecutions`, demand.request ──► demand.requests
                                                                                         │
                         demand worker (this module): cKDTree + Voronoi ◄────────────────┘
                                                                                         │
 back-end ◄── demand.completed (demand.results) ◄────────────────────────────────────────┘
   ├─ stores the prediction with the demand each container had in the request (`demandpredictions`,
   │  GET /infrastructure-plans/{id}/demand-prediction); the containers are not changed
   └─ puts the predicted demand of the covered containers in the pending payload and publishes
      algorithm.request (same ticket) ──► algorithm workers
```

Only the `rabbitmq` runner supports it. With the `docker` runner (and in the `api-test` stack) a request with `demandPrediction` gets **503** and its plan fails.

## Running it

Python 3.11 or later (tested with 3.12).

```bash
cd demand
python -m venv .venv
.venv/Scripts/python -m pip install -r requirements-dev.txt    # Windows (.venv/bin/python on Linux/macOS)

.venv/Scripts/python -m pytest                                  # unit + contract tests (pytest adds src/ to the path)
export PYTHONPATH=src                                           # the package is not installed: PowerShell $env:PYTHONPATH = 'src'
.venv/Scripts/python -m routewaste_demand.cli ../contract/examples/demand-request.example.json > prediction.json
.venv/Scripts/python -m routewaste_demand                       # worker: needs RabbitMQ (npm run rabbitmq:up)
```

In Docker it is the `demand-worker` service of `docker-compose.yml` (image `sensor-app_demand:latest`, built by `npm start`). It runs `DEMAND_WORKERS` replicas (default 1) with a `DEMAND_WORKER_MEMORY` limit (default 512m). Its health check is `/health/ready`: the grid is loaded and the worker consumes from RabbitMQ.

| Variable | Default | Meaning |
|---|---|---|
| `RABBITMQ_HOST` / `RABBITMQ_PORT` | `localhost` / `5672` | Broker. |
| `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` / `RABBITMQ_VIRTUAL_HOST` | `routewaste` / `routewaste` / `/` | Credentials. |
| `DEMAND_WORKER_PREFETCH` | `1` | Unacknowledged requests per worker. |
| `DEMAND_WORKER_HEALTH_PORT` | `8091` | `/health/live` and `/health/ready`. |
| `DEMAND_WORKER_LOG_FORMAT` | `text` | `text` or `json` (one document per line, with `planId` and `worker`). |
| `DEMAND_WORKER_NAME` | host name | Value of the `routewaste-demand-worker` header. |
| `DEMAND_POPULATION_GRID_PATH` | `data/tenerife_poblacion_250m_2025.geojson` | Population grid. |

## Code

| Path | Content |
|---|---|
| `src/routewaste_demand/domain/` | `model.py` (request, sites, prediction; validation), `geo.py` (local projection), `population_grid.py` (cells, coverage, samples), `voronoi_demand.py` (the predictor). |
| `src/routewaste_demand/adapter/` | GeoJSON loader and JSON codec of the contract. |
| `src/routewaste_demand/messaging/` | Topology constants, request handler (contract version, `completed`/`failed`), pika worker, health server. |
| `src/routewaste_demand/cli.py`, `__main__.py` | Command line predictor and worker entry point. |
| `tests/` | Predictor, grid, request handler and contract tests (`test_contract.py` also regenerates `contract/examples/demand-result.example.json` with `ROUTEWASTE_CONTRACT_REGENERATE=true`). |
