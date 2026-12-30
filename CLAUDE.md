# CLAUDE.md

Contexto general de **RouteWaste** (repo `sensor-app`), TFG de la ULL: plataforma para planificar infraestructura de recogida de residuos y rutas diarias de vehículos. El [README.md](README.md) contiene la tabla completa de campos del dominio y la descripción del algoritmo; este fichero resume lo necesario para trabajar en el código.

## Estructura del monorepo

| Carpeta | Qué es | Stack |
|---|---|---|
| `back-end/` | API REST, dominio, persistencia | Spring Boot 3.4, Java 17, Maven, MongoDB, RabbitMQ (Spring AMQP), springdoc (Swagger) |
| `front-end/` | UI de gestión y ejecución del algoritmo | Vue 3 + TypeScript, Vite, Vuetify 4, Pinia, vue-i18n, Leaflet, Vitest, Playwright |
| `algorithm/` | Motor de planificación: CLI (JSON in → JSON out) y worker RabbitMQ | Java 17 (imagen Docker con JDK 21), `org.json`, `amqp-client`, Logback, `opentelemetry-api`, JUnit 5 |
| `demand/` | Worker Python de predicción de demanda diaria (Voronoi discreto sobre la rejilla de población de Tenerife) | Python 3.12, numpy, SciPy (`cKDTree`), Shapely, pika, pytest |
| `contract/` | Contratos de mensajería back-end ↔ workers: AsyncAPI (`asyncapi.yaml` algoritmo, `demand-asyncapi.yaml` demanda), JSON Schemas y ejemplos (lo leen los tests de contrato de los módulos) | YAML / JSON Schema 2020-12 |
| raíz | Orquestación: `docker-compose.yml`, scripts npm, tests Newman (`rest-api_tests.json`), `sheriff.sh` | Node, Docker Compose |

Otros: `bulk-import-examples/` (JSON de ejemplo para importación masiva; `containers-test1-santa-cruz.json`: 50 contenedores `Test1-NN` repartidos por Santa Cruz según la rejilla de población, para probar la predicción de demanda; `sim1/`: escenario realista con 200 contenedores, 3 instalaciones y 6 camiones, todo con prefijo `SIM1`, y un `README.md` con el reparto de vehículos, los parámetros del paso 3 y el resultado esperado), `scripts/` (Node: build Docker del front, generar colección Postman, esperar al backend de test), `images/`.

## Dependencias privadas (importante)

- Back-end usa `es.ull:ull-tfg-utils` (p. ej. `UllGeolocationPoint` en `Location`) desde GitHub Packages (`maven.pkg.github.com/ull-tfg/*`, perfil Maven `github`).
- Front-end usa `@ull-tfg/ull-tfg-typescript` (`Either`, `DataError`, `ApiError`, `http`, `UllUUID`…) y `@ull-tfg/ull-tfg-vue` desde `npm.pkg.github.com`.
- Requieren un `GITHUB_TOKEN` con `read:packages` (en `.env` raíz para Docker; `front-end/.npmrc` local, ignorado por git). Si un build falla por dependencias, lo primero es comprobar esto.

## Arquitectura: hexagonal en back-end y front-end

Ambos lados siguen la misma separación (Sheriff la valida como `JAVA_HEXAGONAL` / `TYPESCRIPT_HEXAGONAL`):

