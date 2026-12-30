# Algorithm messaging contract

Formal contract between the RouteWaste back-end and the algorithm workers, which only talk through RabbitMQ (runner `rabbitmq`). Both modules keep their own constants. Tests in both modules check those constants against these files, so the two sides can only drift apart by failing a test.

| File | What it describes |
|---|---|
| [`asyncapi.yaml`](asyncapi.yaml) | [AsyncAPI 3.0](https://www.asyncapi.com/docs/reference/specification/v3.0.0) document. It covers the exchanges, routing keys, queues and their arguments (`x-routewaste-queue`), the operations (who publishes and who consumes), the message types and the headers. |
| [`schemas/algorithm-request.schema.json`](schemas/algorithm-request.schema.json) | JSON Schema (2020-12) of the `algorithm.request` body: the planning problem. |
| [`schemas/algorithm-solution.schema.json`](schemas/algorithm-solution.schema.json) | JSON Schema of the `algorithm.completed` body. It is also the stdout of the command-line runner. |
| [`examples/algorithm-request.example.json`](examples/algorithm-request.example.json) | Request produced by the back-end serializer, with fixed ids. |
| [`examples/algorithm-solution.example.json`](examples/algorithm-solution.example.json) | Solution the algorithm computes for that request. |

`algorithm.started` has an empty body and `algorithm.failed` a plain-text reason of at most 1000 characters.

## Demand prediction contract

The daily demand prediction (Python worker in [`../demand/`](../demand/README.md)) has its own document, because it is a different conversation: the **back-end** asks and the **demand worker** answers; the algorithm worker never takes part.

| File | What it describes |
|---|---|
| [`demand-asyncapi.yaml`](demand-asyncapi.yaml) | AsyncAPI 3.0: exchange `routewaste.demand` (dead letters in `routewaste.demand.dlx`), quorum queues `demand.requests` (delivery limit 3) and `demand.results` (delivery limit 5) with their `*.dead-letter` queues, message types `demand.request`, `demand.completed`, `demand.failed` and the headers. |
| [`schemas/demand-request.schema.json`](schemas/demand-request.schema.json) | Body of `demand.request`: radius, cell subdivisions, optional litres per inhabitant and day (one number for every container, default 7.2), and the selected containers (id, name, capacity, coordinates; the waste type is informative only). |
| [`schemas/demand-result.schema.json`](schemas/demand-result.schema.json) | Body of `demand.completed`: daily demand per container (with its capacity share and `outOfCoverage`), the sites (co-located containers of any type) with their clipped Voronoi region, the populated grid cells with their assignment, the totals (including the covered population) and warnings. The front-end draws it as is. |
| [`examples/demand-request.example.json`](examples/demand-request.example.json) | Request produced by `DemandPredictionJsonCodec` (back-end) with fixed ids: four containers in La Laguna (three organic, one packaging), two of them at the same point, radius 300 m, 2×2 subdivisions, 6.5 L per inhabitant and day. |
| [`examples/demand-result.example.json`](examples/demand-result.example.json) | Prediction the Python worker computes for that request with the Tenerife grid (36,424.38 L/day in total for 5,603.75 covered inhabitants; the co-located pair splits 5,718.78 / 17,156.34 L/day, 25 % / 75 % by capacity, and the packaging container competes with the organic ones). |

`demand.failed` carries a plain-text reason. The ticket travels in the same `routewaste-*` headers as the algorithm request, plus `routewaste-demand-requested-at`; the worker adds `routewaste-demand-worker`, `routewaste-demand-started-at` and `routewaste-demand-finished-at`. The contract version is the same `routewaste-contract-version` header (major of `info.version`, today 1), with the same rules: the worker answers `demand.failed` to another version and the back-end fails the plan of a result with another version.

Contract tests: `DemandMessagingContractTests` (topology of `RabbitMqDemandTopology` against `demand-asyncapi.yaml`) and `DemandPayloadContractTests` (the codec produces the request example and reads the result example) in the back-end; `demand/tests/test_contract.py` (topology of `routewaste_demand.messaging.topology`, request example against its schema, and the prediction of the request example equals the result example) in the demand worker.

Regenerate the examples in this order (request first):

```bash
cd back-end && mvn test -Dtest=DemandPayloadContractTests -Droutewaste.contract.regenerate=true
cd demand && ROUTEWASTE_CONTRACT_REGENERATE=true .venv/Scripts/python -m pytest tests/test_contract.py   # .venv/bin/python on Linux/macOS
```

## Versioning

- The major number of `info.version` is the **contract version**. Every message carries it in the `routewaste-contract-version` header (`RabbitMqAlgorithmTopology.CONTRACT_VERSION` and `AlgorithmQueueTopology.CONTRACT_VERSION`).
- A worker that receives a request with another version (or none) does not solve it. It publishes `algorithm.failed` with `unsupported contract version X (this worker supports version 1)`.
- The back-end does the same with results. A result with an unsupported version is not interpreted, and its plan fails with an explanation.
- **Compatible changes keep the major version.** These are a new optional field or header, or a new optional message property. The schemas allow unknown properties, so an older consumer ignores them.
- **Any other change increases the major version.** Examples are renaming or removing a field, changing a type, or changing a queue argument. Raising the major version means updating both constants and deploying both images together.

## Contract tests

| Module | Test | Checks |
|---|---|---|
| back-end | `MessagingContractTests` | Exchanges, routing keys, queues, queue arguments, message types, contract version and headers of `RabbitMqAlgorithmTopology` against `asyncapi.yaml`. |
| back-end | `AlgorithmPayloadContractTests` | **Producer:** the request serialized by `JacksonAlgorithmExecutionPayloadSerializer` follows the request schema and equals the committed example. **Consumer:** the solution example follows the solution schema and `PersistAlgorithmExecutionResultService` stores it. |
| algorithm | `MessagingContractTest` | Same topology checks for `AlgorithmQueueTopology`. **Consumer:** the request example and the sample payloads follow the request schema. **Producer:** the solution `AlgorithmPipeline` computes for the request example follows the solution schema. |

Together they form a chain: the back-end fixture produces the request example, the algorithm solves it into the solution example, and the back-end stores it.

The tests read this folder at `../contract` relative to the module (system property `routewaste.contract.dir` to change it). They run with `mvn test` in each module and in CI. The CI workflows of both modules are triggered by changes in `contract/**`.

### Regenerating the examples

Each producer owns its example. After a deliberate change of the format, regenerate them in this order (request first, because the solution is computed from it):

```bash
cd back-end  && mvn test -Dtest=AlgorithmPayloadContractTests -Droutewaste.contract.regenerate=true
cd algorithm && mvn test -Dtest=MessagingContractTest -Droutewaste.contract.regenerate=true
```

Then review the diff of `examples/`: it is the visible effect of the change on the wire.

## Known quirks of the format (version 1)

- The currency of `maxBudget` is a code (`"EUR"`). The currency of entity costs (`openingFixedCost`, `costPerKilometer`) is serialized as an object (`{"code": "EUR"}`). The algorithm only reads the amount of those costs, so it has no effect. The schema allows both forms. Unifying them would be a compatible change if the algorithm accepted both first.
- Entities are serialized from the back-end domain classes, so they carry fields the algorithm ignores (`name`, `location.point`, `unloadingTime.seconds`...). The schemas allow them.

## Viewing the document

Paste `asyncapi.yaml` into [AsyncAPI Studio](https://studio.asyncapi.com/), or generate HTML documentation with the AsyncAPI CLI. Like any public tool, that sends the file outside the machine.

```bash
npx @asyncapi/cli validate contract/asyncapi.yaml
npx @asyncapi/cli generate fromTemplate contract/asyncapi.yaml @asyncapi/html-template -o contract/html
```
