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

⬅️ [Back to the main README](../README.md) · 📓 [Work log (Spanish)](../docs/DIARIO.md)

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
8. [Worker Telemetry](#worker-telemetry)
9. [Timings Reported by the Algorithm](#timings-reported-by-the-algorithm)
10. [How to Read the Execution Time](#how-to-read-the-execution-time)
11. [Grafana Dashboard](#grafana-dashboard)
12. [Design Decisions and Pitfalls](#design-decisions-and-pitfalls)
13. [First Measurements](#first-measurements)
14. [Load Test (Baseline of the `docker-image` Runner)](#load-test-baseline-of-the-docker-image-runner)
15. [Back-end Outside Docker](#back-end-outside-docker)
16. [Tests](#tests)
17. [Files Added and Changed](#files-added-and-changed)
18. [Extending It](#extending-it)
19. [Troubleshooting](#troubleshooting)

## Why Observability

The back-end first ran the planning algorithm with a simple approach: for every execution it launched a short-lived Docker container (`docker run -i sensor-app_algorithm:latest`), sent the problem as JSON through stdin and read the solution from stdout. Since 2026-12-21 the default runner is **RabbitMQ** with long-lived algorithm workers (see [Runners](#runners)); the Docker runner is kept, only when explicitly requested, to compare both.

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
| `OTEL_JAVA_AGENT_OPTIONS=-javaagent:/otel/opentelemetry-javaagent.jar docker compose --profile full --profile observability up -d` | Plain Docker Compose without npm. Both parts are needed: with only the profile, Grafana starts but the back-end sends nothing. In **Git Bash** prefix it with `MSYS_NO_PATHCONV=1`, otherwise Git Bash rewrites `/otel/...` as `C:/Program Files/Git/otel/...` and the back-end does not start. |

[`scripts/start.mjs`](../scripts/start.mjs) reads the flag (or `OBSERVABILITY` from `.env`), sets `OTEL_JAVA_AGENT_OPTIONS`, adds `--profile observability` to `docker compose up` and prints the Grafana URL (or `Observability: off`).

Other details of the design:

- The back-end declares `depends_on: otel-lgtm` with `required: false`, so it starts the same with or without the observability container.
- The agent is **always inside** the back-end image (`/otel/opentelemetry-javaagent.jar`, about 25 MB). Enabling or disabling observability never requires rebuilding.
- The `back-end-api-test` service (Newman / Playwright) never gets the agent.
- Without the agent, the OpenTelemetry API used by the code is a **no-op**: the back-end behaves exactly as before.

## Automatic Instrumentation (Java Agent)

The [OpenTelemetry Java agent](https://opentelemetry.io/docs/zero-code/java/agent/) (version `2.34.0`, downloaded in [`back-end/Dockerfile`](../back-end/Dockerfile) and [`algorithm/Dockerfile`](../algorithm/Dockerfile)) is a JAR loaded with `-javaagent`. It is attached to the back-end and to the algorithm workers (see [Worker Telemetry](#worker-telemetry)). When the JVM starts, it modifies the bytecode of well-known libraries to produce telemetry **without changing the application code**.

What it captures in RouteWaste:

| Area | Telemetry produced |
|------|--------------------|
| Spring MVC (REST API) | A span per HTTP request (`POST /api/v1/algorithms/execute`…) and the metric `http_server_request_duration_seconds` by route, method and status. |
| MongoDB driver | A span per database command (`find`, `update`, `insert`…), child of the operation that issued it. |
| Executors and RabbitMQ (Spring AMQP) | Propagate the trace context: the `traceparent` header travels with the request message, the worker copies it into its results, and the result listener continues the trace, so an execution appears **in the same trace** as the HTTP request that started it (also with the Docker runner, through its thread pool). |
| Logback | Sends every log line to Loki with `trace_id` and `span_id`, so Grafana can jump from a trace to its logs and back. |
| JVM | Memory, GC, threads, CPU, class loading (`jvm_*` metrics). |

**Why an agent and not a library.** Spring Boot could also be instrumented with Micrometer + OpenTelemetry starters, but that needs several dependencies, configuration for MongoDB, executor and RabbitMQ propagation, and an extra appender for logs. The agent gives all of it with zero code, is the standard OpenTelemetry approach for Java, and also instruments the RabbitMQ client (publish and consume spans). Its only cost is a slightly longer startup, which is why it is opt-in.

Agent configuration (environment variables of the `back-end` service; the `algorithm-worker` service uses the same ones with `OTEL_SERVICE_NAME=routewaste-algorithm-worker`):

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
application/service/algorithm/CompleteAlgorithmExecutionService    (uses the port when an execution ends)
        │
        ▼
application/repository/observability/AlgorithmExecutionTelemetry   (output port, no OpenTelemetry imports)
        ▲
        │ implements
adapter/observability/OpenTelemetryAlgorithmExecutionTelemetry     (OpenTelemetry API)
        ▲
        │ @Bean
configuration/ObservabilityConfiguration                           (GlobalOpenTelemetry)
```

| Class | Layer | Responsibility |
|-------|-------|----------------|
| `AlgorithmExecutionTelemetry` | application (port) | `startExecution(descriptor, startedAt)` → returns an observation whose span and total duration start at `startedAt` (the acceptance of the request). |
| `AlgorithmExecutionObservation` | application (port) | `observePhase(phase, operation)`, `recordPhase(phase, start, end)` (a phase measured earlier, from its timestamps), `recordReportedPhase(phase, duration)`, `markFailed(cause)`, `close()`. It is `AutoCloseable`, so it is used with try-with-resources. |
| `AlgorithmExecutionDescriptor` | application | Plan id, runner name and problem size (facilities, vehicles, containers, days). |
| `AlgorithmExecutionTimeline` / `AlgorithmExecutionTicket` | application (use case) | Milestones of an execution (accepted, entities resolved, payload serialized, dispatched, algorithm started/finished) and the descriptor. The ticket travels with the execution (as RabbitMQ headers, or in memory with the Docker runner). |
| `AlgorithmExecutionPhase` | application | Enum with every measured phase (see below). |
| `OpenTelemetryAlgorithmExecutionTelemetry` | adapter | Creates the tracer, the two histograms and the execution span. |
| `OpenTelemetryAlgorithmExecutionObservation` | adapter | Creates the phase spans, records durations and outcome, ends the spans. |
| `ObservabilityConfiguration` | configuration | Exposes `GlobalOpenTelemetry.get()` (the instance installed by the agent, or a no-op) and builds the adapter. |
| `AlgorithmExecutionDispatcher.getRunnerName()` | application (port) | Identifies how the algorithm is run: `rabbitmq` (workers), `docker-image` (Docker runner in the Docker stack) or `docker-compose` (Docker runner, back-end run locally). It is stored in the descriptor when the request is accepted. |

**Why a port.** The application code does not depend on OpenTelemetry, so it is unit-testable and the telemetry technology can change without touching the business logic. It also keeps Sheriff's `JAVA_HEXAGONAL` rules happy.

### How an execution is instrumented

With RabbitMQ an execution is split between processes and threads: the HTTP request (`StartAlgorithmExecutionService`), a worker, and the result listener (`CompleteAlgorithmExecutionService`). Keeping a span open across them is not possible (the back-end may even restart in between), so each step **writes down when it happened** in an `AlgorithmExecutionTimeline`, and the whole execution is recorded at once when the result arrives:

1. `StartAlgorithmExecutionService` (request thread) notes `acceptedAt`, `entitiesResolvedAt`, `payloadSerializedAt` and `dispatchedAt`. The ticket (descriptor + timeline) is sent as message headers (`routewaste-*`, epoch microseconds).
2. The worker copies those headers into its results and adds `routewaste-algorithm-started-at` / `routewaste-algorithm-finished-at`.
3. `CompleteAlgorithmExecutionService.complete()` (result listener) reads the ticket back and, simplified:

```java
try (AlgorithmExecutionObservation observation = telemetry.startExecution(ticket.descriptor(), timeline.acceptedAt())) {
    recordTimeline(observation, timeline, receivedAt);   // recordPhase(phase, start, end) for each milestone pair
    recordReportedPhases(observation, algorithmResponse); // executionMetrics measured by the algorithm
    try {
        plan = observation.observePhase(PERSIST_RESULT, () -> persistUseCase.complete(...));
        notifyPlanUpdated(plan);
    } catch (RuntimeException exception) {
        observation.markFailed(exception);
        markPlanFailed(...);
    }
}   // close(): total duration from acceptedAt, outcome completed/failed
```

A failed execution (`fail()`) records the same timeline with outcome `failed`. The Docker runner fills the same timeline in memory (`DockerAlgorithmExecutionDispatcher`), so both runners produce exactly the same phases and are comparable. Telemetry never makes an execution fail.

The worker and the back-end use the clock of the same host (Docker containers share the host kernel clock), so the differences between their timestamps are meaningful. With workers on other machines the clocks would have to be synchronized (NTP).

### Phases

| Phase (`phase` label) | Measured by | What it covers |
|-----------------------|-------------|----------------|
| `resolve-entities` | back-end | Loading the selected facilities, vehicles and containers from MongoDB (once, on the request thread). |
| `serialize-payload` | back-end | Building the JSON sent to the algorithm. |
| `create-plan` | back-end | Storing the `QUEUED` plan, notifying it by SSE and publishing the request (with RabbitMQ, until the broker confirms it). With demand prediction it ends when the `demand.request` is published instead. |
| `predict-demand` | back-end → demand worker → back-end | Only for executions with `demandPrediction` (step 3 of the stepper). From the publication of the `demand.request` (header `routewaste-demand-requested-at`) until the algorithm request is published: queue wait and computation in the Python demand worker, delivery of the result, storage of the prediction and update of the pending payload (the containers are not changed). See [`demand/README.md`](../demand/README.md). |
| `queue-wait` | back-end → runner | From the dispatch until the algorithm starts: time in the `algorithm.requests` queue waiting for a free worker (RabbitMQ), or waiting for a thread of the pool (Docker runner). |
| `run-algorithm` | runner | Wall time of the algorithm run. RabbitMQ: measured by the worker, from the delivery to the end of the solve (warm JVM). Docker: create the container, start the JVM, send stdin, compute, read stdout, remove the container. |
| `deliver-result` | runner → back-end | From the end of the run until the back-end receives the result (publish + broker + listener). Close to 0 with the Docker runner. |
| `persist-result` | back-end | Transforming the solution and storing the plan, daily plans, stops and container states. |
| `algorithm-jvm-startup` | algorithm | JVM startup until `main` starts. |
| `algorithm-read-input` | algorithm | Reading the problem JSON from stdin. |
| `algorithm-parse` | algorithm | Parsing the JSON into the algorithm domain. |
| `algorithm-solve` | algorithm | The algorithm itself: clusterization, greedy routing and monitoring. |
| `algorithm-serialize` | algorithm | Converting the solution into JSON. |

### Signals produced

**Traces.** Each execution produces a span `algorithm.execution` with one child span per phase (`algorithm.resolve-entities`, `algorithm.serialize-payload`, `algorithm.create-plan`, `algorithm.predict-demand` when the demand was predicted, `algorithm.queue-wait`, `algorithm.run-algorithm`, `algorithm.deliver-result`, `algorithm.persist-result`). Its start is the acceptance of the request, and the timeline phases keep their real timestamps. With RabbitMQ the agent should continue the trace of the HTTP request through the messages (the worker copies the `traceparent` header into its results), so the expected shape is the following. **Not checked in Tempo yet** with the RabbitMQ runner (the machine had no free RAM for `otel-lgtm` on 2026-12-21); if the result listener starts a new trace instead, the `algorithm.execution` span and its phases are the same, only detached from the POST:

```
POST /api/v1/algorithms/execute                       (agent, HTTP)
├── find db-application.facilities / vehicles / containers   (agent, MongoDB)
├── routewaste.algorithm publish                      (agent, RabbitMQ: the request)
│   └── algorithm.requests process                    (worker agent, RabbitMQ: the worker takes the request)
│       ├── routewaste.algorithm publish              (worker agent: algorithm.started)
│       ├── algorithm.solve                           (worker, custom: WorkerTelemetry)
│       └── routewaste.algorithm publish              (worker agent: algorithm.completed / failed)
│           └── algorithm.results process             (agent, RabbitMQ: the back-end takes the result)
│               └── algorithm.execution               (custom, starts at the acceptance of the request)
│                   ├── algorithm.resolve-entities / serialize-payload / create-plan
│                   ├── algorithm.queue-wait
│                   ├── algorithm.run-algorithm
│                   ├── algorithm.deliver-result
│                   └── algorithm.persist-result
│                       └── find / update db-application.*    (agent, MongoDB)
```

The worker spans need the agent in the worker as well (`OTEL_JAVA_AGENT_OPTIONS`, same as the back-end; see [Worker Telemetry](#worker-telemetry)). Without it the back-end spans are the same, and the result is linked to the request through the `traceparent` header that the worker copies. The worker part is also **not checked in Tempo yet** (no free RAM for `otel-lgtm` on 2026-12-29).

The `algorithm.execution` span starts before its parent (the consume span): it is drawn from the acceptance time, which is what a user waits. Tempo shows it without problems.

Attributes of the `algorithm.execution` span:

| Attribute | Example | Meaning |
|-----------|---------|---------|
| `routewaste.plan.id` | `038d982a-…` | Infrastructure plan computed. |
| `routewaste.algorithm.runner` | `rabbitmq` / `docker-image` | Runner used. |
| `routewaste.algorithm.outcome` | `completed` / `failed` | Result. |
| `routewaste.algorithm.facilities` / `vehicles` / `containers` / `days` | `3` / `10` / `10` / `7` | Problem size. |
| `routewaste.algorithm.reported.<key>` | `routewaste.algorithm.reported.solveMillis = 25` | Each timing reported by the algorithm, in ms. |

Phase spans carry `routewaste.algorithm.phase` and `routewaste.algorithm.outcome`. A failed phase or execution gets status `ERROR` and the exception recorded as an event.

**Metrics.** Two histograms (in seconds), exported to Prometheus with these names:

| Prometheus metric | Labels | Recorded |
|-------------------|--------|----------|
| `routewaste_algorithm_execution_duration_seconds_{bucket,sum,count}` | `runner`, `outcome` | Once per execution (from the acceptance of the request until the result is stored). |
| `routewaste_algorithm_phase_duration_seconds_{bucket,sum,count}` | `runner`, `phase`, `outcome` | Once per phase and execution. |

(In the code they are called `routewaste.algorithm.execution.duration` and `routewaste.algorithm.phase.duration`, with unit `s`. Prometheus replaces dots with underscores and adds the `_seconds` suffix.)

**Why both traces and metrics.** Metrics are cheap to aggregate (means, percentiles, trends) but they do not remember individual executions. Traces keep every execution with all its detail, so they are used to compare specific runs. For the same reason, the **problem size and plan id are span attributes and not metric labels**: as labels, each new value would create a new time series (high cardinality). Metric labels are kept to a few fixed values (`runner`, `phase`, `outcome`).

**Histogram buckets.** OpenTelemetry's default buckets are designed for milliseconds (0, 5, 10, 25…), which would put every execution measured in seconds into one or two buckets. The adapter sets explicit boundaries from 5 ms to 300 s (`0.005, 0.01, 0.025, … 60, 120, 300`) so percentiles are meaningful both for fast phases and for long executions.

## Worker Telemetry

The algorithm workers are a separate service (`routewaste-algorithm-worker`), so they report their own signals instead of only stamping times into the result headers. Like the back-end, all of it is opt-in: without the agent, `GlobalOpenTelemetry` is a no-op and the worker records nothing.

| Signal | Produced by | Content |
|--------|-------------|---------|
| Spans `algorithm.requests process` and `routewaste.algorithm publish` | Agent (RabbitMQ client) | Consumption of each request and publication of `started` / `completed` / `failed`. The consume span continues the trace of the back-end request (`traceparent` header). |
| Span `algorithm.solve` | [`WorkerTelemetry`](../algorithm/src/main/java/com/ull/worker/WorkerTelemetry.java) | One per request, around the algorithm. Attributes `routewaste.plan.id`, `routewaste.worker`, `routewaste.contract.version` and `routewaste.worker.outcome`. Status `ERROR` and the exception as an event when it fails. |
| Counter `routewaste_worker_executions_total` | `WorkerTelemetry` | Requests handled, label `routewaste_worker_outcome`: `completed`, `failed` (the algorithm threw), `timed_out` (it exceeded `ALGORITHM_WORKER_SOLVE_TIMEOUT_SECONDS`, 600 s by default) or `rejected` (unsupported contract version). |
| Histogram `routewaste_worker_solve_duration_seconds` | `WorkerTelemetry` | Solving time of each request, by outcome. |
| `jvm_*` metrics | Agent | Memory, GC and threads of each worker (`service_instance_id` tells replicas apart). |
| Logs | Agent (Logback) | Every log line of the worker, exported to Loki with `trace_id` / `span_id`. On stdout they are JSON (`ALGORITHM_WORKER_LOG_FORMAT=json`) with `planId` and `worker` from the MDC. |

The metric labels are again fixed values (`routewaste_worker_outcome`, `routewaste_worker`); the plan id is only a span attribute.

**Health is not telemetry.** The worker also serves `/health/live` and `/health/ready` on port 8090 ([`WorkerHealthServer`](../algorithm/src/main/java/com/ull/worker/WorkerHealthServer.java)). Readiness means connected to RabbitMQ, consuming `algorithm.requests` and with no stuck execution. Docker Compose uses it as the healthcheck of `algorithm-worker`, so `docker ps` and `npm start` (`up --wait`) show whether the workers can take requests. It works with or without the agent.

## Timings Reported by the Algorithm

With the Docker runner the algorithm runs in a container that only lives for one execution. Sending telemetry from it would mean adding the agent to that JVM (making every run slower: the very thing we want to measure) or keeping a connection to the collector for a few milliseconds of work. The simpler and more accurate option is to **let the algorithm measure itself and return the result**; the RabbitMQ workers do the same, so both runners report the same fields.

[`algorithm/src/main/java/com/ull/AlgorithmPipeline.java`](../algorithm/src/main/java/com/ull/AlgorithmPipeline.java) (shared by the CLI `Main` and the worker) measures each step with `System.nanoTime()` and adds an `executionMetrics` object to its JSON output; [`Main.java`](../algorithm/src/main/java/com/ull/Main.java) adds the JVM startup and the stdin read:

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
| `jvmStartupMillis` | `ManagementFactory.getRuntimeMXBean().getUptime()` at the start of `main`: time the JVM needed to start. Only the CLI (Docker runner): a worker JVM is already running. |
| `readInputMillis` | Reading stdin (or the argument). Only the CLI: the worker receives the message body. |
| `parseMillis` | `new JSONObject(...)` + `DeliveryPlanningProblemJsonFileSupplier`. |
| `solveMillis` | `new Algorithm(problem).run()`. |
| `serializeMillis` | `DeliveryPlanningSolutionToJson.apply(solution)`. |

In the back-end, `CompleteAlgorithmExecutionService.recordReportedPhases()` reads that object (with `org.json`, as `PersistAlgorithmExecutionResultService` already does) and records each field as its `algorithm-*` phase, both in the histogram and as an attribute of the execution span.

The change to the JSON contract is **backward compatible**: the field is optional, the persistence service ignores unknown fields, and if the field is missing or malformed the back-end simply records nothing (a warning is logged; the job never fails because of it).

## How to Read the Execution Time

The timings are nested, which makes it possible to split the total time into parts:

```
algorithm.execution (total, from the acceptance of the request)
├── resolve-entities
├── serialize-payload
├── create-plan
├── predict-demand        only with demandPrediction: Python demand worker + payload update
├── queue-wait            waiting for a free worker (RabbitMQ) or pool thread (Docker)
├── run-algorithm ──────────────────────────────────────────────────────────┐
│     Docker: container create/start ─ algorithm-jvm-startup ─ read-input   │
│     RabbitMQ: (warm JVM, message body already in memory)                  │
│     ─ algorithm-parse ─ algorithm-solve ─ algorithm-serialize ─           │
│     Docker: stdout transfer ─ container stop/remove                       │
│                                                                           │
│     launch overhead = run-algorithm − (read-input + parse + solve + serialize)
├── deliver-result        result message back to the back-end (RabbitMQ)
└── persist-result
```

- **`algorithm-solve`** is the pure computation: it is what an algorithm improvement would reduce.
- **Launch overhead** (`run-algorithm` minus the work done inside the process) is the cost of starting a container and a JVM for every execution and moving the data through stdin/stdout. A long-running RabbitMQ worker removes it (the JVM is already started and warm); the broker latency appears instead in `queue-wait` (when a worker is free) and `deliver-result`.
- **`queue-wait`** grows when there are more simultaneous executions than workers (or pool threads): it is the price of limiting how many run at once, and the reason to add workers.
- **`persist-result`** and **`resolve-entities`** do not depend on how the algorithm is run: they should stay the same when the runner changes, which makes them a good control value.

**Comparing runners.** Every measurement has the `runner` label (`rabbitmq`, `docker-image`, `docker-compose`). Running the same problems with both implementations and selecting both in the dashboard's *Runner* variable gives a direct comparison.

### Runners

| Runner (`runner` label) | Started with | How it runs the algorithm |
|-------------------------|--------------|---------------------------|
| `rabbitmq` (default) | `npm start` | The back-end publishes the request to the durable queue `algorithm.requests`; `ALGORITHM_WORKERS` (1 by default) long-lived workers consume it (prefetch 1) and publish `started` / `completed` / `failed` to `algorithm.results`. An accepted execution survives a restart of the back-end, a worker or the broker. |
| `docker-image` | `npm run start:docker-runner` (`--runner docker`, `ALGORITHM_RUNNER=docker`) | One `docker run -i sensor-app_algorithm:latest` per execution on a pool of `algorithm.docker.max-concurrency` (8) threads. Only to compare: executions waiting in the pool are lost if the back-end restarts (their plans are failed at startup). |
| `docker-compose` | back-end run locally with `algorithm.runner=docker` | Same as `docker-image`, through `docker compose run`. |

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
| **Peticiones del worker por resultado** | Prometheus | How many requests did the workers complete, fail, time out or reject (contract version)? |
| **Cálculo medio en el worker** | Prometheus | How long does a worker spend solving a completed request (`algorithm.solve`)? |
| **Memoria heap de los workers** | Prometheus | Is a worker close to its memory limit (512 MiB container, 75 % heap)? |
| **Logs de los workers** | Loki | Worker logs, with `planId` and the trace id of each execution. |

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
| Log volume sent to Loki | `back-end/src/main/resources/application-dev.yml` sets `es.ull.project` to `INFO` for the `dev` profile (active in Docker). | At `DEBUG` (the default in `application.yml`) the back-end logged the whole payload sent to the algorithm and its whole response, hundreds of KB per execution, all stored in Loki. At `INFO` the algorithm runner and the job only log their milestones (start/end, sizes, exit code): about 0.8 KB per execution. **Still pending:** the MongoDB reading/writing converters (`adapter/mongodb/reader` and `adapter/mongodb/writer`) log one `INFO` line per document, so a 300-container execution still sends about 3,800 lines (≈560 KB) to Loki, mostly `ContainerDailyStateWritingConverter` (2,749) and `ContainerReadingConverter` (900); see [After batching the persistence](#after-batching-the-persistence-2026-12-21). A back-end run locally without profile keeps `DEBUG`. |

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

## Load Test (Baseline of the `docker-image` Runner)

The measurements above come from a few manual executions. To have a **reproducible baseline** before adding RabbitMQ, [`loadtest/run.py`](../loadtest/run.py) launches many executions with different problem sizes and levels of concurrency, always in the same way, so the same script can be run again against the future runner and the results compared row by row.

### What the script does

```
for concurrency in 1, 5, 10, 20:                  (low to high)
    for size in 10, 100, 300 containers:
        stop here if host RAM > limit
        launch `concurrency` POST /api/v1/algorithms/execute at the same instant
        poll the plan list until every plan leaves RUNNING (COMPLETED / FAILED)
        record: time until all finished, failures, median and p95 per execution
delete every test plan and synthetic container
```

| Step | How | Why |
|------|-----|-----|
| Test data | Uses the real containers of the database first. If there are fewer than the largest size, creates synthetic ones through `POST /containers/bulk`, spread around San Cristóbal de La Laguna and Santa Cruz de Tenerife, named `LOADTEST-xxxxx` (also in `gisReference`). All facilities and vehicles are selected (vehicles assigned round-robin), 7 days. | Same selection in every scenario, so only size and concurrency change. The marker makes the synthetic data impossible to confuse with real data. |
| Simultaneous executions | A thread per execution, released together by a `threading.Barrier`. | "N simultaneous executions" really means N requests in the same instant. |
| Execution time | From the moment the POST is sent until the plan is seen as `COMPLETED`/`FAILED`. | It is what a user waits, including the time a job is queued in the back-end. The server-side breakdown is in Grafana. |
| Polling | One `GET /infrastructure-plans` (list, ~300 bytes per plan) every 0.5 s for all plans. | The plan detail weighs ~94 KB; polling it per plan would load the back-end and distort what is being measured. Resolution is therefore 0.5 s. |
| RAM guard | A thread samples host RAM every second (`GlobalMemoryStatusEx` on Windows, `/proc/meminfo` on Linux). Above `--ram-limit` (85 % by default) no new scenario starts; executions in flight are waited for. The script refuses to start if RAM is already above the limit. | The test must not freeze the development machine. Starting at low concurrency means the cheap scenarios are always measured. |
| `docker stats` | Snapshots of every container (back-end, MongoDB, otel-lgtm and the short-lived algorithm containers) written to `docker-stats.jsonl`, tagged with the running scenario. | To relate time and memory: how much the back-end grows, how many algorithm containers run at once. |
| Cleanup | Every plan and synthetic container is written to `loadtest/results/.loadtest-state.json` as soon as it exists. At the end, on Ctrl+C or at the start of the next run, the script waits for test plans still `RUNNING` and deletes them and the `LOADTEST` containers. Real data is never touched (persisting a plan only writes plan collections). | An interrupted run never leaves test data behind. |

Only the Python standard library is used (no `pip install`).

### Usage

With the stack running (ideally with observability, to get the per-phase breakdown):

```bash
npm run start:observability
python loadtest/run.py                                   # 10,100,300 containers x 1,5,10,20
python loadtest/run.py --sizes 10,100 --concurrency 1,5  # smaller run
python loadtest/run.py --ram-limit 92                    # different RAM limit
python loadtest/run.py --cleanup-only                    # delete leftovers of an interrupted run
```

| Option | Default | Meaning |
|--------|---------|---------|
| `--sizes` | `10,100,300` | Containers per plan. |
| `--concurrency` | `1,5,10,20` | Simultaneous executions (always run in ascending order). |
| `--ram-limit` | `85` | Host RAM percentage at which the test stops. |
| `--days` / `--pickup-minutes` | `7` / `10` | Request parameters. |
| `--poll-interval` | `0.5` | Seconds between status checks. |
| `--timeout` | `900` | Maximum seconds per scenario. |
| `--cooldown` | `5` | Pause between scenarios. |
| `--base-url` | `http://localhost:8080/api/v1` | Back-end to test. |
| `--keep` / `--cleanup-only` | | Keep the test data / only delete leftovers. |

Output, in `loadtest/results/<date-time>/` (ignored by Git): `summary.md` (the table), `results.json` (all values, including min/max and error messages), `docker-stats.jsonl` and `ram.csv`. The exit code is `1` when the test stopped early.

### Baseline results (2026-12-21)

Docker stack with observability enabled, `docker-image` runner, 3 facilities, 11 vehicles, 7 days. The machine (16 GB) was already at 87–88 % RAM before starting, so the test was run with `--ram-limit 92`; it stopped by itself after the scenario 300 × 5, when RAM reached 92.2 %. **No execution failed.**

Client view (`loadtest/run.py`):

| Containers | Concurrency | Time until all finished | Failures | Median | p95 |
|-----------:|------------:|------------------------:|---------:|-------:|----:|
| 10 | 1 | 1.56 s | 0/1 | 1.56 s | 1.56 s |
| 100 | 1 | 2.67 s | 0/1 | 2.67 s | 2.67 s |
| 300 | 1 | 4.80 s | 0/1 | 4.80 s | 4.80 s |
| 10 | 5 | 2.15 s | 0/5 | 1.61 s | 2.15 s |
| 100 | 5 | 3.72 s | 0/5 | 3.72 s | 3.72 s |
| 300 | 5 | 5.35 s | 0/5 | 5.35 s | 5.35 s |
| 10 / 100 / 300 | 10 and 20 | not run (RAM limit) | | | |

Server view (mean per execution, from the traces in Tempo):

| Containers | Concurrency | `algorithm.execution` | `resolve-entities` | `run-algorithm` | `persist-result` | `algorithm-solve` | MongoDB commands |
|-----------:|------------:|------:|------:|------:|------:|------:|------:|
| 10 | 1 | 1.05–1.54 s | 0.02–0.04 s | 0.56–0.76 s | 0.46–0.73 s | 24–26 ms | 529 |
| 100 | 1 | 2.56 s | 0.08 s | 0.62 s | 1.84 s | 29 ms | 3,027 |
| 300 | 1 | 4.21 s | 0.13 s | 0.69 s | 3.36 s | 49 ms | 6,589 |
| 10 | 5 | 1.52 s | 0.02 s | 1.08 s | 0.42 s | 41–92 ms | 529 |
| 100 | 5 | 3.22 s | 0.07 s | 1.18 s | 1.94 s | 69–96 ms | 3,027 |
| 300 | 5 | 4.86 s | 0.16 s | 1.54 s | 3.12 s | 102–130 ms | 6,589 |

Peak memory during the test: back-end 812 MiB (335 MiB idle), MongoDB 267 MiB, otel-lgtm 911 MiB; up to 5 algorithm containers at the same time.

How to read it:

1. **The algorithm is not the bottleneck.** `algorithm-solve` takes 25–130 ms even for 300 containers × 7 days. `run-algorithm` stays around 0.6–0.7 s with one execution whatever the size: that is the cost of launching a container and a JVM. With 5 executions at once it grows to 1.1–1.5 s, because the containers compete for CPU while starting. This is the part a RabbitMQ worker should reduce.
2. **Persistence grows with the size of the plan** and dominates large problems: 0.46 s → 1.84 s → 3.36 s, with 529 → 3,027 → 6,589 MongoDB commands per execution (about one command per stored document: daily plans, stops, container states). For 300 containers it is 70–80 % of the total time. Batching those reads and writes brought more than any change of runner would: see [After batching the persistence](#after-batching-the-persistence-2026-12-21).
3. **Concurrency up to 5 scales well**: 5 simultaneous executions of 300 containers finish in 5.35 s, compared with 4.80 s for one; the five run truly in parallel.
4. **Not measured yet: 10 and 20 simultaneous executions.** They need more free RAM (close other applications, or run without observability). Note that `@Async` used Spring Boot's default executor (8 threads, unbounded queue): above 8 simultaneous executions, the extra ones waited in the queue, so their time included waiting. Since the RabbitMQ change that wait is measured as `queue-wait`: the Docker runner has its own bounded pool (8 threads, queue of 100) and RabbitMQ limits the parallelism to the number of workers.
5. **Why median = p95 in some rows**: inside a scenario the executions finish within about 0.15 s of each other (Tempo shows 4.79–4.94 s for the five 300-container runs), less than the 0.5 s polling interval, so the client sees them finish in the same poll. The client also adds up to 0.5 s compared with the server times for the same reason.

### After batching the persistence (2026-12-21)

The baseline traces showed where the 6,589 MongoDB commands of a 300-container execution came from: 5,960 of them were in `persist-result`, one per referenced entity or stored document.

| Origin in `PersistAlgorithmExecutionResultService` | Command | Before | After |
|---|---|---:|---:|
| Each container of each cluster (`resolveContainers`) | `find` `containers` | 300 | |
| Each entry of `containerStateMonitoring` (container × day) | `find` `containers` | 2,749 | |
| All referenced containers (clusters, stops, states), one `$in` | `find` + `getMore` `containers` | | 2 |
| Each daily plan's vehicle (`resolveVehicle`) / each cluster's facility | `find` `vehicles` / `facilities` | 77 / 3 | 1 / 1 |
| Each container daily state (`save`) | `update` `containerDailyStates` | 2,749 | 1 |
| Each daily plan / service assignment (`save`) | `update` `daily_plans` / `serviceassignments` | 77 / 3 | 1 / 1 |
| Pending plan read and final plan save | `find` / `update` `infrastructureplans` | 1 / 1 | 1 / 1 |
| **Total in `persist-result`** | | **5,960** | **9** |

What changed (hexagonal, no behaviour change):

- **Ports**: `ContainerRepository`, `FacilityRepository` and `VehicleRepository` gained `findAllById(Collection<UUID>)`; `ContainerDailyStateRepository`, `DailyPlanRepository` and `ServiceAssignmentRepository` gained `saveAll(Collection<T>)`. Both are `default` methods that call `findById` / `save` once per element, so the in-memory adapters and test doubles keep working unchanged.
- **MongoDB adapters** override them through `adapter/mongodb/support/MongoBatchOperations`: one `find` with `_id: {$in: [...]}` for reads, and one ordered `bulkWrite` of `replaceOne(..., upsert)` for writes. That is exactly what `MongoTemplate.save` sends per entity (same filter, same document produced by the custom writing converters, same insert-or-replace semantics, same stop-at-first-error order), only in one command.
- **Service**: `persistFromNode` first collects every facility, vehicle and container id referenced in the algorithm response and loads them with one call per type; the parsing pass then reads from those maps. Validation, exceptions (missing facility or vehicle → `NoSuchElementException`) and skipped references (missing container → left out, as before) are unchanged. Children are written with one `saveAll` per collection, in the same order as before (states, assignments, daily plans, plan).

Checks: 606 back-end tests pass (10 new: call-counting tests of the service, tests of the port defaults, and `MongoBatchOperationsIntegrationTests`, which checks against a real MongoDB that `saveAll` stores byte-for-byte the same documents as `save` and upserts instead of duplicating; it is skipped when no MongoDB is reachable). The plan stored for the same request (10 and 300 containers) was compared before and after the change through `GET /infrastructure-plans/{id}`, normalising generated ids and timestamps: **identical**.

Client view, same machine and script (`--concurrency 1,5`; RAM was already at 87 %, so it ran with `--ram-limit 95`; all 6 scenarios ran, 0 failures):

| Containers | Concurrency | Before | After | Change |
|-----------:|------------:|-------:|------:|-------:|
| 10 | 1 | 1.56 s | 1.08 s | −31 % |
| 100 | 1 | 2.67 s | 1.14 s | −57 % |
| 300 | 1 | 4.80 s | 1.75 s | −64 % |
| 10 | 5 | 2.15 s | 1.63 s | −24 % |
| 100 | 5 | 3.72 s | 2.71 s (median 2.20 s) | −27 % |
| 300 | 5 | 5.35 s | 2.95 s | −45 % |

Server view (mean per execution, Tempo):

| Containers | Concurrency | `algorithm.execution` | `resolve-entities` | `run-algorithm` | `persist-result` (before → after) | MongoDB commands, total (before → after) |
|-----------:|------------:|------:|------:|------:|------:|------:|
| 10 | 1 | 0.74 s | 0.02 s | 0.66 s | 0.46–0.73 s → **0.05 s** | 529 → 57 |
| 100 | 1 | 0.92 s | 0.10 s | 0.64 s | 1.84 s → **0.14 s** | 3,027 → 237 |
| 300 | 1 | 1.14 s | 0.15 s | 0.68 s | 3.36 s → **0.26 s** | 6,589 → 638 |
| 10 | 5 | 1.24 s | 0.02 s | 1.14 s | 0.42 s → **0.07 s** | 529 → 57 |
| 100 | 5 | 1.93 s | 0.10 s | 1.55 s | 1.94 s → **0.25 s** | 3,027 → 237 |
| 300 | 5 | 2.57 s | 0.21 s | 1.81 s | 3.12 s → **0.48 s** | 6,589 → 638 |

How to read it:

1. `persist-result` drops by 83–93 % and stops being the bottleneck. **`run-algorithm` (launching a container and a JVM) is now the largest phase in every scenario**: 0.65 s alone, 1.1–1.8 s with 5 at once. That makes the comparison with a RabbitMQ worker cleaner.
2. The remaining 629 MongoDB commands of a 300-container execution are the same N+1 pattern outside `persist-result`: 314 in `resolve-entities` (`RunAlgorithmExecutionJobService`) and 315 while validating the HTTP request, before the job starts (one `find` per selected container, facility and vehicle). They can use the same `findAllById`.
3. Part of the remaining persistence time is logging: the MongoDB converters log one `INFO` line per document (2,749 for the daily states of a 300-container execution, plus 900 container reads), ≈560 KB sent to Loki per execution. Lowering those lines to `DEBUG` is the next cheap improvement.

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

`back-end/.otel/` is ignored by Git. With the default runner the local back-end needs RabbitMQ and the workers: `npm run rabbitmq:up` starts them (broker on `localhost:5672`). Measurements from this mode carry `runner="rabbitmq"`, or `runner="docker-compose"` when started with `--algorithm.runner=docker`.

## Tests

| Test | What it checks |
|------|----------------|
| `back-end/.../adapter/observability/OpenTelemetryAlgorithmExecutionTelemetryTests` | With an in-memory OpenTelemetry SDK: phase spans are children of the execution span; attributes, histograms and labels are correct; a failing phase is rethrown and marked `failed`/`ERROR`; `close()` is idempotent; invalid constructor arguments are rejected. |
| `back-end/.../application/algorithm/CompleteAlgorithmExecutionServiceTests` | When a result arrives: the execution span starts at the acceptance time, every timeline phase and every phase reported by the algorithm (`executionMetrics`) is recorded, the outcome is `completed` or `failed`, and late or duplicated results are ignored. |
| `back-end/.../application/algorithm/StartAlgorithmExecutionServiceTests` | The timeline milestones are taken in order and sent with the ticket; a dispatch error fails the plan. |
| `back-end/.../adapter/messaging/rabbitmq/RabbitMqAlgorithmTicketHeadersTests` | The ticket survives the round trip through message headers with microsecond precision. |
| `back-end/.../application/observability/AlgorithmExecutionPhaseTests` | `fromString`, `isValid`, `indexOf`, reported keys of the phase enum. |
| `algorithm/.../worker/WorkerTelemetryTest` | With an in-memory SDK: one `algorithm.solve` span per request with its attributes, the counter and histogram by outcome, `ERROR` status on failure, rejected requests counted without a span. |
| `algorithm/.../worker/WorkerHealthServerTest` | Readiness 200/503 and the individual checks, liveness, only `GET`. |

They use `io.opentelemetry:opentelemetry-sdk-testing` (test scope, version managed by Spring Boot). Run them with:

```bash
cd back-end && mvn test -Dtest='OpenTelemetryAlgorithmExecutionTelemetryTests,CompleteAlgorithmExecutionServiceTests,StartAlgorithmExecutionServiceTests,RabbitMqAlgorithmTicketHeadersTests,AlgorithmExecutionPhaseTests'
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
| `back-end/.../configuration/ServiceConfiguration.java` | Passes the telemetry to `CompleteAlgorithmExecutionService`. |
| `back-end/.../application/service/algorithm/StartAlgorithmExecutionService.java` | Takes the first milestones of the timeline (RabbitMQ change). |
| `back-end/.../application/service/algorithm/CompleteAlgorithmExecutionService.java` | Records the timeline phases, reads `executionMetrics`, instruments `persist-result`. Replaces `RunAlgorithmExecutionJobService`. |
| `back-end/.../application/repository/algorithm/AlgorithmExecutionDispatcher.java` | `getRunnerName()`: `rabbitmq`, or `docker-image` / `docker-compose` (from `AlgorithmDockerRunner`). Replaces `AlgorithmRunner`. |
| `back-end/.../adapter/messaging/rabbitmq/RabbitMqAlgorithmTicketHeaders.java` | Carries the ticket (descriptor + timeline) in message headers. |
| [`algorithm/src/main/java/com/ull/AlgorithmPipeline.java`](../algorithm/src/main/java/com/ull/AlgorithmPipeline.java), [`Main.java`](../algorithm/src/main/java/com/ull/Main.java) | Measure their steps and add `executionMetrics` to the output. |
| [`algorithm/src/main/java/com/ull/worker/`](../algorithm/src/main/java/com/ull/worker/) | RabbitMQ worker; adds the `routewaste-algorithm-started-at` / `-finished-at` headers. `WorkerTelemetry` (span `algorithm.solve`, worker metrics), `WorkerHealthServer` (`/health/*`). |
| [`algorithm/Dockerfile`](../algorithm/Dockerfile), [`algorithm/pom.xml`](../algorithm/pom.xml) | OpenTelemetry Java agent in `/otel/`; `opentelemetry-api`, Logback (instead of `slf4j-simple`, so the agent exports the logs) and `opentelemetry-sdk-testing` (test). |
| [`algorithm/src/main/resources/logback.xml`](../algorithm/src/main/resources/logback.xml) | Logs to stderr; includes only `logback-text.xml` or `logback-json.xml`, chosen by `ALGORITHM_WORKER_LOG_FORMAT`. |
| [`grafana/`](grafana/) | Dashboard and provisioning file. |
| [`scripts/start.mjs`](../scripts/start.mjs) | `--observability` flag / `OBSERVABILITY=true`. |
| [`package.json`](../package.json) | `start:observability`, `observability:up`, `observability:down`; `stop`, `logs`, `status` include the observability profile. |
| [`.env.example`](../.env.example) | `OBSERVABILITY`, `GRAFANA_PORT`, `OTLP_*_PORT`, `OTEL_LGTM_VERSION`. |
| [`.gitignore`](../.gitignore) | `back-end/.otel/`, `loadtest/results/`. |
| [`loadtest/run.py`](../loadtest/run.py) | Load test of the algorithm execution endpoint (baseline for comparing runners). Results in `loadtest/results/` (ignored by Git). |
| `back-end/.../application/usecase/algorithm/AlgorithmExecutionTimeline.java` | Seventh milestone `demandRequestedAt` (header `routewaste-demand-requested-at`) for the `predict-demand` phase. |
| [`demand/`](../demand/) | Python demand prediction worker: JSON logs with `planId`/`worker`, `/health/live` and `/health/ready` on port 8091. No OpenTelemetry instrumentation yet; its time is part of `predict-demand`. |
| [`back-end/src/main/resources/application-dev.yml`](../back-end/src/main/resources/application-dev.yml) | `es.ull.project` at `INFO` in the `dev` profile (Docker), so algorithm payloads are not sent to Loki. |

## Extending It

**Add a runner.** Implement `AlgorithmExecutionDispatcher` (`getRunnerName()` + `dispatch(ticket, payload)`) and report the outcome through `CompleteAlgorithmExecutionUseCase` (`markStarted`, `complete`, `fail`) with the timeline filled in (`withAlgorithmRun(start, finish)`). Every metric, span and dashboard panel will show it as a new runner. This is how both `rabbitmq` and `docker-image` are built.

**Compare a new runner with the baseline.** Start the stack with the new runner and run `python loadtest/run.py` with the same options. The client table can be compared row by row with the one above, and the dashboard's *Runner* variable shows both runners side by side.

**Add a back-end phase.** Add a constant to `AlgorithmExecutionPhase` with a `null` reported key and either wrap the code with `observation.observePhase(NEW_PHASE, () -> ...)` (code that runs inside `CompleteAlgorithmExecutionService`) or add a milestone to `AlgorithmExecutionTimeline` (and to the message headers) and record it with `recordPhase`. It appears automatically in the per-phase panels.

**Add a timing reported by the algorithm.** Add the field to `executionMetrics` in `Main.java` and a constant to `AlgorithmExecutionPhase` whose reported key is that field name. `recordReportedPhases()` picks it up without more changes. If it must be part of the "launch overhead" formula, update the regular expression of that panel.

**Add a dashboard panel.** Edit it in Grafana, export the dashboard JSON and replace `grafana/dashboards/routewaste-algorithm.json`.

**Instrument the front-end.** Not done yet. It could use the OpenTelemetry JavaScript SDK in the browser sending to `:4318` (CORS must be allowed in the collector) to measure the time the user waits until the `plan-updated` event arrives.

## Troubleshooting

| Symptom | Cause / fix |
|---------|-------------|
| Back-end keeps restarting with `Unrecognized option: Files/Git/otel/...` | The variable was set from Git Bash, which converted the path. Use `npm run start:observability`, or prefix the command with `MSYS_NO_PATHCONV=1`. |
| Grafana is not reachable on `:3000` | Observability is off. Start with `npm run start:observability`, or check `npm run status`. |
| Grafana works but the dashboard is empty | The back-end was started without the agent (only the profile was enabled). Check `docker logs back-end` for a line `otel.javaagent … version: 2.34.0`. Then run the algorithm at least once and wait about 10 s. |
| *Runner* variable is empty | No algorithm execution has been recorded yet in the selected time range. |
| "Ejecuciones" lower than expected | Check that the time range covers the executions. `increase()` estimates over the range; very short ranges can round down. |
| The RouteWaste dashboard is missing | Check that the two `./observability/grafana/...` mounts exist (paths are relative to the repository root) and look at `docker logs otel-lgtm`. |
| Port `3000`, `4317` or `4318` already in use | Change `GRAFANA_PORT`, `OTLP_GRPC_PORT` or `OTLP_HTTP_PORT` in `.env`. |
| Executions stay `QUEUED` | No worker is consuming. `npm run status` must show `algorithm-worker` containers; `docker compose logs algorithm-worker` shows their connection to RabbitMQ. The queue depth is visible at `http://localhost:15672` (*Queues* → `algorithm.requests`). After 15 minutes the watchdog fails them. |
| `POST /algorithms/execute` answers 503 | The back-end could not publish to RabbitMQ (broker down or not confirming). The plan is created and marked `FAILED`. Check `docker compose logs rabbitmq`. |
| `loadtest/run.py` says "Host RAM already at …" | The machine is above `--ram-limit` before starting. Close applications or pass a higher `--ram-limit`. |
| Synthetic `LOADTEST-…` containers or test plans left in the database | A run was killed before cleaning up. Run `python loadtest/run.py --cleanup-only`. |
| Disk usage grows | Data is kept in the `sensor-app_otel_lgtm_volume` volume. Delete only that volume with `npm run observability:down` followed by `docker volume rm sensor-app_otel_lgtm_volume` (this also deletes Grafana changes not exported). Avoid `docker compose down -v`: it can also delete the MongoDB volume. |
