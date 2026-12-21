<div align="center">

<img src="../front-end/src/assets/images/logo/WhiteLogo.svg" alt="RouteWaste logo" width="320" />

# RouteWaste Observability

**Traces, metrics and logs to measure and compare algorithm execution times**

### Tech Stack

![OpenTelemetry](https://img.shields.io/badge/OpenTelemetry-000000?style=for-the-badge&logo=opentelemetry&logoColor=white)
![Grafana](https://img.shields.io/badge/Grafana-F46800?style=for-the-badge&logo=grafana&logoColor=white)
![Prometheus](https://img.shields.io/badge/Prometheus-E6522C?style=for-the-badge&logo=prometheus&logoColor=white)

![Tempo](https://img.shields.io/badge/Tempo-traces-F46800?style=for-the-badge&logo=grafana&logoColor=white)
![Loki](https://img.shields.io/badge/Loki-logs-F46800?style=for-the-badge&logo=grafana&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-2496ED?style=for-the-badge&logo=docker&logoColor=white)

⬅️ [Back to the main README](../README.md)

</div>

---

This document explains the observability added to RouteWaste: **what** was built, **why** each decision was taken and **how** it works, from the moment an algorithm execution starts in the back-end until its timings appear in Grafana.

## Contents

1. [Why Observability](#why-observability)
2. [Quick Start](#quick-start)
3. [Architecture](#architecture)
4. [The Observability Stack (`grafana/otel-lgtm`)](#the-observability-stack-grafanaotel-lgtm)
5. [Opt-in Design](#opt-in-design)
6. [Automatic Instrumentation (Java Agent)](#automatic-instrumentation-java-agent)
7. [Algorithm Execution Telemetry](#algorithm-execution-telemetry)
8. [Timings Reported by the Algorithm](#timings-reported-by-the-algorithm)
9. [How to Read the Execution Time](#how-to-read-the-execution-time)
10. [Grafana Dashboard](#grafana-dashboard)
11. [Design Decisions and Pitfalls](#design-decisions-and-pitfalls)
12. [First Measurements](#first-measurements)
13. [Back-end Outside Docker](#back-end-outside-docker)
14. [Tests](#tests)
15. [Files Added and Changed](#files-added-and-changed)
16. [Extending It](#extending-it)
17. [Troubleshooting](#troubleshooting)

## Why Observability

The back-end currently runs the planning algorithm with a simple approach: for every execution it launches a short-lived Docker container (`docker run -i sensor-app_algorithm:latest`), sends the problem as JSON through stdin and reads the solution from stdout. In the future this communication is expected to move to a message broker (RabbitMQ) with a long-running algorithm worker.

Before changing the architecture we need **numbers** to answer questions such as:

- How long does an execution take end to end, and how does it vary with the problem size (facilities, vehicles, containers, days)?
- Of that time, how much is the algorithm actually computing, and how much is the cost of starting a container and a JVM?
- Which back-end phase is the slowest (loading entities, building the payload, running the algorithm, persisting the result)?
- After a change (for example, the RabbitMQ runner), is it really faster?

Observability gives a **baseline** today and a way to compare any future implementation against it with the same metrics and the same dashboard.

The three signals used are:

| Signal | What it answers | Stored in |
|--------|-----------------|-----------|
| **Traces** | What happened in *one* execution, step by step, and how long each step took. | Tempo |
| **Metrics** | Aggregated numbers over time: count, mean, percentiles, per phase and per runner. | Prometheus |
| **Logs** | The back-end log lines, linked to the trace of the execution that produced them. | Loki |

## Quick Start

Observability is **off by default**. To start the whole application with it:

```bash
npm run start:observability
```

Then open the dashboard: **http://localhost:3000/d/routewaste-algorithm** (no login needed), run the algorithm from the application (`http://localhost`) and watch the panels fill in (metrics are exported every 10 seconds).

| Command | Description |
|---------|-------------|
| `npm start` | Start the stack **without** observability (default). |
| `npm run start:observability` | Start the stack **with** observability (same as `npm start -- --observability`). |
| `npm run observability:up` | Start only the observability container (for a back-end run outside Docker). |
| `npm run observability:down` | Stop only the observability container. |
| `npm run stop` / `logs` / `status` | Stop / follow logs / show status of every container, observability included. |

| Service | URL |
|---------|-----|
| Grafana dashboard | `http://localhost:3000/d/routewaste-algorithm` |
| Grafana home | `http://localhost:3000` |
| OTLP receiver (gRPC / HTTP) | `localhost:4317` / `localhost:4318` |

Ports can be changed in `.env` with `GRAFANA_PORT`, `OTLP_GRPC_PORT` and `OTLP_HTTP_PORT`.

## Architecture

```
                                   ┌──────────────────────── otel-lgtm container ───────────────────────┐
 ┌──────────────── back-end ────────────────┐                                                        │
 │ Spring Boot                              │  OTLP/HTTP  │  OpenTelemetry   ──► Tempo      (traces)  │
 │  + OpenTelemetry Java agent ─────────────┼────:4318───►│  Collector       ──► Prometheus (metrics) │──► Grafana :3000
 │    (HTTP, MongoDB, @Async, logs, JVM)    │             │                  ──► Loki       (logs)    │    (dashboards)
 │  + AlgorithmExecutionTelemetry           │             └────────────────────────────────────────────┘
 │    (custom spans and histograms)         │
 └──────────────┬───────────────────────────┘
                │ docker run -i (JSON via stdin/stdout)
                ▼
 ┌──────── algorithm container ────────┐
 │ Main measures its own steps and adds│
 │ "executionMetrics" to the JSON      │  ──► read by the back-end and recorded as phases
 └─────────────────────────────────────┘
```

Key ideas:

1. The **back-end** is the only process that talks to the observability stack. It produces telemetry in two ways: automatically (Java agent) and explicitly for the algorithm execution (a small port/adapter in the code).
2. The **algorithm container** lives only a few seconds, so it does not send telemetry itself. Instead it **measures its own steps and returns the timings inside its JSON output**, and the back-end records them.
3. Everything travels using **OTLP** (OpenTelemetry Protocol), the vendor-neutral standard. Replacing `otel-lgtm` with another backend (Jaeger, Elastic, a cloud provider…) would only require changing the endpoint.

## The Observability Stack (`grafana/otel-lgtm`)

[`grafana/otel-lgtm`](https://github.com/grafana/docker-otel-lgtm) is a single Docker image that bundles everything needed to receive and visualize OpenTelemetry data. "LGTM" stands for **L**oki, **G**rafana, **T**empo and **M**imir/Prometheus.

| Component | Version in `0.44.0` | Role |
|-----------|---------------------|------|
| OpenTelemetry Collector | 0.167.0 | Receives OTLP on `4317` (gRPC) and `4318` (HTTP) and routes each signal to its storage. |
| Tempo | 3.1.2 | Stores traces (the path of each request/execution). |
| Prometheus | 3.17.0 | Stores metrics (numbers over time). |
| Loki | 3.7.11 | Stores logs. |
| Grafana | 13.4.0 | Web UI with the data sources already configured and linked (trace ↔ logs ↔ metrics). |

**Why this image.** It is meant for development, demos and testing: one container, no configuration, and the three data sources already linked to each other. For a TFG where the goal is to measure and compare, it gives the full experience of a production observability platform at the cost of one `docker compose` service. Its limits (single node, no high availability, no authentication by default) do not matter here.

How it is configured in [`docker-compose.yml`](../docker-compose.yml):

| Setting | Value | Why |
|---------|-------|-----|
| `image` | `grafana/otel-lgtm:${OTEL_LGTM_VERSION:-0.44.0}` | Pinned version, so the stack is reproducible. |
| `profiles` | `["observability"]` | Only started when observability is requested (see [Opt-in Design](#opt-in-design)). |
| `ports` | `3000`, `4317`, `4318` | Grafana and the OTLP receiver, reachable from the host. |
| `PROMETHEUS_EXTRA_ARGS` | `--enable-feature=created-timestamp-zero-ingestion` | Counts the first execution after a restart (see [Design Decisions](#design-decisions-and-pitfalls)). |
| volume `otel_lgtm_volume:/data` | | Keeps traces, metrics, logs and Grafana settings across restarts. |
| `./observability/grafana/...` mounts | read-only | Provision the RouteWaste dashboard automatically (see below). |
| `healthcheck` | `curl /api/health` on Grafana | Compose knows when the stack is ready. |

**Dashboard provisioning.** Grafana loads dashboards from files at startup. Two files in this folder do that:

| File | Mounted at | Purpose |
|------|-----------|---------|
| [`grafana/provisioning/routewaste-dashboards.yaml`](grafana/provisioning/routewaste-dashboards.yaml) | `/otel-lgtm/grafana/conf/provisioning/dashboards/` | Tells Grafana to load every JSON in `/otel-lgtm/routewaste-dashboards` into a **RouteWaste** folder. |
| [`grafana/dashboards/routewaste-algorithm.json`](grafana/dashboards/routewaste-algorithm.json) | `/otel-lgtm/routewaste-dashboards/` | The dashboard itself, versioned in Git. |

The image's own dashboards (JVM metrics, RED metrics) are still available.

## Opt-in Design

Observability is useful when measuring, but most of the time the application is just run to be used or tested. For that reason it is **disabled unless explicitly requested**: no extra container, no agent in the back-end, no extra memory or startup time, and no export errors when nothing is listening.

It is controlled by two independent switches, and `npm` turns on both at the same time:

| Switch | Where | Effect |
|--------|-------|--------|
| Compose profile `observability` | `otel-lgtm` service | Starts (or not) the observability container. |
| Variable `OTEL_JAVA_AGENT_OPTIONS` | back-end: `JAVA_TOOL_OPTIONS=${OTEL_JAVA_AGENT_OPTIONS:-}` | Empty by default, so the JVM does **not** load the agent. When it contains `-javaagent:/otel/opentelemetry-javaagent.jar`, the agent is loaded. |

Ways to enable it:

| How | When to use it |
|-----|----------------|
| `npm run start:observability` or `npm start -- --observability` | Occasionally, when you want to measure. |
| `OBSERVABILITY=true` in `.env` | If you want `npm start` to always include it. |
| `OTEL_JAVA_AGENT_OPTIONS=-javaagent:/otel/opentelemetry-javaagent.jar docker compose --profile full --profile observability up -d` | Plain Docker Compose without npm. Both parts are needed: with only the profile, Grafana starts but the back-end sends nothing. |

[`scripts/start.mjs`](../scripts/start.mjs) reads the flag (or `OBSERVABILITY` from `.env`), sets `OTEL_JAVA_AGENT_OPTIONS`, adds `--profile observability` to `docker compose up` and prints the Grafana URL (or `Observability: off`).

Other details of the design:

- The back-end declares `depends_on: otel-lgtm` with `required: false`, so it starts the same with or without the observability container.
- The agent is **always inside** the back-end image (`/otel/opentelemetry-javaagent.jar`, about 25 MB). Enabling or disabling observability never requires rebuilding.
- The `back-end-api-test` service (Newman / Playwright) never gets the agent.
- Without the agent, the OpenTelemetry API used by the code is a **no-op**: the back-end behaves exactly as before.

## Automatic Instrumentation (Java Agent)

The [OpenTelemetry Java agent](https://opentelemetry.io/docs/zero-code/java/agent/) (version `2.34.0`, downloaded in [`back-end/Dockerfile`](../back-end/Dockerfile)) is a JAR loaded with `-javaagent`. When the JVM starts, it modifies the bytecode of well-known libraries to produce telemetry **without changing the application code**.

What it captures in RouteWaste:

| Area | Telemetry produced |
|------|--------------------|
| Spring MVC (REST API) | A span per HTTP request (`POST /api/v1/algorithms/execute`…) and the metric `http_server_request_duration_seconds` by route, method and status. |
| MongoDB driver | A span per database command (`find`, `update`, `insert`…), child of the operation that issued it. |
| `@Async` executor | Propagates the trace context to the asynchronous algorithm job, so the job appears **in the same trace** as the HTTP request that started it. |
| Logback | Sends every log line to Loki with `trace_id` and `span_id`, so Grafana can jump from a trace to its logs and back. |
| JVM | Memory, GC, threads, CPU, class loading (`jvm_*` metrics). |

**Why an agent and not a library.** Spring Boot could also be instrumented with Micrometer + OpenTelemetry starters, but that needs several dependencies, configuration for MongoDB and `@Async` propagation, and an extra appender for logs. The agent gives all of it with zero code, is the standard OpenTelemetry approach for Java, and will also instrument the RabbitMQ client automatically when that runner is added. Its only cost is a slightly longer startup, which is why it is opt-in.

Agent configuration (environment variables of the `back-end` service):

| Variable | Value | Meaning |
|----------|-------|---------|
| `JAVA_TOOL_OPTIONS` | `${OTEL_JAVA_AGENT_OPTIONS:-}` | Loads the agent only when observability is enabled. |
| `OTEL_SERVICE_NAME` | `routewaste-back-end` | Name of the service in every signal (`service_name` label in Grafana). |
| `OTEL_RESOURCE_ATTRIBUTES` | `deployment.environment.name=docker` | Extra resource attribute to tell environments apart. |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | `http://otel-lgtm:4318` | Where to send the data (container name inside the Docker network). |
| `OTEL_EXPORTER_OTLP_PROTOCOL` | `http/protobuf` | OTLP over HTTP. |
| `OTEL_METRIC_EXPORT_INTERVAL` | `10000` | Export metrics every 10 s (default 60 s) so the dashboard reacts quickly. |
| `OTEL_INSTRUMENTATION_MICROMETER_ENABLED` | `false` | Avoids duplicated metrics if Micrometer/Actuator is added to the project later. |

## Algorithm Execution Telemetry

The agent knows about HTTP and MongoDB, but it does not know what an "algorithm execution" is or which steps it has. That knowledge is added explicitly in the back-end, following the same **hexagonal architecture** as the rest of the project: the application layer defines what it needs (a port) and an adapter implements it with OpenTelemetry.

```
application/service/algorithm/RunAlgorithmExecutionJobService      (uses the port)
        │
        ▼
application/repository/observability/AlgorithmExecutionTelemetry   (output port, no OpenTelemetry imports)
        ▲
        │ implements
adapter/observability/OpenTelemetryAlgorithmExecutionTelemetry     (OpenTelemetry API)
        ▲
        │ @Bean
configuration/ObservabilityConfiguration                           (GlobalOpenTelemetry + runner name)
```

| Class | Layer | Responsibility |
|-------|-------|----------------|
| `AlgorithmExecutionTelemetry` | application (port) | `startExecution(descriptor)` → returns an observation. |
| `AlgorithmExecutionObservation` | application (port) | `observePhase(phase, operation)`, `recordReportedPhase(phase, duration)`, `markFailed(cause)`, `close()`. It is `AutoCloseable`, so it is used with try-with-resources. |
| `AlgorithmExecutionDescriptor` | application | Problem size: plan id, facilities, vehicles, containers, days. |
| `AlgorithmExecutionPhase` | application | Enum with every measured phase (see below). |
| `OpenTelemetryAlgorithmExecutionTelemetry` | adapter | Creates the tracer, the two histograms and the execution span. |
| `OpenTelemetryAlgorithmExecutionObservation` | adapter | Creates the phase spans, records durations and outcome, ends the spans. |
| `ObservabilityConfiguration` | configuration | Exposes `GlobalOpenTelemetry.get()` (the instance installed by the agent, or a no-op) and builds the adapter with the runner name. |
| `AlgorithmRunner.getRunnerName()` | application (port) | Identifies how the algorithm is run. `AlgorithmDockerRunner` returns `docker-image` (Docker stack) or `docker-compose` (local). |

**Why a port.** The application code does not depend on OpenTelemetry, so it is unit-testable and the telemetry technology can change without touching the business logic. It also keeps Sheriff's `JAVA_HEXAGONAL` rules happy.

### How the job is instrumented

`RunAlgorithmExecutionJobService.run()` wraps the existing pipeline. Simplified:

```java
try (AlgorithmExecutionObservation observation = telemetry.startExecution(describe(command))) {
    try {
        result    = observation.observePhase(RESOLVE_ENTITIES,  () -> executeAlgorithmUseCase.execute(...));
        payload   = observation.observePhase(SERIALIZE_PAYLOAD, () -> payloadSerializer.serialize(...));
        output    = observation.observePhase(RUN_ALGORITHM,     () -> runAlgorithmUseCase.execute(payload));
        recordReportedPhases(observation, output);          // timings measured by the algorithm
        plan      = observation.observePhase(PERSIST_RESULT,    () -> persistUseCase.complete(...));
        notifyPlanUpdated(plan);
    } catch (RuntimeException exception) {
        observation.markFailed(exception);
        markPlanFailed(command, exception);                 // unchanged behaviour
    }
}   // close(): records the total duration with outcome completed/failed and ends the span
```

The behaviour of the job did not change: the same calls, in the same order, with the same error handling. Telemetry never makes a job fail: a failing phase is recorded and the original exception is rethrown unchanged.

### Phases

| Phase (`phase` label) | Measured by | What it covers |
|-----------------------|-------------|----------------|
| `resolve-entities` | back-end | Loading the selected facilities, vehicles and containers from MongoDB. |
| `serialize-payload` | back-end | Building the JSON sent to the algorithm. |
| `run-algorithm` | back-end | Wall time of the whole external run seen by the back-end: create the container, start the JVM, send stdin, compute, read stdout, remove the container. |
| `persist-result` | back-end | Transforming the solution and storing the plan, daily plans, stops and container states. |
| `algorithm-jvm-startup` | algorithm | JVM startup until `main` starts. |
| `algorithm-read-input` | algorithm | Reading the problem JSON from stdin. |
| `algorithm-parse` | algorithm | Parsing the JSON into the algorithm domain. |
| `algorithm-solve` | algorithm | The algorithm itself: clusterization, greedy routing and monitoring. |
| `algorithm-serialize` | algorithm | Converting the solution into JSON. |

### Signals produced

**Traces.** Each execution produces a span `algorithm.execution` with one child span per back-end phase (`algorithm.resolve-entities`, `algorithm.serialize-payload`, `algorithm.run-algorithm`, `algorithm.persist-result`). Because the agent propagates the context through `@Async`, the whole thing hangs from the `POST /api/v1/algorithms/execute` span, and the MongoDB spans hang from the phase that issued them:

```
POST /api/v1/algorithms/execute                       (agent, HTTP)
└── algorithm.execution                               (custom)
    ├── algorithm.resolve-entities
    │   └── find db-application.facilities / vehicles / containers   (agent, MongoDB)
    ├── algorithm.serialize-payload
    ├── algorithm.run-algorithm
    └── algorithm.persist-result
        └── find / update db-application.*            (agent, MongoDB)
```

Attributes of the `algorithm.execution` span:

| Attribute | Example | Meaning |
|-----------|---------|---------|
| `routewaste.plan.id` | `038d982a-…` | Infrastructure plan computed. |
| `routewaste.algorithm.runner` | `docker-image` | Runner used. |
| `routewaste.algorithm.outcome` | `completed` / `failed` | Result. |
| `routewaste.algorithm.facilities` / `vehicles` / `containers` / `days` | `3` / `10` / `10` / `7` | Problem size. |
| `routewaste.algorithm.reported.<key>` | `routewaste.algorithm.reported.solveMillis = 25` | Each timing reported by the algorithm, in ms. |

Phase spans carry `routewaste.algorithm.phase` and `routewaste.algorithm.outcome`. A failed phase or execution gets status `ERROR` and the exception recorded as an event.

**Metrics.** Two histograms (in seconds), exported to Prometheus with these names:

| Prometheus metric | Labels | Recorded |
|-------------------|--------|----------|
| `routewaste_algorithm_execution_duration_seconds_{bucket,sum,count}` | `runner`, `outcome` | Once per execution (total job time). |
| `routewaste_algorithm_phase_duration_seconds_{bucket,sum,count}` | `runner`, `phase`, `outcome` | Once per phase and execution. |

(In the code they are called `routewaste.algorithm.execution.duration` and `routewaste.algorithm.phase.duration`, with unit `s`. Prometheus replaces dots with underscores and adds the `_seconds` suffix.)

**Why both traces and metrics.** Metrics are cheap to aggregate (means, percentiles, trends) but they do not remember individual executions. Traces keep every execution with all its detail, so they are used to compare specific runs. For the same reason, the **problem size and plan id are span attributes and not metric labels**: as labels, each new value would create a new time series (high cardinality). Metric labels are kept to a few fixed values (`runner`, `phase`, `outcome`).

**Histogram buckets.** OpenTelemetry's default buckets are designed for milliseconds (0, 5, 10, 25…), which would put every execution measured in seconds into one or two buckets. The adapter sets explicit boundaries from 5 ms to 300 s (`0.005, 0.01, 0.025, … 60, 120, 300`) so percentiles are meaningful both for fast phases and for long executions.

## Timings Reported by the Algorithm

The algorithm runs in a container that only lives for one execution. Sending telemetry from it would mean adding the agent to that JVM (making every run slower: the very thing we want to measure) or keeping a connection to the collector for a few milliseconds of work. The simpler and more accurate option is to **let the algorithm measure itself and return the result**.

[`algorithm/src/main/java/com/ull/Main.java`](../algorithm/src/main/java/com/ull/Main.java) measures each step with `System.nanoTime()` (and the JVM uptime for startup) and adds an `executionMetrics` object to its JSON output:

```json
{
    "clusters": [ ... ],
    "dailyPlans": [ ... ],
    "executionMetrics": {
        "jvmStartupMillis": 56,
        "readInputMillis": 0,
        "parseMillis": 11,
        "solveMillis": 30,
        "serializeMillis": 5
    }
}
```

| Field | How it is measured |
|-------|--------------------|
| `jvmStartupMillis` | `ManagementFactory.getRuntimeMXBean().getUptime()` at the start of `main`: time the JVM needed to start. |
| `readInputMillis` | Reading stdin (or the argument). |
| `parseMillis` | `new JSONObject(...)` + `DeliveryPlanningProblemJsonFileSupplier`. |
| `solveMillis` | `new Algorithm(problem).run()`. |
| `serializeMillis` | `DeliveryPlanningSolutionToJson.apply(solution)`. |

In the back-end, `RunAlgorithmExecutionJobService.recordReportedPhases()` reads that object (with `org.json`, as `PersistAlgorithmExecutionResultService` already does) and records each field as its `algorithm-*` phase, both in the histogram and as an attribute of the execution span.

The change to the JSON contract is **backward compatible**: the field is optional, the persistence service ignores unknown fields, and if the field is missing or malformed the back-end simply records nothing (a warning is logged; the job never fails because of it).

## How to Read the Execution Time

The timings are nested, which makes it possible to split the total time into parts:

```
algorithm.execution (total)
├── resolve-entities
├── serialize-payload
├── run-algorithm ──────────────────────────────────────────────────────────┐
│     container create/start ─ algorithm-jvm-startup ─ algorithm-read-input │
│     ─ algorithm-parse ─ algorithm-solve ─ algorithm-serialize ─           │
│     stdout transfer ─ container stop/remove                               │
│                                                                           │
│     launch overhead = run-algorithm − (read-input + parse + solve + serialize)
└── persist-result
```

- **`algorithm-solve`** is the pure computation: it is what an algorithm improvement would reduce.
- **Launch overhead** (`run-algorithm` minus the work done inside the process) is the cost of starting a container and a JVM for every execution and moving the data through stdin/stdout. A long-running worker behind RabbitMQ would mostly remove it (the JVM is already started and warm), adding instead the message broker latency.
- **`persist-result`** and **`resolve-entities`** do not depend on how the algorithm is run: they should stay the same when the runner changes, which makes them a good control value.

**Comparing runners.** Every measurement has the `runner` label (`docker-image`, `docker-compose`, and in the future e.g. `rabbitmq`). Running the same problems with both implementations and selecting both in the dashboard's *Runner* variable gives a direct comparison.

> Note: `docker-compose` (back-end run locally with `mvn spring-boot:run`) runs `docker compose build` before each execution, so its `run-algorithm` includes an image build check. Compare it with care; the reference runner is `docker-image`.

## Grafana Dashboard

**RouteWaste → RouteWaste - Ejecución del algoritmo** (`http://localhost:3000/d/routewaste-algorithm`). It uses the time range selected at the top right of Grafana and two variables:

| Variable | Values | Use |
|----------|--------|-----|
| `Runner` | runners seen in the metrics, multi-select, *All* by default | Filter or compare runner implementations. |
| `Ventana` | `5m`, `15m`, `1h` | Window used by the "evolution" panels to compute means. |

| Row / Panel | Source | Question it answers |
|-------------|--------|---------------------|
| **Ejecuciones** | Prometheus | How many executions finished in the selected range? |
| **Fallidas** | Prometheus | How many failed? |
| **Duración media** / **p95 duración** | Prometheus | How long does a completed execution take, typically and in the worst 5 %? |
| **Algoritmo (solve) medio** | Prometheus | How long is the algorithm really computing? |
| **Overhead de lanzamiento medio** | Prometheus | How much is spent launching the container and the JVM? (see formula above) |
| **Duración media por fase** | Prometheus | Where does the time go? |
| **Duración media por runner** | Prometheus | Which runner is faster (total, `run-algorithm`, `algorithm-solve`)? |
| **Duración total** / **Duración media por fase** (time series) | Prometheus | Is it getting faster or slower over time (for example after a change)? |
| **Últimas ejecuciones** | Tempo (TraceQL) | One row per execution with its size, runner, outcome, `solveMillis` and duration. Clicking the trace id opens the waterfall of phases and MongoDB queries. |
| **Logs de ejecuciones del algoritmo** | Loki | Back-end logs about the algorithm; each line links to its trace. |
| **Latencia HTTP p95 por ruta** / **Peticiones por segundo** / **Memoria heap JVM** | Prometheus | General health of the back-end (from the agent). |

Useful queries to explore by hand (Grafana → *Explore*):

```promql
# Mean duration of each phase in the last hour
sum by (phase) (increase(routewaste_algorithm_phase_duration_seconds_sum[1h]))
  / sum by (phase) (increase(routewaste_algorithm_phase_duration_seconds_count[1h]))

# p95 of the total execution time per runner in the last day
histogram_quantile(0.95, sum by (le, runner) (increase(routewaste_algorithm_execution_duration_seconds_bucket[1d])))
```

```traceql
# Executions with more than 100 containers that took longer than 5 seconds
{ name = "algorithm.execution" && span.routewaste.algorithm.containers > 100 && duration > 5s }
```

```logql
# Logs of the back-end containing "ALGORITHM"
{service_name="routewaste-back-end"} |= "ALGORITHM"
```

The dashboard is versioned in [`grafana/dashboards/routewaste-algorithm.json`](grafana/dashboards/routewaste-algorithm.json). It can be edited in the UI (`allowUiUpdates: true`), but to keep a change it must be exported (*Share → Export → Save to file*) and saved over that file; otherwise it is lost when the container is recreated.

## Design Decisions and Pitfalls

| Topic | Decision | Reason |
|-------|----------|--------|
| First execution not counted | Prometheus runs with `--enable-feature=created-timestamp-zero-ingestion` (`PROMETHEUS_EXTRA_ARGS`). | `increase()` needs two samples. A new series (first execution after the back-end starts) starts directly at `count = 1`, so that execution was lost: during testing, 3 executions showed as 1, and the means were skewed. With the flag, Prometheus inserts a `0` sample at the series start time sent by OTLP, and the count becomes exact. |
| Health check noise | Back-end health check: `start_interval: 2s` while starting, then `interval: 30s`. | Every health check is a traced HTTP request with MongoDB queries. Polling every 5 s filled Tempo with noise; now startup is still fast and the noise is 6 times lower. |
| Optional dependency | `depends_on.otel-lgtm.required: false` | The back-end starts the same with or without the observability profile. |
| No telemetry from the algorithm container | The algorithm reports its timings in its output. | A Java agent in a JVM that lives for seconds would distort the times being measured. |
| Low-cardinality labels | Problem size and plan id only as span attributes. | Avoids creating a new Prometheus series per plan. |
| Telemetry never breaks a job | Exceptions are rethrown unchanged; malformed `executionMetrics` are ignored. | Observability must not change the behaviour of the application. |
| Empty `JAVA_TOOL_OPTIONS` | When observability is off, the back-end log shows `Picked up JAVA_TOOL_OPTIONS:` with nothing after it. | It is only the JVM noticing that the variable exists. Nothing is loaded. |
| Large DEBUG logs | With the `dev` profile the back-end logs the full algorithm response (~230 KB) at DEBUG. With observability on, it is also stored in Loki. | Pre-existing logging; consider lowering `es.ull.project` to `INFO` if Loki grows too much. |

## First Measurements

Measured on 2026-12-21 with the Docker stack (`docker-image` runner), 3 facilities, 10 vehicles, 10 containers and 3 to 14 days:

| Measure | Value |
|---------|-------|
| Total execution (`algorithm.execution`) | ~1.7–2.4 s (first execution after startup, cold: ~11 s) |
| `run-algorithm` | ~0.9–1.6 s |
| `algorithm-jvm-startup` | ~50 ms (~310 ms on cold runs) |
| `algorithm-solve` | ~26 ms |
| `algorithm-parse` + `read-input` + `serialize` | ~25 ms |
| Launch overhead | ~1.5 s on average |
| `persist-result` | ~0.8 s |
| `resolve-entities` / `serialize-payload` | ~25 ms / ~3 ms |

Conclusions from this first baseline:

1. **The algorithm computes for a few tens of milliseconds, but the run takes more than one second**: almost all of `run-algorithm` is the cost of launching a container per execution. This is exactly what the planned RabbitMQ worker should remove, and now it can be measured before and after.
2. **Persisting the result costs about as much as running the algorithm**: one trace showed about 380 `find` and 325 `update` MongoDB commands in `persist-result`, a sign of one query per document (N+1) that could be batched.
3. The first execution after starting is much slower (image and JVM caches are cold), so comparisons should discard it or use percentiles.

## Back-end Outside Docker

To measure a back-end started with Maven, start only the observability container and attach the agent manually (the agent sends to `localhost:4318` by default):

```bash
npm run observability:up

mkdir -p back-end/.otel
curl -L -o back-end/.otel/opentelemetry-javaagent.jar \
  https://repo1.maven.org/maven2/io/opentelemetry/javaagent/opentelemetry-javaagent/2.34.0/opentelemetry-javaagent-2.34.0.jar

cd back-end
OTEL_SERVICE_NAME=routewaste-back-end OTEL_EXPORTER_OTLP_PROTOCOL=http/protobuf \
  mvn spring-boot:run -Dspring-boot.run.jvmArguments="-javaagent:.otel/opentelemetry-javaagent.jar"
```

`back-end/.otel/` is ignored by Git. Measurements from this mode carry `runner="docker-compose"`.

## Tests

| Test | What it checks |
|------|----------------|
| `back-end/.../adapter/observability/OpenTelemetryAlgorithmExecutionTelemetryTests` | With an in-memory OpenTelemetry SDK: phase spans are children of the execution span; attributes, histograms and labels are correct; a failing phase is rethrown and marked `failed`/`ERROR`; `close()` is idempotent; invalid constructor arguments are rejected. |
| `back-end/.../application/algorithm/RunAlgorithmExecutionJobServiceTests` | The job records every phase, including those reported by the algorithm (`executionMetrics`), and marks the execution `completed` or `failed`. |
| `back-end/.../application/observability/AlgorithmExecutionPhaseTests` | `fromString`, `isValid`, `indexOf`, reported keys of the phase enum. |

They use `io.opentelemetry:opentelemetry-sdk-testing` (test scope, version managed by Spring Boot). Run them with:

```bash
cd back-end && mvn test -Dtest='OpenTelemetryAlgorithmExecutionTelemetryTests,RunAlgorithmExecutionJobServiceTests,AlgorithmExecutionPhaseTests'
```

Besides the unit tests, the whole flow was checked against the real stack: executions launched through the API, metrics queried in Prometheus, traces in Tempo, logs in Loki, every dashboard query evaluated, and both start modes (with and without observability) verified.

## Files Added and Changed

| File | Change |
|------|--------|
| [`docker-compose.yml`](../docker-compose.yml) | New `otel-lgtm` service (profile `observability`), agent variables and optional dependency in `back-end`, health check intervals, volume `otel_lgtm_volume`. |
| [`back-end/Dockerfile`](../back-end/Dockerfile) | Downloads the OpenTelemetry Java agent into `/otel/`. |
| [`back-end/pom.xml`](../back-end/pom.xml) | `opentelemetry-api` and `opentelemetry-sdk-testing` (test). |
| `back-end/.../application/repository/observability/` | Port: `AlgorithmExecutionTelemetry`, `AlgorithmExecutionObservation`, `AlgorithmExecutionDescriptor`, `AlgorithmExecutionPhase`. |
| `back-end/.../adapter/observability/` | OpenTelemetry adapter: `OpenTelemetryAlgorithmExecutionTelemetry`, `OpenTelemetryAlgorithmExecutionObservation`. |
| `back-end/.../configuration/ObservabilityConfiguration.java` | Spring wiring. |
| `back-end/.../configuration/ServiceConfiguration.java` | Passes the telemetry to `RunAlgorithmExecutionJobService`. |
| `back-end/.../application/service/algorithm/RunAlgorithmExecutionJobService.java` | Instruments the phases and reads `executionMetrics`. |
| `back-end/.../application/repository/algorithm/AlgorithmRunner.java` | New `getRunnerName()` (default `unknown`). |
| `back-end/.../adapter/docker/AlgorithmDockerRunner.java` | Returns `docker-image` or `docker-compose`. |
| [`algorithm/src/main/java/com/ull/Main.java`](../algorithm/src/main/java/com/ull/Main.java) | Measures its steps and adds `executionMetrics` to the output. |
| [`grafana/`](grafana/) | Dashboard and provisioning file. |
| [`scripts/start.mjs`](../scripts/start.mjs) | `--observability` flag / `OBSERVABILITY=true`. |
| [`package.json`](../package.json) | `start:observability`, `observability:up`, `observability:down`; `stop`, `logs`, `status` include the observability profile. |
| [`.env.example`](../.env.example) | `OBSERVABILITY`, `GRAFANA_PORT`, `OTLP_*_PORT`, `OTEL_LGTM_VERSION`. |
| [`.gitignore`](../.gitignore) | `back-end/.otel/`. |

## Extending It

**Add a runner (e.g. RabbitMQ).** Implement `AlgorithmRunner` and override `getRunnerName()` (for example `"rabbitmq"`). Nothing else is needed: every metric, span and dashboard panel will show it as a new runner. The Java agent instruments the RabbitMQ client automatically, so the publish/consume spans will appear inside `algorithm.run-algorithm`. If the worker keeps returning `executionMetrics`, the launch overhead can be compared directly (`jvmStartupMillis` will be close to 0 for a warm worker; it can be omitted).

**Add a back-end phase.** Add a constant to `AlgorithmExecutionPhase` with a `null` reported key and wrap the code with `observation.observePhase(NEW_PHASE, () -> ...)`. It appears automatically in the per-phase panels.

**Add a timing reported by the algorithm.** Add the field to `executionMetrics` in `Main.java` and a constant to `AlgorithmExecutionPhase` whose reported key is that field name. `recordReportedPhases()` picks it up without more changes. If it must be part of the "launch overhead" formula, update the regular expression of that panel.

**Add a dashboard panel.** Edit it in Grafana, export the dashboard JSON and replace `grafana/dashboards/routewaste-algorithm.json`.

**Instrument the front-end.** Not done yet. It could use the OpenTelemetry JavaScript SDK in the browser sending to `:4318` (CORS must be allowed in the collector) to measure the time the user waits until the `plan-updated` event arrives.

## Troubleshooting

| Symptom | Cause / fix |
|---------|-------------|
| Grafana is not reachable on `:3000` | Observability is off. Start with `npm run start:observability`, or check `npm run status`. |
| Grafana works but the dashboard is empty | The back-end was started without the agent (only the profile was enabled). Check `docker logs back-end` for a line `otel.javaagent … version: 2.34.0`. Then run the algorithm at least once and wait about 10 s. |
| *Runner* variable is empty | No algorithm execution has been recorded yet in the selected time range. |
| "Ejecuciones" lower than expected | Check that the time range covers the executions. `increase()` estimates over the range; very short ranges can round down. |
| The RouteWaste dashboard is missing | Check that the two `./observability/grafana/...` mounts exist (paths are relative to the repository root) and look at `docker logs otel-lgtm`. |
| Port `3000`, `4317` or `4318` already in use | Change `GRAFANA_PORT`, `OTLP_GRPC_PORT` or `OTLP_HTTP_PORT` in `.env`. |
| Disk usage grows | Data is kept in the `sensor-app_otel_lgtm_volume` volume. Delete only that volume with `npm run observability:down` followed by `docker volume rm sensor-app_otel_lgtm_volume` (this also deletes Grafana changes not exported). Avoid `docker compose down -v`: it can also delete the MongoDB volume. |
