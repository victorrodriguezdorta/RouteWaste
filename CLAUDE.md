# CLAUDE.md

Contexto general de **RouteWaste** (repo `sensor-app`), TFG de la ULL: plataforma para planificar infraestructura de recogida de residuos y rutas diarias de vehículos. El [README.md](README.md) contiene la tabla completa de campos del dominio y la descripción del algoritmo; este fichero resume lo necesario para trabajar en el código.

## Estructura del monorepo

| Carpeta | Qué es | Stack |
|---|---|---|
| `back-end/` | API REST, dominio, persistencia | Spring Boot 3.4, Java 17, Maven, MongoDB, springdoc (Swagger) |
| `front-end/` | UI de gestión y ejecución del algoritmo | Vue 3 + TypeScript, Vite, Vuetify 4, Pinia, vue-i18n, Leaflet, Vitest, Playwright |
| `algorithm/` | Motor de planificación standalone (CLI JSON in → JSON out) | Java 17 (imagen Docker con JRE 21), `org.json`, JUnit 5 |
| raíz | Orquestación: `docker-compose.yml`, scripts npm, tests Newman (`rest-api_tests.json`), `sheriff.sh` | Node, Docker Compose |

Otros: `bulk-import-examples/` (JSON de ejemplo para importación masiva), `scripts/` (Node: build Docker del front, generar colección Postman, esperar al backend de test), `images/`.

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
- Capa REST (`adapter/rest/`): rutas centralizadas en `ApiRoutes` (`/api/v1/...`). Request bodies con deserializers Jackson propios (`json/`), respuestas mediante `mapper/` + `serialization/`. Errores en `GlobalExceptionHandler`.
- Endpoints: CRUD + `/bulk` + `/bulk/import` (multipart) para `containers`, `facilities`, `vehicles`; `infrastructure-plans` (GET lista/detalle, DELETE, `GET /execution-events` SSE); `POST /algorithms/execute`; `GET /application-overview`.
- Perfiles Spring: default (Mongo `localhost:27017/db-application`, logs `es.ull.project` en DEBUG), `dev` (activo en Docker junto a `docker`; `es.ull.project` en INFO para no volcar los payloads del algoritmo a los logs/Loki), `docker` (ejecuta imagen pre-construida del algoritmo), `api-test` (puerto 8081, BD `db-application-api-test`), `memory`, `sample-data` (`SampleDataSeeder`).

### Flujo de ejecución del algoritmo (asíncrono)

1. `POST /api/v1/algorithms/execute` ([AlgorithmController](back-end/src/main/java/es/ull/project/adapter/rest/controller/AlgorithmController.java)) valida, aplica defaults (inicio 08:00, transfer 0, `GreedyWeights.defaultWeights()`, presupuesto ∞) y crea un `InfrastructurePlan` en estado `RUNNING`.
2. `AsyncRunAlgorithmExecutionJobRunner` (`@EnableAsync`) lanza `RunAlgorithmExecutionJobService`: resuelve entidades → serializa payload → `AlgorithmRunner` → persiste resultado (`COMPLETED`) o marca `FAILED` con `failureReason`.
3. [AlgorithmDockerRunner](back-end/src/main/java/es/ull/project/adapter/docker/AlgorithmDockerRunner.java) ejecuta el módulo `algorithm` vía `docker compose run --rm algorithm` (local) o `docker run -i sensor-app_algorithm:latest` (perfil `docker`), enviando el JSON por **stdin** y extrayendo el último JSON válido de stdout. **Hace falta Docker disponible** para ejecutar el algoritmo desde el back-end.
4. Se notifica por SSE (`plan-updated`) y el front lo escucha en `use-infrastructure-plan-execution-events.ts`.

Observabilidad: `RunAlgorithmExecutionJobService` mide cada ejecución y sus fases a través del puerto `application/repository/observability/AlgorithmExecutionTelemetry` (adaptador `adapter/observability/OpenTelemetry*`, cableado en `ObservabilityConfiguration` con `GlobalOpenTelemetry`). El algoritmo añade `executionMetrics` (ms por fase interna) a su JSON de salida; el back-end lo lee de forma opcional. Sin el agente Java de OpenTelemetry todo es no-op.

Invariantes de planes: editar una entidad maestra marca como `OBSOLETE` los planes que la usan (`InvalidateInfrastructurePlansOnEntityEditService`); borrarla elimina los planes que la referencian (`DeleteInfrastructurePlansReferencingEntityService`).

### Módulo `algorithm/` (`com.ull`)

- `Main` lee el problema (arg[0] o stdin) → `DeliveryPlanningProblemJsonFileSupplier` → `Algorithm.run()` → `DeliveryPlanningSolutionToJson` → stdout.
- Fases: (1) clusterización, cada contenedor a la facility más cercana; (2) greedy diario por facility/vehículo con `score = distanceWeight·normDist − fillWeight·normFill` (prioridad extra a desbordados, capacidad en litros y kg); (3) estados diarios de contenedores y alertas.
- Su dominio está duplicado (versión reducida) respecto al back-end: cambios en el contrato JSON hay que reflejarlos en ambos lados (`JacksonAlgorithmExecutionPayloadSerializer` / `PersistAlgorithmExecutionResultService` en back-end y `io/` en algorithm). Payloads de prueba: `algorithm/payload-test.json`, `payload-two-facilities.json`.

### Front-end (`front-end/src/`)