- **domain/**: entidades, enums, value objects y read models. Sin dependencias de framework.
- **application/**: interfaces `usecase/` (puertos de entrada), implementaciones `service/` y puertos de salida `repository/`.
- **adapter/**: implementaciones concretas (REST, MongoDB, memoria, Docker / HTTP, Vue).
- **configuration/** (solo back-end): wiring de Spring.

### Back-end (`back-end/src/main/java/es/ull/project/`)

- Los services **no** llevan `@Service`: se instancian como `@Bean` en [ServiceConfiguration.java](back-end/src/main/java/es/ull/project/configuration/ServiceConfiguration.java). Un nuevo caso de uso = interfaz en `application/usecase/<entidad>/` + servicio en `application/service/<entidad>/` + bean en `ServiceConfiguration`.
- Repositorios: Mongo por defecto (`MongoConfiguration`, con converters manuales `adapter/mongodb/reader|writer` y `mapper/`, **no** Spring Data con anotaciones en entidades); perfil `memory` usa `adapter/memory/InMemory*`.
- Adaptadores con `@Component` condicionados por `algorithm.runner` (`@ConditionalOnProperty`): `adapter/messaging/rabbitmq/` (por defecto, `rabbitmq`) o `adapter/docker/` (`docker`). `adapter/scheduler/AlgorithmExecutionWatchdog` y el heartbeat SSE usan `@Scheduled` (`SchedulingConfiguration`).
- Capa REST (`adapter/rest/`): rutas centralizadas en `ApiRoutes` (`/api/v1/...`). Request bodies con deserializers Jackson propios (`json/`), respuestas mediante `mapper/` + `serialization/`. Errores en `GlobalExceptionHandler`.
- Endpoints: CRUD + `/bulk` + `/bulk/import` (multipart) para `containers`, `facilities`, `vehicles`; `infrastructure-plans` (GET lista/detalle, DELETE, `GET /execution-events` SSE, `GET /{id}/demand-prediction` → 404 si el plan no tuvo predicción); `POST /algorithms/execute`; `GET /application-overview`.
- Perfiles Spring: default (Mongo `localhost:27017/db-application`, RabbitMQ `localhost:5672` usuario `routewaste`, logs `es.ull.project` en DEBUG), `dev` (activo en Docker junto a `docker`; `es.ull.project` en INFO para no volcar los payloads del algoritmo a los logs/Loki), `docker` (con el runner Docker, ejecuta la imagen pre-construida del algoritmo), `api-test` (puerto 8081, BD `db-application-api-test`, runner `docker` porque ese stack no tiene RabbitMQ), `memory`, `sample-data` (`SampleDataSeeder`).
- Propiedad `algorithm.runner` (env `ALGORITHM_RUNNER`): `rabbitmq` (defecto) o `docker` (solo para comparar). Otras: `algorithm.execution.timeout` (15m, watchdog), `algorithm.docker.max-concurrency` (8), `sse.heartbeat-interval` (20s).

### Flujo de ejecución del algoritmo (asíncrono, por eventos)

Estados de ejecución del plan: `QUEUED` → `RUNNING` → `COMPLETED` | `FAILED` (en el listado, `QUEUED`/`RUNNING` se ven con validez `RUNNING`).

1. `POST /api/v1/algorithms/execute` ([AlgorithmController](back-end/src/main/java/es/ull/project/adapter/rest/controller/AlgorithmController.java)) aplica defaults (inicio 08:00, transfer 0, `GreedyWeights.defaultWeights()`, distancia máxima diaria 30 km, presupuesto ∞) y llama a `StartAlgorithmExecutionService`: resuelve las entidades **una sola vez** (petición inválida → error sin crear plan), serializa el payload, guarda el plan en `QUEUED`, lo notifica por SSE y lo entrega al `AlgorithmExecutionDispatcher`. Responde 202 con `executionState: QUEUED`; si el runner no acepta la ejecución, el plan queda `FAILED` y responde **503**.
2. Runner `rabbitmq` (defecto): `RabbitMqAlgorithmExecutionDispatcher` publica en la cola durable `algorithm.requests` (persistente, publisher confirms) con el ticket en cabeceras `routewaste-*`. Los workers (`algorithm/src/main/java/com/ull/worker/`, `ALGORITHM_WORKERS`=1 por defecto, prefetch 1, ack manual tras confirmar el resultado) publican `algorithm.started` / `algorithm.completed` (JSON) / `algorithm.failed` (texto) en `algorithm.results`. `RabbitMqAlgorithmResultListener` (concurrencia 1, mantiene el orden) llama a `CompleteAlgorithmExecutionService` (`markStarted` → `RUNNING`; `complete` → persiste → `COMPLETED`; `fail`). Sobrevive a reinicios del back-end, del worker o del broker.
3. Runner `docker` (solo para comparar, `npm run start:docker-runner`): `DockerAlgorithmExecutionDispatcher` ejecuta en un pool acotado [AlgorithmDockerRunner](back-end/src/main/java/es/ull/project/adapter/docker/AlgorithmDockerRunner.java): `docker compose run --rm algorithm` (local) o `docker run -i sensor-app_algorithm:latest` (perfil `docker`), JSON por **stdin**, último JSON válido de stdout, timeout 10m. Al arrancar, falla los planes que quedaron en curso (vivían en memoria).
4. Fiabilidad: quorum queues con `x-delivery-limit` (peticiones 3, resultados 5) → colas `*.dead-letter`, cuyo listener (`RabbitMqAlgorithmDeadLetterListener`) falla el plan; `CompleteAlgorithmExecutionService` es idempotente (ignora planes borrados o ya terminados); `AlgorithmExecutionWatchdog` falla los planes `QUEUED`/`RUNNING` de más de 15 min.
5. SSE (`plan-updated`, todos los estados) con comentario `keep-alive` cada 20 s; el front lo escucha en `use-infrastructure-plan-execution-events.ts` y refresca la lista al reconectar.

**Contrato de mensajería**: la fuente de verdad es `contract/` (raíz): `asyncapi.yaml` (AsyncAPI 3.0: exchanges, routing keys, colas y sus argumentos en `x-routewaste-queue`, tipos de mensaje y cabeceras) y los JSON Schema del cuerpo (`schemas/algorithm-request|solution.schema.json`), con ejemplos en `examples/`. Las constantes están duplicadas en `RabbitMqAlgorithmTopology` (back-end) y `AlgorithmQueueTopology` (algorithm), ambos lados declaran la topología (argumentos distintos → `PRECONDITION_FAILED`) y los tests de contrato de los dos módulos (`MessagingContractTests` / `AlgorithmPayloadContractTests` en back-end, `MessagingContractTest` en algorithm) las comparan con `contract/`. Cambiar primero `contract/`, luego ambas constantes. Versión: cabecera `routewaste-contract-version` (= major de `info.version`, hoy 1); el worker rechaza peticiones de otra versión (publica `failed`) y el back-end falla el plan de un resultado de otra versión. Los ejemplos se regeneran con `-Droutewaste.contract.regenerate=true` (primero back-end, luego algorithm); ver `contract/README.md`.

Observabilidad: cada paso apunta su instante en un `AlgorithmExecutionTimeline` (viaja en el `AlgorithmExecutionTicket`, como cabeceras con RabbitMQ) y `CompleteAlgorithmExecutionService` registra la ejecución completa al llegar el resultado a través del puerto `application/repository/observability/AlgorithmExecutionTelemetry` (adaptador `adapter/observability/OpenTelemetry*`, cableado en `ObservabilityConfiguration` con `GlobalOpenTelemetry`). Fases: `resolve-entities`, `serialize-payload`, `create-plan`, `predict-demand` (solo con predicción; hito `demandRequestedAt`), `queue-wait`, `run-algorithm`, `deliver-result`, `persist-result` y las `algorithm-*` que el algoritmo reporta en `executionMetrics` (lectura opcional). Sin el agente Java de OpenTelemetry todo es no-op.

**Predicción de demanda diaria (opcional, paso 3 del stepper, solo runner `rabbitmq`)**: si la petición trae `demandPrediction` (`radiusMeters`, `cellSubdivisions`, `litersPerInhabitantPerDay`; `enabled:false` o ausente = sin predicción), `StartAlgorithmExecutionService` guarda el payload del algoritmo en `PendingAlgorithmExecutionRepository` (Mongo `pendingalgorithmexecutions`, TTL 1 día) y publica `demand.request` en `demand.requests` (`RabbitMqDemandPredictionDispatcher`, exchange `routewaste.demand`, `RabbitMqDemandTopology`) en vez de la petición del algoritmo. El worker Python (`demand/`) responde `demand.completed`/`demand.failed` en `demand.results`; `RabbitMqDemandResultListener` → `CompleteDemandPredictionService`: guarda la `DemandPrediction` (Mongo `demandpredictions`, documento del worker tal cual para el mapa; la demanda «anterior» de cada contenedor se lee del payload pendiente con `AlgorithmExecutionPayloadSerializer.containerDemands`), pone la demanda prevista de los contenedores cubiertos en el payload pendiente (`withContainerDemands`; los `outOfCoverage` conservan la de la petición) y despacha el algoritmo con el mismo ticket. **No modifica los contenedores ni invalida planes**: la predicción solo vale para esa ejecución. Idempotente (plan borrado o no `QUEUED` → descarta). Con runner `docker` el `UnavailableDemandPredictionDispatcher` hace fallar el plan con 503. Borrar un plan borra también su predicción y su payload pendiente.

Invariantes de planes: editar una entidad maestra marca como `OBSOLETE` los planes que la usan (`InvalidateInfrastructurePlansOnEntityEditService`); borrarla elimina los planes que la referencian (`DeleteInfrastructurePlansReferencingEntityService`).

### Módulo `algorithm/` (`com.ull`)

- `Main` (CLI, runner Docker) lee el problema (arg[0] o stdin) → `AlgorithmPipeline.solve` (`DeliveryPlanningProblemJsonFileSupplier` → `Algorithm.run()` → `DeliveryPlanningSolutionToJson` + `executionMetrics`) → stdout.
- `worker/WorkerMain` (runner RabbitMQ, misma imagen con otro entrypoint): `AlgorithmWorker` consume `algorithm.requests` y `AlgorithmRequestHandler` comprueba la versión de contrato y publica `started` y `completed`/`failed` en `algorithm.results`, copiando las cabeceras de la petición. `TimeLimitedSolver` corta el cálculo a los `ALGORITHM_WORKER_SOLVE_TIMEOUT_SECONDS` (600; si el hilo no se detiene, el worker deja de consumir y sale con código 3 para que Docker lo reinicie). `WorkerHealthServer` sirve `/health/live` y `/health/ready` en `ALGORITHM_WORKER_HEALTH_PORT` (8090; healthcheck de Compose). `WorkerTelemetry` (API OpenTelemetry, no-op sin agente): span `algorithm.solve`, métricas `routewaste.worker.executions` y `routewaste.worker.solve.duration`. Logs con Logback a stderr (stdout queda para el JSON del CLI), texto o JSON según `ALGORITHM_WORKER_LOG_FORMAT`, con `planId`/`worker` en el MDC. Resto de config por entorno: `RABBITMQ_HOST/PORT/USERNAME/PASSWORD/VIRTUAL_HOST`, `ALGORITHM_WORKER_PREFETCH`.
- Fases: (1) clusterización, cada contenedor a la facility más cercana; (2) greedy diario por facility/vehículo con `score = distanceWeight·normDist − fillWeight·normFill` (prioridad extra a desbordados, capacidad en litros y kg) entre los contenedores alcanzables dentro de la **distancia máxima diaria** (`maxDailyDistanceKilometers`, en línea recta e incluida la vuelta; ausente = sin límite): descarga cada vez que se llena, sin límite de descargas, y toda ruta acaba en la facility; (3) estados diarios de contenedores y alertas.
- Su dominio está duplicado (versión reducida) respecto al back-end: cambios en el contrato JSON hay que reflejarlos en ambos lados (`JacksonAlgorithmExecutionPayloadSerializer` / `PersistAlgorithmExecutionResultService` en back-end y `io/` en algorithm). Payloads de prueba: `algorithm/payload-test.json`, `payload-two-facilities.json` (llevan BOM UTF-8; `AlgorithmPipeline` lo quita).

### Módulo `demand/` (`routewaste_demand`, Python)

- `domain/voronoi_demand.py`: trata todos los contenedores por igual (por ahora sin separar tipos, como si no se reciclara): agrupa los que están en el mismo punto (5 m, union-find) en *sites*, asigna cada celda (o `n×n` submuestras) al site más cercano dentro del radio con `cKDTree` (Voronoi discreto recortado), demanda = población × L/hab/día (una sola tasa, 7,2 por defecto = suma de las fracciones, en `domain/model.py`), repartida por capacidad; regiones exactas con `shapely.voronoi_polygons` ∩ disco (solo para pintar). Cobertura del dataset = envolvente convexa de las celdas pobladas + 1 km. `wasteType` solo viaja para filtrar en el mapa.
- Dataset `demand/data/tenerife_poblacion_250m_2025.geojson` (5457 celdas, 964 323 hab.; propiedades `geocode`, `poblacion`, `lon`, `lat`). **No leerlo entero** (2,7 MB).
- `messaging/`: `topology.py` (constantes = `RabbitMqDemandTopology`), `request_handler.py` (versión de contrato, `completed`/`failed`), `worker.py` (pika, prefetch 1, ack manual), `health.py` (`:8091/health/live|ready`). `cli.py`: JSON in → JSON out sin RabbitMQ.
- Entorno: venv en `demand/.venv` (ignorado). Variables `RABBITMQ_*`, `DEMAND_WORKER_PREFETCH`, `DEMAND_WORKER_HEALTH_PORT`, `DEMAND_WORKER_LOG_FORMAT`, `DEMAND_WORKER_NAME`, `DEMAND_POPULATION_GRID_PATH`.

### Front-end (`front-end/src/`)

- Alias `@` → `src/`. API base desde `VITE_APP_API_URL` (con barra final): `.env.development` → 8080, `.env.e2e` → 8081, `.env.production` → `/api/v1/` (proxy nginx).
- `domain/` (entidades/VOs en TS), `application/` (`model/<x>-management/<op>/…-command|result.ts`, `usecase/`, `service/`, `repository/` interfaces), `adapter/http/` (repositorios HTTP, request/response JSON, mappers), `adapter/vuejs/` (views, components, stores Pinia, composables, charts, i18n, router).
- Patrón: store Pinia → `*Service` → `*HttpRepository`; todo devuelve `Either<DataError, Result>`.
- i18n `es` (por defecto) / `en` en `adapter/vuejs/locales/*.json`: cualquier texto nuevo de UI debe ir en ambos ficheros. Errores del backend se traducen en `utils/translate-backend-error.ts`.
- Vuetify registra componentes explícitamente en `main.ts`: si usas un componente `V*` nuevo, añádelo ahí.
- Nombres de ficheros TS en kebab-case; componentes Vue en PascalCase.
- Stepper de ejecución: los pasos 1 y 2 buscan instalaciones y contenedores por nombre (parámetro `name`, regex sin distinguir mayúsculas en Mongo).
- Distancia máxima diaria por camión: campo del paso 3 (`utils/max-daily-distance.ts`, 30 km por defecto, como el back-end); el detalle del plan la muestra. `utils/max-daily-distance.ts` también lee el `executionRequestJson` guardado (VOs como `{"value": …}`, pesos anidados) al reejecutar un plan.
- Predicción de demanda: opciones en el paso 3 (`Step3Content.vue`, `utils/demand-prediction-settings.ts`: radio, subdivisiones y una tasa L/hab/día; estado en `algorithm-store`); pestaña *Predicción de demanda* en `ShowInfrastructurePlan.vue` (solo si el plan tiene predicción) con `components/algorithm/DemandPredictionMap.vue` (Leaflet en canvas: mapa de calor de población, regiones de Voronoi, todos los contenedores con filtros opcionales por nombre, tipo y estado, leyenda y tabla actual → prevista; helpers en `utils/demand-prediction-map.ts`).

## Comandos

```bash
# Back-end
cd back-end && mvn spring-boot:run          # necesita Mongo en localhost:27017 y RabbitMQ (npm run rabbitmq:up)
cd back-end && mvn test                      # algunos tests usan Mongo (db-application-test)
cd back-end && mvn test -Dtest=ContainerTests

# Front-end
cd front-end && npm install && npm run dev   # Vite en 5173
cd front-end && npm run test                 # Vitest (src/test/**/*.test.ts)
cd front-end && npx vitest run src/test/domain/entity/container.test.ts
cd front-end && npm run build                # vue-tsc -b + vite build (chequeo de tipos)

# Demand (Python)
cd demand && python -m venv .venv && .venv/Scripts/python -m pip install -r requirements-dev.txt
cd demand && .venv/Scripts/python -m pytest      # ROUTEWASTE_CONTRACT_REGENERATE=true regenera demand-result.example.json
cd demand && PYTHONPATH=src .venv/Scripts/python -m routewaste_demand.cli ../contract/examples/demand-request.example.json   # el paquete no está instalado en el venv

# Algorithm
cd algorithm && mvn test
cd algorithm && mvn -DskipTests package assembly:single

# Desde la raíz (Docker)
npm start                    # scripts/start.mjs: build front en host + imagen algorithm + compose --profile full up --wait (Mongo, RabbitMQ, 1 worker, back, front), verifica y abre http://localhost (sin observabilidad)
npm run start:docker-runner  # igual pero con el runner Docker (= npm start -- --runner docker): sin RabbitMQ ni workers, socket Docker montado
npm run rabbitmq:up          # solo RabbitMQ + workers del algoritmo y de demanda (para un back-end local con mvn); UI en http://localhost:15672
npm run stop | logs | status
npm run start:observability  # igual que npm start + Grafana/otel-lgtm y agente OTel en el back-end
npm run observability:up     # solo Grafana/otel-lgtm (http://localhost:3000)
npm run test:api:full        # jar + stack api-test + Newman + down
npm run test:e2e:full        # jar + stack api-test + Playwright + down
npm run postman:generate     # regenera rest-api_tests.json / rest-api_environment.json
python loadtest/run.py       # prueba de carga de /algorithms/execute (tamaños x concurrencia, guarda RAM al 85 %, limpia sus datos LOADTEST-*); --label rabbitmq|docker para comparar runners
./sheriff.sh                 # análisis estático (imagen kaizten/sheriff), salida en sheriff_*.json
```

## Convenciones de código (exigidas por Sheriff)

El historial de commits muestra muchos "sheriff errors fix": mantener `sheriff_errors.json` vacío es un objetivo. Al escribir código, seguir el estilo existente:

- **Sin literales mágicos**: strings y números como constantes `private static final` (Java) / `const` (TS) con nombre descriptivo, incluidos mensajes de error.
- Prefijo `this.` en accesos a miembros (Java y TS).
- Javadoc / TSDoc en clases y métodos públicos.
- Value objects inmutables, `final`, con validación en constructor (`IllegalArgumentException` con mensaje constante), `equals`/`hashCode`/`toString`, y `@JsonValue` en el getter cuando procede.
- Entidades validan sus campos obligatorios en el constructor; ID `UUID` generado.
- Clases utilitarias con constructor privado que lanza `UnsupportedOperationException`.
- Enums con `fromString`, `isValid`, `indexOf`, `random` (patrón repetido en todos).
- Cada VO/entidad/enum tiene su test: back-end en `src/test/java/es/ull/project/domain/{entitytests,enumeratetests,valueobjecttests}/`, front-end en `src/test/domain/...`.

## Puertos y entornos

| | Desarrollo | Stack api-test |
|---|---|---|
| Back-end | 8080 | 8081 |
| Mongo BD | `db-application` (Docker: host 27018) | `db-application-api-test` (sin puerto en host) |
| RabbitMQ | 5672 (AMQP), 15672 (UI), usuario/clave `routewaste` | no se usa (runner `docker`) |
| Front (Vite) | 5173 | 5174 (`dev:e2e`) |

## Docker (stack `full`)

- `docker-compose.yml` fija `name: sensor-app`: el proyecto (contenedores `sensor-app-*`, volúmenes `sensor-app_*`) es el mismo se lance desde donde se lance. Sin él, Compose usaba el nombre de la carpeta y `npm start` desde un montaje de WSL/Docker Desktop (`/mnt/wsl/docker-desktop-bind-mounts/...`) creaba otro proyecto que chocaba con los `container_name` fijos (`mongo`, `rabbitmq`, `back-end`, `front-end`).
- `front-end` (nginx, `Dockerfile.dist` por defecto) sirve `front-end/dist` y hace proxy de `/api/` (incluido SSE, sin buffering) a `back-end:8080`; el build de producción usa `VITE_APP_API_URL=/api/v1/` (`.env.production`), es decir, mismo origen.
- `back-end` (perfil Spring `docker`) → `mongodb:27017` y `rabbitmq:5672`; con el runner por defecto no monta el socket de Docker.
- `rabbitmq` (`rabbitmq:4.1-management-alpine`, `hostname: rabbitmq` para que el volumen `rabbitmq_volume` conserve los datos) y `algorithm-worker` (imagen `sensor-app_algorithm:latest`, `pull_policy: never`, entrypoint `com.ull.worker.WorkerMain`, `deploy.replicas: ${ALGORITHM_WORKERS:-1}`, 512 MiB cada uno, healthcheck `wget` a `:8090/health/ready`, logs JSON, agente OTel opt-in como el back-end con `OTEL_SERVICE_NAME=routewaste-algorithm-worker`). Perfiles `rabbitmq`, `back-end`, `full`. La imagen del algoritmo debe existir antes (la construye `npm start`).
- `demand-worker` (imagen `sensor-app_demand:latest` construida desde `demand/`, `deploy.replicas: ${DEMAND_WORKERS:-1}`, `${DEMAND_WORKER_MEMORY:-512m}`, healthcheck Python a `:8091/health/ready`, logs JSON). Mismos perfiles; el override del runner Docker lo saca.
- `docker-compose.docker-runner.yml` (override, runner Docker): pone `ALGORITHM_RUNNER=docker`, monta `/var/run/docker.sock` en el back-end y saca a RabbitMQ y a los workers de los perfiles activos (`!override` / `!reset`, Compose ≥ 2.24).
- Healthchecks encadenados: mongodb (`mongosh ping`) y rabbitmq (`rabbitmq-diagnostics ping`) → back-end (`/api/v1/application-overview`) → front-end.
- Observabilidad **opt-in**: `otel-lgtm` (solo perfil `observability`; Grafana en `:3000`, OTLP en `:4317/:4318`). El back-end lleva el agente Java de OpenTelemetry en la imagen (`/otel/`), pero `JAVA_TOOL_OPTIONS=${OTEL_JAVA_AGENT_OPTIONS:-}` lo deja vacío por defecto; `npm run start:observability` (o `OBSERVABILITY=true` en `.env`) rellena esa variable y activa el perfil. Dashboard aprovisionado desde `observability/grafana/`. `depends_on` con `required: false`, así que sin el perfil todo arranca igual.
- El front **no** se puede construir dentro de Docker: `@ull-tfg/ull-tfg-typescript@1.0.0` devuelve `409 Package file checksum mismatch` en GitHub Packages. Por eso se compila en el host con el `node_modules` existente; `build-front-end-for-docker.mjs` no reinstala si ya está. Esto también rompe el workflow de CI del front.
- Puertos y opciones configurables en `.env`: `FRONTEND_PORT` (80), `BACKEND_PORT` (8080), `MONGO_PORT` (27018), `RABBITMQ_PORT` (5672), `RABBITMQ_MANAGEMENT_PORT` (15672), `RABBITMQ_USERNAME`/`RABBITMQ_PASSWORD` (`routewaste`), `ALGORITHM_RUNNER` (`rabbitmq`), `ALGORITHM_WORKERS` (1), `ALGORITHM_WORKER_MEMORY` (512m), `ALGORITHM_WORKER_SOLVE_TIMEOUT_SECONDS` (600), `DEMAND_WORKERS` (1), `DEMAND_WORKER_MEMORY` (512m).

## CI

`.github/workflows/*_publish-docker-image.yml`: en push a `main` que toque cada módulo (back-end y algorithm también con cambios en `contract/**`), construye y publica la imagen en Docker Hub (`alu0101540153/sensor-app_*`). El back-end ejecuta `mvn -Pgithub clean package` (tests incluidos) con un servicio Mongo.

## Notas

- Observabilidad documentada en `observability/README.md`: cualquier cambio relacionado (métricas, fases, dashboard, runners) debe reflejarse ahí.
- **Diario de trabajo** en `docs/DIARIO.md` (español): al terminar cada tarea, añadir una entrada al final (fecha, petición, qué se hizo, por qué, resultados con números, verificación, pendientes), actualizar el índice y la tabla "Pendientes abiertos". Si se hace commit, anotar su hash en la entrada.
- Documentación adicional: `back-end/CONTAINER_API_EXAMPLES.md`, `back-end/PRUEBAS-MONGODB.md`, `front-end/FRONTEND_FILTER_GUIDE.md` (puede estar desactualizada).
- Swagger UI: `http://localhost:8080/swagger-ui.html`.
- Entorno del autor: Windows; los scripts `.sh` requieren Git Bash/WSL.