- Alias `@` → `src/`. API base desde `VITE_APP_API_URL` (con barra final): `.env.development` → 8080, `.env.e2e` → 8081, `.env.production` → `/api/v1/` (proxy nginx).
- `domain/` (entidades/VOs en TS), `application/` (`model/<x>-management/<op>/…-command|result.ts`, `usecase/`, `service/`, `repository/` interfaces), `adapter/http/` (repositorios HTTP, request/response JSON, mappers), `adapter/vuejs/` (views, components, stores Pinia, composables, charts, i18n, router).
- Patrón: store Pinia → `*Service` → `*HttpRepository`; todo devuelve `Either<DataError, Result>`.
- i18n `es` (por defecto) / `en` en `adapter/vuejs/locales/*.json`: cualquier texto nuevo de UI debe ir en ambos ficheros. Errores del backend se traducen en `utils/translate-backend-error.ts`.
- Vuetify registra componentes explícitamente en `main.ts`: si usas un componente `V*` nuevo, añádelo ahí.
- Nombres de ficheros TS en kebab-case; componentes Vue en PascalCase.

## Comandos

```bash
# Back-end
cd back-end && mvn spring-boot:run          # necesita Mongo en localhost:27017
cd back-end && mvn test                      # algunos tests usan Mongo (db-application-test)
cd back-end && mvn test -Dtest=ContainerTests

# Front-end
cd front-end && npm install && npm run dev   # Vite en 5173
cd front-end && npm run test                 # Vitest (src/test/**/*.test.ts)
cd front-end && npx vitest run src/test/domain/entity/container.test.ts
cd front-end && npm run build                # vue-tsc -b + vite build (chequeo de tipos)

# Algorithm
cd algorithm && mvn test
cd algorithm && mvn -DskipTests package assembly:single

# Desde la raíz (Docker)
npm start                    # scripts/start.mjs: build front en host + imagen algorithm + compose --profile full up --wait, verifica y abre http://localhost (sin observabilidad)
npm run stop | logs | status
npm run start:observability  # igual que npm start + Grafana/otel-lgtm y agente OTel en el back-end
npm run observability:up     # solo Grafana/otel-lgtm (http://localhost:3000)
npm run test:api:full        # jar + stack api-test + Newman + down
npm run test:e2e:full        # jar + stack api-test + Playwright + down
npm run postman:generate     # regenera rest-api_tests.json / rest-api_environment.json
python loadtest/run.py       # prueba de carga de /algorithms/execute (tamaños x concurrencia, guarda RAM al 85 %, limpia sus datos LOADTEST-*)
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
| Front (Vite) | 5173 | 5174 (`dev:e2e`) |

## Docker (stack `full`)

- `front-end` (nginx, `Dockerfile.dist` por defecto) sirve `front-end/dist` y hace proxy de `/api/` (incluido SSE, sin buffering) a `back-end:8080`; el build de producción usa `VITE_APP_API_URL=/api/v1/` (`.env.production`), es decir, mismo origen.
- `back-end` (perfil Spring `docker`) → `mongodb:27017`; ejecuta el algoritmo con `docker run -i sensor-app_algorithm:latest` vía `/var/run/docker.sock` montado. La imagen del algoritmo debe existir antes (la construye `npm start`).
- Healthchecks encadenados: mongodb (`mongosh ping`) → back-end (`/api/v1/application-overview`) → front-end.
- Observabilidad **opt-in**: `otel-lgtm` (solo perfil `observability`; Grafana en `:3000`, OTLP en `:4317/:4318`). El back-end lleva el agente Java de OpenTelemetry en la imagen (`/otel/`), pero `JAVA_TOOL_OPTIONS=${OTEL_JAVA_AGENT_OPTIONS:-}` lo deja vacío por defecto; `npm run start:observability` (o `OBSERVABILITY=true` en `.env`) rellena esa variable y activa el perfil. Dashboard aprovisionado desde `observability/grafana/`. `depends_on` con `required: false`, así que sin el perfil todo arranca igual.
- El front **no** se puede construir dentro de Docker: `@ull-tfg/ull-tfg-typescript@1.0.0` devuelve `409 Package file checksum mismatch` en GitHub Packages. Por eso se compila en el host con el `node_modules` existente; `build-front-end-for-docker.mjs` no reinstala si ya está. Esto también rompe el workflow de CI del front.
- Puertos configurables en `.env`: `FRONTEND_PORT` (80), `BACKEND_PORT` (8080), `MONGO_PORT` (27018).

## CI

`.github/workflows/*_publish-docker-image.yml`: en push a `main` que toque cada módulo, construye y publica la imagen en Docker Hub (`alu0101540153/sensor-app_*`). El back-end ejecuta `mvn -Pgithub clean package` (tests incluidos) con un servicio Mongo.

## Notas

- Observabilidad documentada en `observability/README.md`: cualquier cambio relacionado (métricas, fases, dashboard, runners) debe reflejarse ahí.
- **Diario de trabajo** en `docs/DIARIO.md` (español): al terminar cada tarea, añadir una entrada al final (fecha, petición, qué se hizo, por qué, resultados con números, verificación, pendientes), actualizar el índice y la tabla "Pendientes abiertos". Si se hace commit, anotar su hash en la entrada.
- Documentación adicional: `back-end/CONTAINER_API_EXAMPLES.md`, `back-end/PRUEBAS-MONGODB.md`, `front-end/FRONTEND_FILTER_GUIDE.md` (puede estar desactualizada).
- Swagger UI: `http://localhost:8080/swagger-ui.html`.
- Entorno del autor: Windows; los scripts `.sh` requieren Git Bash/WSL.
