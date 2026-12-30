# Diario de trabajo — RouteWaste

Registro cronológico de lo que se va haciendo en el proyecto: qué se pidió, qué se hizo, por qué, los **resultados finales** (números incluidos) y lo que queda pendiente. La entrada más reciente va **al final**.

- Documentación técnica detallada de la observabilidad: [observability/README.md](../observability/README.md)
- README general: [README.md](../README.md)

## Índice

| # | Fecha | Tema | Estado |
|---|-------|------|--------|
| 1 | 2026-12-21 | [Observabilidad con Grafana + OpenTelemetry](#1--2026-12-21--observabilidad-con-grafana--opentelemetry) | ✅ Hecho (commit `012c86b`) |
| 2 | 2026-12-21 | [Observabilidad opcional (opt-in)](#2--2026-12-21--observabilidad-opcional-opt-in) | ✅ Hecho (commit `012c86b`) |
| 3 | 2026-12-21 | [Documentación de observabilidad](#3--2026-12-21--documentación-de-observabilidad) | ✅ Hecho (commit `012c86b`) |
| 4 | 2026-12-21 | [Logs del back-end a INFO en Docker](#4--2026-12-21--logs-del-back-end-a-info-en-docker) | ✅ Hecho (sin commit) |
| 5 | 2026-12-21 | [Prueba de carga: línea base del runner `docker-image`](#5--2026-12-21--prueba-de-carga-línea-base-del-runner-docker-image) | ⚠️ Parcial: faltan concurrencias 10 y 20 (sin commit) |
| 6 | 2026-12-21 | [Creación de este diario](#6--2026-12-21--creación-de-este-diario) | ✅ Hecho (sin commit) |
| 7 | 2026-12-21 | [Persistencia por lotes: fin del N+1 en `persist-result`](#7--2026-12-21--persistencia-por-lotes-fin-del-n1-en-persist-result) | ✅ Hecho (sin commit) |
| 8 | 2026-12-21 | [Límite de memoria de WSL2 (`vmmemWSL`)](#8--2026-12-21--límite-de-memoria-de-wsl2-vmmemwsl) | ⚠️ Fichero creado; falta `wsl --shutdown` para aplicarlo |
| 9 | 2026-12-21 | [Ejecución del algoritmo con colas RabbitMQ](#9--2026-12-21--ejecución-del-algoritmo-con-colas-rabbitmq) | ✅ Hecho y verificado en Docker; falta la prueba de carga comparativa (sin commit) |
| 10 | 2026-12-29 | [Un solo worker por defecto](#10--2026-12-29--un-solo-worker-por-defecto) | ✅ Hecho y aplicado a la pila en marcha (sin commit) |
| 11 | 2026-12-29 | [Prioridad 1: el worker como microservicio](#11--2026-12-29--prioridad-1-el-worker-como-microservicio) | ✅ Hecho y verificado en Docker; falta ver las trazas y métricas del worker en Grafana (sin commit) |
| 12 | 2026-12-29 | [Predicción de demanda diaria con Voronoi (microservicio Python)](#12--2026-12-29--predicción-de-demanda-diaria-con-voronoi-microservicio-python) | ✅ Hecho y verificado en Docker; falta Grafana y Sheriff; semántica corregida en la 13 (sin commit) |
| 13 | 2026-12-29 | [Predicción solo para la ejecución, sin tipos; búsqueda por nombre; 50 contenedores Test1](#13--2026-12-29--predicción-solo-para-la-ejecución-sin-tipos-búsqueda-por-nombre-50-contenedores-test1) | ✅ Hecho y verificado con tests, CLI y capturas; desplegado en Docker, falta la prueba de punta a punta (sin commit) |
| 14 | 2026-12-29 | [Escenario SIM1: 200 contenedores, 3 instalaciones y 6 camiones](#14--2026-12-29--escenario-sim1-200-contenedores-3-instalaciones-y-6-camiones) | ✅ Generado e importado y ejecutado en un back-end de prueba; falta probarlo en la UI (sin commit) |
| 15 | 2026-12-30 | [Distancia máxima diaria por camión en lugar de límite de descargas](#15--2026-12-30--distancia-máxima-diaria-por-camión-en-lugar-de-límite-de-descargas) | ✅ Hecho y verificado con tests y por REST; SIM1 recalibrado a 19 km; desplegado con `npm start` en la entrada 16 (sin commit) |
| 16 | 2026-12-30 | [`npm start` desde otra carpeta: nombre de proyecto de Compose fijo](#16--2026-12-30--npm-start-desde-otra-carpeta-nombre-de-proyecto-de-compose-fijo) | ✅ Hecho y desplegado; quedan dos volúmenes vacíos del proyecto erróneo (sin commit) |

Pendientes abiertos: ver [al final](#pendientes-abiertos).

---

## 1 · 2026-12-21 · Observabilidad con Grafana + OpenTelemetry

**Petición.** Añadir observabilidad y monitorización, dockerizada, para poder **comparar los tiempos de ejecución del algoritmo**. Hoy el algoritmo se ejecuta lanzando un contenedor por ejecución; en el futuro se quiere pasar a RabbitMQ (no ahora). Base propuesta: la imagen `grafana/otel-lgtm`.

**Qué se hizo.**

- **Stack de observabilidad**: servicio `otel-lgtm` en `docker-compose.yml` (imagen `grafana/otel-lgtm:0.44.0`: Collector OpenTelemetry + Tempo + Prometheus + Loki + Grafana). Grafana en `:3000` sin login, OTLP en `:4317`/`:4318`, datos en el volumen `otel_lgtm_volume`.
- **Agente Java de OpenTelemetry 2.34.0** dentro de la imagen del back-end (`/otel/`). Sin tocar código instrumenta HTTP, MongoDB, `@Async`, logs (a Loki con `trace_id`) y JVM.
- **Telemetría propia del algoritmo** con arquitectura hexagonal:
  - Puerto `application/repository/observability/AlgorithmExecutionTelemetry` (+ `AlgorithmExecutionObservation`, `AlgorithmExecutionDescriptor`, `AlgorithmExecutionPhase`).
  - Adaptador `adapter/observability/OpenTelemetry*` y cableado en `ObservabilityConfiguration`.
  - `RunAlgorithmExecutionJobService` mide cada ejecución y sus fases: `resolve-entities`, `serialize-payload`, `run-algorithm`, `persist-result`.
  - Métricas `routewaste_algorithm_execution_duration_seconds` y `routewaste_algorithm_phase_duration_seconds` (etiquetas `runner`, `phase`, `outcome`) y spans `algorithm.execution` con el tamaño del problema.
- **El algoritmo mide sus propios pasos**: `Main.java` añade `executionMetrics` a su JSON de salida (`jvmStartupMillis`, `readInputMillis`, `parseMillis`, `solveMillis`, `serializeMillis`). El back-end lo lee de forma opcional y lo registra como fases `algorithm-*`.
- **Runner identificado**: `AlgorithmRunner.getRunnerName()` → `docker-image` (Docker) o `docker-compose` (local). Un futuro runner RabbitMQ solo tiene que devolver su nombre para compararse en el mismo dashboard.
- **Dashboard aprovisionado** "RouteWaste - Ejecución del algoritmo" (`observability/grafana/`): ejecuciones, media, p95, overhead de lanzamiento, duración por fase y por runner, evolución, tabla de ejecuciones (Tempo), logs (Loki), HTTP y JVM.

**Por qué así.**

- Agente en vez de librerías: cero código, cubre MongoDB, `@Async` y logs, e instrumentará RabbitMQ automáticamente.
- Puerto/adaptador: la capa de aplicación no depende de OpenTelemetry (testeable y coherente con Sheriff `JAVA_HEXAGONAL`).
- El contenedor del algoritmo no envía telemetría (vive segundos; un agente distorsionaría lo medido): devuelve sus tiempos en la salida.

**Problemas encontrados y resueltos.**

| Problema | Solución |
|----------|----------|
| Con 3 ejecuciones reales, el panel "Ejecuciones" mostraba 1: `increase()` de Prometheus pierde la primera muestra de cada serie nueva, y eso sesgaba también las medias. | Prometheus con `--enable-feature=created-timestamp-zero-ingestion` (vía `PROMETHEUS_EXTRA_ARGS`). Verificado: 2 ejecuciones nuevas → contador 2. |
| Las claves de atributos con guiones (`algorithm-solve_ms`) dan problemas en TraceQL. | Renombradas a `routewaste.algorithm.reported.solveMillis`, etc. |
| El healthcheck cada 5 s generaba una traza cada 5 s. | `start_interval: 2s` al arrancar y `interval: 30s` después. |

**Verificación.** 596 tests del back-end en verde (incluidos tests nuevos del adaptador, del servicio y del enum de fases). Tests del algoritmo en verde. Stack real levantado: métricas en Prometheus, trazas en Tempo, logs en Loki y todas las consultas del dashboard evaluadas con datos reales. Los planes de prueba creados se borraron.

**Resultados (5 ejecuciones manuales, `docker-image`, 3 instalaciones, 10 vehículos, 10 contenedores, 3–14 días).**

| Medida | Valor |
|--------|-------|
| Ejecución total | 1,7–2,4 s (primera en frío: ~11 s) |
| `run-algorithm` | 0,9–1,6 s |
| Cálculo del algoritmo (`algorithm-solve`) | ~26 ms |
| Overhead de lanzamiento (contenedor + JVM + E/S) | ~1,5 s de media |
| `persist-result` | ~0,8 s (≈380 `find` + 325 `update` en Mongo) |

**Conclusiones.** Casi todo el tiempo de `run-algorithm` es arrancar el contenedor, no calcular (lo que eliminaría un worker RabbitMQ). Persistir cuesta casi lo mismo que ejecutar el algoritmo (patrón N+1 en Mongo).

**Notas.** `algorithm/payload-test.json` tiene BOM UTF-8 y el algoritmo falla si se le pasa tal cual (problema anterior, no afecta al back-end). Sheriff no se ha ejecutado sobre el código nuevo.

---

## 2 · 2026-12-21 · Observabilidad opcional (opt-in)

**Petición.** Poder ejecutar el proyecto en Docker **sin** observabilidad, salvo que se pida explícitamente.

**Qué se hizo.**

- `otel-lgtm` solo en el perfil `observability` (antes también en `full`).
- El back-end carga el agente con `JAVA_TOOL_OPTIONS=${OTEL_JAVA_AGENT_OPTIONS:-}`: vacío por defecto, así que no se carga.
- `scripts/start.mjs`: opción `--observability` (o `OBSERVABILITY=true` en `.env`) que activa el perfil y la variable.
- `package.json`: nuevo `npm run start:observability`; `stop`, `logs` y `status` cubren también `otel-lgtm`.
- `.env.example`: `OBSERVABILITY`, puertos y versión. Se quitó `OTEL_SDK_DISABLED` (ya no hace falta).

| Comando | Resultado |
|---------|-----------|
| `npm start` | Mongo + back-end + front, sin `otel-lgtm` y sin agente. |
| `npm run start:observability` | Lo anterior + Grafana/OpenTelemetry y el agente. |

**Verificación.** Probados los dos modos con el stack real: sin observabilidad solo corren 3 contenedores, `JAVA_TOOL_OPTIONS` está vacío y una ejecución del algoritmo termina en `COMPLETED`; con observabilidad corre `otel-lgtm`, el agente se carga y llegan métricas.

**Nota.** Sin observabilidad, el log muestra `Picked up JAVA_TOOL_OPTIONS:` vacío: es solo un aviso de la JVM, no carga nada.

---

## 3 · 2026-12-21 · Documentación de observabilidad

**Petición.** Un documento que explique qué se hizo, por qué y cómo funciona, con estilo parecido al README general y enlazado desde él.

**Qué se hizo.**

- [observability/README.md](../observability/README.md) (en inglés, como el README): motivación, inicio rápido, arquitectura, stack, diseño opt-in, agente, telemetría del algoritmo, cómo leer los tiempos, dashboard con consultas de ejemplo, decisiones de diseño, mediciones, ejecución fuera de Docker, tests, ficheros, cómo ampliarlo y resolución de problemas.
- README general: enlace junto a la memoria del proyecto, fila `observability/` en la estructura y sección *Observability* resumida con enlace.
- `CLAUDE.md`: regla de mantener ese documento al día.

**Corrección hecha al revisar.** Se había recomendado `docker compose down -v` para liberar espacio, pero podría borrar también el volumen de MongoDB. Cambiado por borrar solo `sensor-app_otel_lgtm_volume`.

---

## 4 · 2026-12-21 · Logs del back-end a INFO en Docker

**Petición.** Bajar el log de `es.ull.project` a INFO en el perfil `dev` para no mandar ~230 KB por ejecución a Loki.

**Qué se hizo.** El perfil `dev` (activo en Docker junto a `docker`) no tenía fichero propio y el DEBUG venía de `application.yml`. Creado `back-end/src/main/resources/application-dev.yml` con `es.ull.project: INFO`. En local sin perfil sigue en DEBUG.

**Resultado.**

| | Antes | Después |
|---|---|---|
| Log del algoritmo en Loki por ejecución | cientos de KB (payload y respuesta completos) | **~0,8 KB** (inicio/fin, tamaños, código de salida) |

Quedan 4 líneas DEBUG cortas de `org.springframework.web` (sigue en DEBUG en `application.yml`).

> **Corrección (entrada 7).** Los ~0,8 KB son solo los logs del runner y del job. Los conversores de MongoDB (`adapter/mongodb/reader|writer`) siguen escribiendo una línea INFO **por documento**: una ejecución de 300 contenedores manda unas 3.800 líneas (≈560 KB) a Loki. Ver pendientes.

**Problema encontrado.** Al lanzar Compose a mano desde **Git Bash**, la ruta `/otel/...` se convierte en `C:/Program Files/Git/otel/...` y el back-end no arranca. `npm run start:observability` no se ve afectado. Documentado: anteponer `MSYS_NO_PATHCONV=1`.

---

## 5 · 2026-12-21 · Prueba de carga: línea base del runner `docker-image`

**Petición.** Script `loadtest/run.py` que cree planes de 10, 100 y 300 contenedores (sintéticos por La Laguna y Santa Cruz si faltan), lance 1, 5, 10 y 20 ejecuciones simultáneas, mida el tiempo hasta que terminen todas, imprima tamaño, concurrencia, tiempo total, fallos, mediana y p95, guarde `docker stats`, pare si la RAM pasa del 85 % y borre todo al final.

**Qué se hizo.** `loadtest/run.py` (solo librería estándar de Python):

- Usa primero los contenedores reales; crea los que faltan como `LOADTEST-xxxxx` (marcados también en `gisReference`) con `POST /containers/bulk`.
- Las N peticiones salen a la vez (`threading.Barrier`).
- Consulta el estado con **una** petición a la lista de planes cada 0,5 s (~300 bytes/plan), no con el detalle (~94 KB/plan), para no cargar el back-end.
- Empieza por la concurrencia más baja; vigila la RAM cada segundo y no arranca escenarios nuevos si se supera `--ram-limit`; se niega a empezar si ya está por encima.
- Guarda cada plan y contenedor de prueba en `loadtest/results/.loadtest-state.json` en cuanto existe y los borra al final, con Ctrl+C o en la siguiente ejecución (`--cleanup-only` también). Los datos reales no se tocan.
- Resultados en `loadtest/results/<fecha>/` (ignorado por git): `summary.md`, `results.json`, `docker-stats.jsonl`, `ram.csv`.

**Incidencia.** El equipo (16 GB) ya estaba al **88,5 % de RAM** antes de empezar (compresión de memoria de Windows ~3,9 GB, VM de Docker ~2,2 GB, Edge ~2 GB, VS Code ~1,1 GB). Decisión: lanzar con `--ram-limit 92`.

**Resultado.** La prueba se **paró sola** tras 6 de 12 escenarios (RAM al 92,2 % en 300 × 5). **0 fallos.** Limpieza completa: 18 planes y 275 contenedores sintéticos borrados; la BD volvió a 25 contenedores y los 4 planes originales.

Vista del cliente (3 instalaciones, 11 vehículos, 7 días):

| Contenedores | Simultáneas | Hasta terminar todas | Fallos | Mediana | p95 |
|---:|---:|---:|---:|---:|---:|
| 10 | 1 | 1,56 s | 0/1 | 1,56 s | 1,56 s |
| 100 | 1 | 2,67 s | 0/1 | 2,67 s | 2,67 s |
| 300 | 1 | 4,80 s | 0/1 | 4,80 s | 4,80 s |
| 10 | 5 | 2,15 s | 0/5 | 1,61 s | 2,15 s |
| 100 | 5 | 3,72 s | 0/5 | 3,72 s | 3,72 s |
| 300 | 5 | 5,35 s | 0/5 | 5,35 s | 5,35 s |
| 10 / 100 / 300 | 10 y 20 | no ejecutado (RAM) | | | |

Vista del servidor (media por ejecución, trazas de Tempo):

| Contenedores | Simultáneas | Total | `run-algorithm` | `persist-result` | `algorithm-solve` | Comandos Mongo |
|---:|---:|---:|---:|---:|---:|---:|
| 10 | 1 | 1,05–1,54 s | 0,56–0,76 s | 0,46–0,73 s | 24–26 ms | 529 |
| 100 | 1 | 2,56 s | 0,62 s | 1,84 s | 29 ms | 3.027 |
| 300 | 1 | 4,21 s | 0,69 s | 3,36 s | 49 ms | 6.589 |
| 10 | 5 | 1,52 s | 1,08 s | 0,42 s | 41–92 ms | 529 |
| 100 | 5 | 3,22 s | 1,18 s | 1,94 s | 69–96 ms | 3.027 |
| 300 | 5 | 4,86 s | 1,54 s | 3,12 s | 102–130 ms | 6.589 |

Pico de memoria: back-end 812 MiB (335 en reposo), MongoDB 267 MiB, otel-lgtm 911 MiB; hasta 5 contenedores del algoritmo a la vez.

**Conclusiones.**

1. **El algoritmo no es el cuello de botella**: calcula en 25–130 ms. `run-algorithm` se queda en ~0,6–0,7 s sea cual sea el tamaño (arranque de contenedor + JVM); con 5 simultáneas sube a 1,1–1,5 s. Es lo que RabbitMQ debería reducir.
2. **La persistencia domina en planes grandes**: 0,46 → 1,84 → 3,36 s y 529 → 3.027 → 6.589 comandos Mongo (≈1 por documento). Con 300 contenedores es el 70–80 % del total. Agrupar escrituras probablemente mejoraría más que cambiar de runner.
3. **Hasta 5 simultáneas escala bien** (5,35 s frente a 4,80 s con una).
4. **`@Async` usa el pool por defecto de Spring Boot (8 hilos, cola ilimitada)**: con más de 8 simultáneas, el resto espera en cola. Afecta a cualquier runner.
5. Mediana = p95 en algunas filas porque las ejecuciones de un escenario terminan con <0,15 s de diferencia y el sondeo es cada 0,5 s.

---

## 6 · 2026-12-21 · Creación de este diario

**Petición.** Un documento tipo diario donde ir apuntando lo que se hace y los resultados finales.

**Qué se hizo.** Este fichero (`docs/DIARIO.md`), con las entradas 1–5 reconstruidas, enlace desde el README general y desde `observability/README.md`, y regla en `CLAUDE.md` para añadir una entrada por cada tarea.

---

## 7 · 2026-12-21 · Persistencia por lotes: fin del N+1 en `persist-result`

**Petición.** `persist-result` hacía 6.589 operaciones contra Mongo con 300 contenedores. Explicar dónde están y por qué, agrupar lecturas (`$in`) y escrituras (`bulkWrite`/`insertMany`) sin cambiar el comportamiento ni romper la arquitectura hexagonal ni los tests, y repetir `python loadtest/run.py --concurrency 1,5`.

**Dónde estaban (traza real de 300 contenedores en Tempo).** De las 6.589, **5.960** eran de `persist-result`. Todas salen de `PersistAlgorithmExecutionResultService`, que hacía una llamada al repositorio por cada referencia o documento:

| Origen | Operación | Nº |
|--------|-----------|---:|
| `readContainerDailyStates`: un `findById` de contenedor por cada estado diario (contenedor × día) | `find containers` | 2.749 |
| `resolveContainers`: un `findById` por cada contenedor de cada cluster | `find containers` | 300 |
| `resolveVehicle`: un `findById` por plan diario (solo hay 11 vehículos distintos) | `find vehicles` | 77 |
| `resolveFacility`: uno por cluster | `find facilities` | 3 |
| `save` de cada estado diario (en Mongo, `save` = `replaceOne` con upsert) | `update containerDailyStates` | 2.749 |
| `save` de cada plan diario / asignación | `update daily_plans` / `serviceassignments` | 77 / 3 |
| Lectura del plan pendiente y guardado final | `find` / `update infrastructureplans` | 1 / 1 |

Las otras 629 son el mismo patrón fuera de esta fase: 314 en `resolve-entities` y 315 al validar la petición HTTP.

**Qué se hizo.**

- **Puertos** (`application/repository`): `findAllById(Collection<UUID>)` en `ContainerRepository`, `FacilityRepository` y `VehicleRepository`; `saveAll(Collection<T>)` en `ContainerDailyStateRepository`, `DailyPlanRepository` y `ServiceAssignmentRepository`. Son métodos `default` que llaman a `findById`/`save` uno a uno, así que los adaptadores en memoria y los dobles de test siguen funcionando sin tocarlos.
- **Adaptadores Mongo**: los sobrescriben usando la nueva clase `adapter/mongodb/support/MongoBatchOperations`. Las lecturas hacen un `find` con `_id: {$in: [...]}`. Las escrituras hacen un `bulkWrite` ordenado de `replaceOne` con upsert.
- **Servicio**: antes de procesar la respuesta del algoritmo, recoge todos los IDs de instalaciones, vehículos y contenedores (clusters, paradas y estados diarios) y los carga con una llamada por tipo. El resto del método lee de esos mapas. Los hijos se guardan con un `saveAll` por colección, en el mismo orden que antes.

**Por qué así.**

- **`bulkWrite` de `replaceOne` con upsert en vez de `insertMany`**: es exactamente lo que `MongoTemplate.save` manda por cada entidad (mismo filtro, mismo documento de los conversores propios, insertar o reemplazar, y parar en el primer error), pero en un solo comando. `insertMany` fallaría si un documento ya existiera, y eso cambiaría la semántica de `save`.
- **Métodos `default` en los puertos**: la capa de aplicación sigue sin saber nada de Mongo, y no hay que tocar los adaptadores que no saben agrupar.
- **Recoger los IDs con tolerancia**: las referencias mal formadas se ignoran al recogerlas. Es la pasada normal la que valida y lanza o se salta cada caso exactamente igual que antes.

**Verificación.**

- **Tests**: 606 tests del back-end en verde; eran 596 y hay 10 nuevos.
  - Tests del servicio con repositorios que cuentan llamadas: una lectura agrupada por tipo y cero `findById` sueltos; un `saveAll` por colección y cero `save` sueltos.
  - Tests de que se mantiene el comportamiento: un contenedor que no existe se sigue saltando, y un vehículo que no existe sigue lanzando `NoSuchElementException` sin guardar nada.
  - Tests de los métodos `default` de los puertos.
  - `MongoBatchOperationsIntegrationTests`, contra Mongo real: `saveAll` guarda el mismo documento, byte a byte, que `save`, y al repetirlo no duplica. Si no hay Mongo, se salta. Se ejecutó contra el Mongo de Docker (27018) y contra el local de WSL (27017), en `db-application-test`, y borró lo que creó.
- **Equivalencia real**: se ejecutó la misma petición (10 y 300 contenedores) antes y después del cambio y se comparó `GET /infrastructure-plans/{id}`, quitando IDs y marcas de tiempo. Resultado: **idéntico** (154 y 2.749 estados diarios, mismas rutas y métricas). Todo lo creado se borró.

**Resultado.** Operaciones Mongo en `persist-result` con 300 contenedores: **5.960 → 9**.

Prueba de carga (`--concurrency 1,5`). La RAM ya estaba al 87–92 %, así que se lanzó con `--ram-limit 95` por decisión del usuario. Se ejecutaron los 6 escenarios, con 0 fallos:

| Contenedores | Simultáneas | Antes (cliente) | Después (cliente) | Cambio | `persist-result` antes → después | Comandos Mongo por ejecución |
|---:|---:|---:|---:|---:|---:|---:|
| 10 | 1 | 1,56 s | 1,08 s | −31 % | 0,46–0,73 s → 0,05 s | 529 → 57 |
| 100 | 1 | 2,67 s | 1,14 s | −57 % | 1,84 s → 0,14 s | 3.027 → 237 |
| 300 | 1 | 4,80 s | 1,75 s | −64 % | 3,36 s → 0,26 s | 6.589 → 638 |
| 10 | 5 | 2,15 s | 1,63 s | −24 % | 0,42 s → 0,07 s | 529 → 57 |
| 100 | 5 | 3,72 s | 2,71 s | −27 % | 1,94 s → 0,25 s | 3.027 → 237 |
| 300 | 5 | 5,35 s | 2,95 s | −45 % | 3,12 s → 0,48 s | 6.589 → 638 |

Pico de memoria: back-end 506 MiB (antes 812 MiB), MongoDB 297 MiB, otel-lgtm 1,16 GiB.

**Conclusiones.**

1. `persist-result` baja un 83–93 % y deja de ser el cuello de botella. Ahora **la fase más larga en todos los escenarios es `run-algorithm`** (arrancar contenedor y JVM): 0,65 s con una ejecución y 1,1–1,8 s con 5 a la vez. Así la comparación con RabbitMQ será más limpia.
2. Quedan 629 comandos por ejecución de 300 contenedores, del mismo patrón: `resolve-entities` y la validación del controlador. Se arreglan con el mismo `findAllById`.
3. Los conversores de Mongo escriben una línea INFO por documento: 3.800 líneas y ≈560 KB por ejecución de 300 contenedores. Esto corrige la entrada 4.

**Ficheros.**

- Nuevos: `adapter/mongodb/support/MongoBatchOperations.java`, `test/.../adapter/mongodb/MongoBatchOperationsIntegrationTests.java` y `test/.../application/repository/RepositoryBatchDefaultMethodsTests.java`.
- Modificados: los 6 puertos, los 6 repositorios Mongo, `PersistAlgorithmExecutionResultService.java`, `PersistAlgorithmExecutionResultTests.java` y `observability/README.md` (sección *After batching the persistence*).

**Resultados guardados.** `loadtest/results/20261221-123730/`.

---

## 8 · 2026-12-21 · Límite de memoria de WSL2 (`vmmemWSL`)

**Petición.** El proceso `vmmemWSL` (la VM de WSL2 donde corren Docker Desktop y Ubuntu) consumía el 38,6 % de la RAM del equipo. Reducirlo.

**Diagnóstico.** De 15,7 GB de RAM, la VM ocupaba ≈6 GB:

| Origen | Memoria |
|--------|---------|
| `otel-lgtm` | 1,30 GB |
| `back-end` | 466 MB |
| `mongo` | 162 MB |
| `front-end` | 21 MB |
| Caché de disco de Linux (builds, imágenes, Mongo) | resto (≈4 GB) |

No existía `.wslconfig`: por defecto WSL2 puede usar hasta el 50 % de la RAM (≈7,8 GB) y no devuelve la caché a Windows.

**Qué se hizo.** Se creó `C:\Users\vdort\.wslconfig` (fuera del repo, configuración del equipo):

```ini
[wsl2]
memory=6GB
swap=2GB

[experimental]
autoMemoryReclaim=dropcache
sparseVhd=true
```

**Por qué.** `memory=6GB` sobra para la pila completa (≈2 GB con Grafana). `dropcache` libera la caché sin usar; se descartó `gradual` porque da problemas con Docker Desktop. `sparseVhd` permite que el disco virtual se encoja.

**Pendiente.** Aplicarlo con `npm run stop` → `wsl --shutdown` → `npm start`. Con el límite de 6 GB, la prueba de carga a concurrencia 10 y 20 (entrada 5) puede quedarse corta: si ocurre, subir temporalmente `memory` a 8 GB. Para ahorrar 1,3 GB, no levantar `otel-lgtm` si no se necesita.

## 9 · 2026-12-21 · Ejecución del algoritmo con colas RabbitMQ

**Petición.** Revisar cómo ejecuta el back-end el algoritmo, proponer mejoras, implementar colas RabbitMQ y revisar el canal SSE con el front. Todo debe funcionar en Docker. Decisiones del usuario sobre la propuesta:

1. Modelo asíncrono **por eventos**, no «publicar y esperar»: esa versión mantiene el hilo bloqueado y pierde trabajos si el back-end se reinicia, que es justo lo que se quiere resolver.
2. Añadir el estado **`QUEUED`**.
3. Mantener el runner Docker **solo si se especifica en la ejecución**, para comparar.
4. **2 workers**.

**Interpretación del punto 3.** El runner se elige **al arrancar la pila**, no por petición: `npm run start:docker-runner` (o `npm start -- --runner docker`, o `ALGORITHM_RUNNER=docker` en `.env`), igual que la observabilidad. Por defecto es `rabbitmq`, y así el socket de Docker no se monta en el back-end. Elegirlo por petición también es posible, pero obliga a tener los dos runners activos a la vez (socket montado y broker). Si se prefiere, el cambio es pequeño.

**Problemas del diseño anterior.**

- `@Async` con el pool por defecto: un trabajo vive solo en memoria y se pierde si el back-end se reinicia, dejando el plan en `RUNNING` para siempre.
- Un contenedor y una JVM nuevos por ejecución: ~0,65 s de overhead, y el back-end necesita el socket de Docker.
- Las entidades se resolvían dos veces, una al validar en el controlador y otra en el job (las 629 consultas de la entrada 7).
- SSE sin heartbeat: los proxies cortan las conexiones inactivas y el front no recuperaba los eventos perdidos al reconectar.
- `AlgorithmDockerRunner` no tenía timeout.

**Qué se hizo.**

- **Flujo** (`QUEUED` → `RUNNING` → `COMPLETED` | `FAILED`):
  - `POST /algorithms/execute` → `StartAlgorithmExecutionService` resuelve las entidades **una sola vez**, serializa, guarda el plan en `QUEUED`, lo notifica y lo entrega al `AlgorithmExecutionDispatcher`.
  - Responde 202 con `executionState: QUEUED`, o **503** si el runner no acepta la ejecución; en ese caso el plan queda `FAILED`.
  - Los resultados los aplica `CompleteAlgorithmExecutionService`, que es idempotente: ignora planes borrados o ya terminados.
- **RabbitMQ** (`adapter/messaging/rabbitmq/`, `RabbitMqConfiguration`):
  - Exchange `routewaste.algorithm` y DLX `routewaste.algorithm.dlx`.
  - Quorum queues `algorithm.requests` (`x-delivery-limit` 3) y `algorithm.results` (5), con sus colas `*.dead-letter`.
  - Mensajes persistentes con publisher confirms.
  - El ticket (plan, runner, tamaño y marcas de tiempo) viaja en cabeceras `routewaste-*`.
  - El listener de resultados tiene concurrencia 1 para mantener el orden `started` → `completed`.
  - Los listeners de las DLQ fallan el plan.
- **Worker** (`algorithm/.../worker/`):
  - La misma imagen que el algoritmo, con otro entrypoint (`com.ull.worker.WorkerMain`).
  - Prefetch 1 y ack manual solo cuando su resultado está confirmado por el broker.
  - Reconexión automática y parada ordenada.
  - `AlgorithmPipeline` lo comparte con el CLI y quita el BOM UTF-8 de la entrada.
- **Runner Docker** (`DockerAlgorithmExecutionDispatcher`):
  - Pool acotado (8 hilos, cola de 100) y timeout de 10 min por contenedor.
  - Al arrancar, falla los planes que quedaron en curso, porque vivían en memoria.
- **Fiabilidad común**:
  - `AlgorithmExecutionWatchdog` falla los planes `QUEUED`/`RUNNING` de más de 15 min.
  - `@Async` y `AsyncConfiguration` eliminados.
- **SSE**:
  - Comentario `keep-alive` cada 20 s.
  - Se reenvían todos los estados al front.
  - Refresco de la lista al reconectar (`onReconnected`), con debounce de 300 ms.
  - Las desconexiones de clientes (`AsyncRequestNotUsableException`) ya no se registran como ERROR.
- **Front**:
  - `QUEUED` en el enum. Antes, un valor desconocido se convertía en `COMPLETED`, así que un plan en cola se habría visto como terminado.
  - Chip «En cola» / «Queued» en color `info`, y `isInfrastructurePlanExecutionInProgress`.
  - Mensaje propio en el detalle del plan.
  - Textos en `es` y `en`.
- **Docker**:
  - Servicios `rabbitmq` (`4.1-management-alpine`, `hostname` fijo y volumen) y `algorithm-worker` (`replicas: ${ALGORITHM_WORKERS:-2}`, 512 MiB).
  - El back-end ya no monta el socket.
  - `docker-compose.docker-runner.yml` lo monta y saca a RabbitMQ y a los workers de los perfiles activos (`!override` / `!reset`).
  - `start.mjs` admite `--runner`, y en modo Docker para RabbitMQ y los workers si estaban corriendo.
  - Scripts nuevos: `start:docker-runner`, `rabbitmq:up` y `rabbitmq:down`.
  - Variables nuevas en `.env.example`.
- **Observabilidad**:
  - Cada paso apunta su instante en un `AlgorithmExecutionTimeline` y la ejecución completa se registra al llegar el resultado: el span empieza en la aceptación de la petición.
  - Fases nuevas: `create-plan`, `queue-wait` y `deliver-result`. `run-algorithm` es el tiempo que mide el worker.
  - Actualizados `observability/README.md` y las descripciones del dashboard.
- **Prueba de carga**: `QUEUED` cuenta como en curso, `--label` para distinguir runners, y memoria de `rabbitmq` y de los workers en el resumen.

**Por qué así.**

- **Por eventos y no RPC**: ningún hilo espera al worker, y una ejecución aceptada sobrevive a reinicios.
- **Plan guardado antes de publicar**: nunca llega un resultado de un plan que no existe.
- **Ack tras confirmar el resultado**: si el worker muere a mitad, la petición vuelve a la cola.
- **Topología declarada en los dos lados con los mismos argumentos**: el orden de arranque da igual. A cambio, el contrato está duplicado (`RabbitMqAlgorithmTopology` / `AlgorithmQueueTopology`), como ya pasaba con el JSON.
- **Credenciales `routewaste` y no `guest`**: `guest` solo puede conectarse desde localhost.
- **El stack api-test sigue con el runner Docker**: no tiene RabbitMQ, y Newman solo prueba la validación de `/execute`.

**Verificación.**

- **Tests**:
  - Back-end: **653** en verde (antes 607). Nuevos: servicios Start/Complete/FailStale, ticket y timeline, cabeceras, listeners, dispatchers, watchdog, heartbeat SSE y manejador de errores. Se borró `RunAlgorithmExecutionJobServiceTests`.
  - Algorithm: **78**.
  - Front: **158**, y `npm run build` correcto.
  - Newman (stack api-test, runner Docker): 27 peticiones y 44 aserciones, 0 fallos.
- **Pila real con RabbitMQ** (`npm start`):
  - Topología declarada sin `PRECONDITION_FAILED`: 2 consumidores en `algorithm.requests` y 1 en `algorithm.results`.
  - Una ejecución de 10 contenedores, vista por SSE: `QUEUED` 0,31 s → `RUNNING` 0,39 s → `COMPLETED` 0,60 s desde el POST. Siguientes ejecuciones, ya en caliente: 0,05–0,2 s en `RUNNING`.
- **Resiliencia**:
  - **Reinicio del back-end**: 3 ejecuciones aceptadas con los workers parados siguen `QUEUED` tras el reinicio (3 mensajes en `algorithm.requests`).
  - **Back-end caído con los workers activos**: los resultados esperan en `algorithm.results` (6 mensajes); al volver, las 3 pasan a `COMPLETED` y las colas quedan a 0.
  - **Broker caído**: el POST responde **503** en 5,0 s y el plan queda `FAILED` con el motivo. Al volver el broker, el back-end y los workers se reconectan solos y la siguiente ejecución termina en `COMPLETED`.
  - **Worker muerto a mitad**: worker congelado con la petición (0 listos / 1 sin ack) → `docker kill` → la petición vuelve a la cola (1 / 0) → el otro worker la resuelve: `COMPLETED`.
- **SSE por nginx**: `connected` y `:keep-alive` cada 20 s.
- **Pila con el runner Docker** (`npm run start:docker-runner`):
  - Solo mongo, back-end y front, con el socket montado.
  - 5 ejecuciones en `COMPLETED`, cada una con 0,65–0,73 s en `RUNNING` (contenedor + JVM).
  - Tras un `docker kill` del back-end, las 3 ejecuciones en curso pasan a `FAILED` al arrancar («The back-end restarted…»), en vez de quedarse en `RUNNING`.
- **Limpieza**: todos los planes de prueba se borraron. La pila quedó parada, como estaba antes.

**Incidencias.**

- El primer `npm start` falló al desempaquetar la imagen del back-end (`parent snapshot … does not exist`). Es un fallo del almacén de imágenes de Docker Desktop, no del código; se resolvió reintentando con `--skip-front-build`.
- `loadtest/__pycache__/run.cpython-311.pyc` está versionado en git. Se devolvió a su estado original, pero debería ignorarse.

**Pendiente.**

- **Prueba de carga comparativa**. No se lanzó porque la RAM estaba al 85,2 %, por encima del límite por defecto (85 %). Comandos: `npm start` → `python loadtest/run.py --label rabbitmq`; `npm run start:docker-runner` → `python loadtest/run.py --label docker`.
- Comprobar en Tempo la forma de las trazas con RabbitMQ (`npm run start:observability`).
- Ejecutar Sheriff sobre el código nuevo.

## 10 · 2026-12-29 · Un solo worker por defecto

**Petición.** Primero, una explicación tipo tutorial de cómo funcionan las colas de la entrada 9. Se dio solo en el chat y no se guardó como documento. Después: «solo quiero 1 worker por ahora».

**Qué se hizo.**

- `docker-compose.yml`: `replicas: ${ALGORITHM_WORKERS:-1}` (antes 2), y comentario actualizado.
- `scripts/start.mjs`: `DEFAULT_WORKERS = '1'`, que es el número que muestra el resumen de arranque.
- `.env.example`: `# ALGORITHM_WORKERS=1`.
- Documentación: `CLAUDE.md`, `README.md` (diagrama de la pila) y `observability/README.md` (tabla de runners).
- El `.env` local no define `ALGORITHM_WORKERS`, así que se usa el nuevo valor por defecto.
- Pila en marcha: `docker compose --profile full up -d --no-deps --no-build --scale algorithm-worker=1 algorithm-worker`. Se eliminó `sensor-app-algorithm-worker-2` sin tocar el resto de servicios.

**Por qué.** Lo decidió el usuario, en principio de forma temporal. Ahorra los 512 MiB del segundo worker, lo que ayuda con la RAM (entradas 5, 8 y 9). Se mantiene configurable: `ALGORITHM_WORKERS=2` en `.env` vuelve a la configuración anterior sin tocar código.

**Consecuencias.**

- Las ejecuciones se resuelven **de una en una**. Si se lanzan varias, las demás esperan en `algorithm.requests` en estado `QUEUED`, que es justo lo que la cola permite.
- Si el worker muere a mitad de una ejecución, la petición sigue sin perderse (no hubo ack y vuelve a la cola). Pero no hay otro worker que la recoja: se resuelve cuando Docker reinicia el worker (`restart: unless-stopped`) o cuando se vuelve a arrancar. La prueba «worker muerto → el otro la resuelve» de la entrada 9 se hizo con 2 workers.
- La prueba de carga pendiente medirá RabbitMQ con 1 worker, salvo que se indique `ALGORITHM_WORKERS=2`. Conviene anotar el número de workers junto a los resultados.

**Verificación.**

- `docker compose --profile full config` → `replicas: 1`.
- `docker ps` → solo `sensor-app-algorithm-worker-1`.
- `rabbitmqctl list_queues` → `algorithm.requests` con **1** consumidor (antes 2) y las colas vacías.

**Pendiente.** Nada nuevo.

---

## 11 · 2026-12-29 · Prioridad 1: el worker como microservicio

**Petición.** Tras preguntar si el módulo `algorithm/` ya es un microservicio y qué le falta para serlo «de forma profesional», se pidió implementar la **prioridad 1** completa de la hoja de ruta:

1. Contrato formal y versionado.
2. Healthcheck del worker.
3. Observabilidad propia.
4. Timeout dentro del worker.

**Qué se hizo.**

1. **Contrato (`contract/`, nuevo en la raíz).**
   - `asyncapi.yaml` (AsyncAPI 3.0, `info.version: 1.0.0`) describe:
     - los exchanges, routing keys y colas, con sus argumentos en `x-routewaste-queue`;
     - los 4 tipos de mensaje (`request`, `started`, `completed`, `failed`);
     - las cabeceras `routewaste-*`.
   - `schemas/algorithm-request.schema.json` y `schemas/algorithm-solution.schema.json` (JSON Schema 2020-12).
   - `examples/` contiene un ejemplo de cada cuerpo, generado por los propios tests.
   - `README.md` explica las reglas de versionado y cómo regenerar los ejemplos.
   - **Versión en cada mensaje**: la cabecera `routewaste-contract-version` vale `1`, el major de `info.version`.
     - El dispatcher del back-end la pone.
     - El worker rechaza las peticiones de otra versión o sin ella: publica `algorithm.failed` con el motivo y no calcula.
     - El listener de resultados del back-end falla el plan si el resultado llega con otra versión.
   - **Tests de contrato** en los dos módulos:
     - Back-end: `MessagingContractTests` (topología, tipos, cabeceras) y `AlgorithmPayloadContractTests`. Este último valida que el serializador real cumple el esquema y que el back-end sabe persistir el ejemplo de solución.
     - Algorithm: `MessagingContractTest`. Comprueba la topología, valida el ejemplo de petición y los `payload-*.json` contra el esquema, y valida que la solución calculada a partir del ejemplo cumple el esquema de solución.
     - Forman una cadena productor → consumidor: back-end → ejemplo de petición → algoritmo → ejemplo de solución → back-end.
     - Regenerar: `-Droutewaste.contract.regenerate=true`, primero en el back-end y luego en algorithm.
   - CI: los workflows de back-end y algorithm se disparan también con cambios en `contract/**`.

2. **Healthcheck.**
   - `WorkerHealthServer` (HTTP del JDK, sin dependencias) en `ALGORITHM_WORKER_HEALTH_PORT` (8090; 0 lo desactiva):
     - `/health/live`: el proceso responde.
     - `/health/ready`: conexión a RabbitMQ abierta, consumidor activo y cálculo no colgado. Responde 200 o 503 con un JSON de los checks.
   - `docker-compose.yml`: healthcheck `wget` a `/health/ready` (cada 30 s, `start_period` 60 s) y `EXPOSE 8090` en `algorithm/Dockerfile`.

3. **Observabilidad del worker.**
   - Logs con Logback a stderr (stdout sigue reservado al JSON del CLI):
     - en texto por defecto, o en JSON con `ALGORITHM_WORKER_LOG_FORMAT=json`, que Compose pone;
     - con `planId` y `worker` en el MDC.
     - `logback.xml` incluye solo `logback-text.xml` o `logback-json.xml`, para que no salga el aviso «Appender [text] not referenced».
   - `WorkerTelemetry` (API de OpenTelemetry, no-op sin agente) produce:
     - el span `algorithm.solve`;
     - el contador `routewaste.worker.executions` (resultado `completed` / `failed` / `timed_out` / `rejected`);
     - el histograma `routewaste.worker.solve.duration`.
   - El agente Java de OpenTelemetry (2.34.0) está ahora también en la imagen del algoritmo. Es opt-in igual que en el back-end (`JAVA_TOOL_OPTIONS=${OTEL_JAVA_AGENT_OPTIONS:-}`, `OTEL_SERVICE_NAME=routewaste-algorithm-worker`).
   - Dashboard: fila «Worker del algoritmo (RabbitMQ)» con 4 paneles: peticiones por resultado, cálculo medio, heap de los workers y logs.

4. **Timeout.**
   - `TimeLimitedSolver` ejecuta el cálculo en un hilo aparte y lo corta a los `ALGORITHM_WORKER_SOLVE_TIMEOUT_SECONDS` (600). El resultado es `algorithm.failed` con el motivo y el contador `timed_out`.
   - Si el hilo no se detiene tras 5 s de gracia:
     - el worker deja de consumir;
     - hace ack del mensaje (ya respondido);
     - sale con código 3 para que Docker lo reinicie (`restart: unless-stopped`).
   - Antes, solo el watchdog del back-end (15 min) cortaba una ejecución colgada, y el worker seguía ocupado.

- Documentación actualizada: `CLAUDE.md`, `README.md`, `observability/README.md` (sección «Worker Telemetry», forma de la traza con los spans del worker, paneles, tests, ficheros) y `.env.example`.

**Por qué.**

- Con dos módulos que se hablan por mensajes, el contrato solo existía como constantes duplicadas. Ahora hay una fuente de verdad legible (AsyncAPI) que los tests de ambos lados comparan con el código.
- La versión en cabecera permite detectar un despliegue desfasado en lugar de producir datos corruptos.
- El healthcheck hace que Docker y Compose sepan si el worker sirve de verdad, no solo si el proceso existe.
- La telemetría separa el tiempo de cálculo en el worker del tiempo total que mide el back-end.
- El timeout impide que un problema patológico deje la cola bloqueada (desde la entrada 10 hay un solo worker).
- **Descartado**:
  - Validar los cuerpos contra el esquema en producción: costaría tiempo en cada mensaje y los tests ya cubren el contrato.
  - Spring Boot en el worker: el JDK cubre el servidor de salud sin añadir ~20 MB.

**Incidencias encontradas y corregidas.**

- **Tests colgados más de 10 min**: `Thread.join(0)` espera indefinidamente, y el periodo de gracia 0 de un test lo provocaba. Ahora `TimeLimitedSolver` no hace `join` si la gracia es ≤ 0. Se localizó con `jstack`.
- **El back-end se reiniciaba en bucle en Docker** (`NoClassDefFoundError: YAMLFactory`, desde springdoc). Causa: declarar `jackson-dataformat-yaml` con `scope test` en `back-end/pom.xml` lo sacaba del jar, aunque springdoc lo necesita en runtime. Los tests pasaban. Se quitó la declaración (ya llega por springdoc), y queda un comentario en el pom que lo advierte.
- **El esquema detectó una rareza real del contrato**: `maxBudget` lleva la moneda como código (`"EUR"`), pero los costes de las entidades la llevan como objeto (`{"code":"EUR"}`). El algoritmo solo lee el importe. El esquema admite las dos formas y `contract/README.md` lo documenta.
- `README.md` aún decía «dos workers» en dos sitios (resto de la entrada 10); corregido.

**Resultado.**

- Tests: algorithm **108** (antes 78), back-end **667** (antes 653); 0 fallos.
- Ejecución real por la API con las imágenes nuevas (1 instalación, 2 vehículos, 10 contenedores, 3 días):
  - `202 QUEUED` → `COMPLETED` en < 2 s;
  - petición de 4.923 bytes y solución de 33.274 bytes;
  - el plan de prueba se borró después.
- Logs JSON del worker con MDC, por ejemplo: `"mdc": {"worker":"2831630539e2","planId":"654b6f5a-…"}`.
- `/health/ready`: `{"checks":{"rabbitmqConnection":"UP","requestConsumer":"UP","solver":"UP"},"busy":false,"worker":"…","status":"UP"}`.
- Rechazo por versión: una petición publicada a mano con `routewaste-contract-version: 2` dio `Algorithm request rejected: … unsupported contract version 2 (this worker supports version 1)`. El back-end recibió el `failed` (descartado porque el plan era inventado).
- CLI (runner Docker): `docker run -i sensor-app_algorithm:latest < payload-test.json` deja en stdout solo el JSON (`SUBOPTIMAL`, 2 planes diarios).

**Verificación.**

- `mvn test` en los dos módulos.
- `docker compose build algorithm back-end` y la pila `full` sana (back-end, worker, front, RabbitMQ y Mongo `healthy`); `/v3/api-docs` HTTP 200 tras el arreglo del pom.
- Las pruebas reales de arriba.
- **No verificado**:
  - el timeout en Docker (solo con tests unitarios);
  - las trazas y métricas del worker en Grafana: RAM del host al 85,6 %, no se levantó `otel-lgtm`. Los nombres Prometheus de los paneles nuevos están supuestos;
  - Newman;
  - Sheriff;
  - `asyncapi validate` (CLI no instalada).

**Pendiente.** Ver la tabla: trazas y métricas del worker, Sheriff, validar el AsyncAPI con su CLI. Fuera del alcance de esta entrada: una ruta inexistente (p. ej. `GET /api/v1/facilities` sin la barra final) responde **500** en lugar de 404, porque `GlobalExceptionHandler` trata `NoResourceFoundException` como error genérico.

## 12 · 2026-12-29 · Predicción de demanda diaria con Voronoi (microservicio Python)

**Petición.** Crear un microservicio en **Python**, comunicado por **RabbitMQ** como el worker del algoritmo, que calcule la **demanda diaria de cada contenedor** a partir de un mapa de calor de población de Tenerife.

- Cada habitante tira la basura en el contenedor más cercano dentro de un radio. Eso es un **Voronoi discreto recortado por el radio**: la rejilla se asigna con un `cKDTree` de SciPy.
- Hay que dejar los **polígonos** para pintarlos en el mapa.
- Los contenedores que están en el mismo punto se **agrupan**, y la demanda se reparte **por capacidad**.
- En el stepper, una opción «predecir demanda diaria dado un mapa de calor» actualiza la demanda antes de ejecutar el algoritmo.
- En el front, una **pestaña** del plan muestra el reparto de Voronoi sobre la rejilla, con el mapa de calor de fondo.
- Había que decidir quién llama al servicio (el monolito o el algoritmo) y elegir entre el GeoJSON y el CSV adjuntos. El usuario pidió **no leerlos** para no gastar tokens: solo se sacaron estadísticas agregadas con un script.

**Qué se hizo.**

1. **Decisión: llama el back-end, no el algoritmo.** El dueño de los contenedores y de su demanda es el back-end. La predicción cambia datos maestros: actualiza `dailyDemandLitersPerDay`, invalida otros planes e indica qué cambió. Además, así el worker del algoritmo no tiene que conocer otro servicio ni esperar respuestas dentro de su cálculo. El flujo queda encadenado por eventos, sin bloquear ningún hilo:
   - `POST /algorithms/execute` con `demandPrediction` deja el plan en `QUEUED`, guarda el payload del algoritmo en `pendingalgorithmexecutions` (Mongo, TTL 1 día) y publica `demand.request` en `demand.requests`.
   - El worker Python responde `demand.completed` (o `demand.failed`) en `demand.results`.
   - `CompleteDemandPredictionService` hace cinco cosas:
     - actualiza la demanda de los contenedores cubiertos; los que caen fuera de cobertura conservan la suya;
     - marca `OBSOLETE` otros planes VALID que los usan;
     - guarda la `DemandPrediction` (`demandpredictions`);
     - parchea el payload pendiente;
     - publica `algorithm.request` con el **mismo ticket**.
   - Es idempotente: si el plan se borró o ya no está `QUEUED`, descarta.
   - Los fallos (`demand.failed`, cola de dead letters, resultado ilegible, versión de contrato distinta) hacen fallar el plan con su motivo.
   - Con el runner `docker` (y en el stack `api-test`), `UnavailableDemandPredictionDispatcher` responde **503**.
2. **Dataset: GeoJSON**, no CSV. Trae la geometría real de cada celda, que el mapa dibuja, y su tamaño, que sirve para subdividirla. El CSV solo trae centros. Datos: rejilla de 250 m, 5.457 celdas pobladas, 964.323 habitantes. Se copió a `demand/data/`.
3. **Microservicio `demand/`** (Python 3.12; numpy 2.6, SciPy 1.18, Shapely 2.2, pika 1.5; venv en `demand/.venv` con todas las dependencias instaladas):
   - Cálculo por tipo de residuo:
     - los contenedores a menos de 5 m forman un *site* (union-find);
     - `cKDTree.query` con `distance_upper_bound = radio` asigna cada celda, o cada una de sus `n×n` submuestras (opción `cellSubdivisions`), al site más cercano;
     - demanda = habitantes × L/hab/día, repartida por capacidad.
   - Regiones exactas con `shapely.voronoi_polygons` ∩ disco del radio, solo para pintar.
   - Cobertura = envolvente convexa de las celdas pobladas + 1 km. Lo que cae fuera sale como `outOfCoverage` y el back-end no lo toca.
   - Tasas por defecto (L/hab/día), orientativas y configurables en el paso 3: resto 4,0; envases 1,6; papel 0,9; orgánico 0,5; vidrio 0,2.
   - Worker con pika: prefetch 1, ack manual, salud en `:8091/health/live|ready`, logs JSON con `planId`. También hay una CLI (JSON de entrada → JSON de salida).
   - Imagen Docker `sensor-app_demand:latest` (482 MB) y servicio `demand-worker` en Compose (`DEMAND_WORKERS`, `DEMAND_WORKER_MEMORY`); `npm start` lo levanta.
4. **Contrato** `contract/demand-asyncapi.yaml` y JSON Schemas de petición y resultado, con ejemplos generados por los propios tests. El back-end genera la petición y el worker Python genera el resultado.
   - Topología: exchange `routewaste.demand` y DLX; colas quorum `demand.requests` (límite de entregas 3) y `demand.results` (5), cada una con su `*.dead-letter`.
   - Tests de contrato en los dos lados: `DemandMessagingContractTests`, `DemandPayloadContractTests` y `tests/test_contract.py`.
5. **Back-end** (hexagonal):
   - Dominio: VOs `DemandPredictionParameters` y `ContainerDemandUpdate`, entidad `DemandPrediction`.
   - Puertos: `DemandPredictionDispatcher`, `DemandPredictionRepository`, `PendingAlgorithmExecutionRepository`.
   - Adaptadores: RabbitMQ, Mongo y memoria.
   - `GET /infrastructure-plans/{id}/demand-prediction` (404 si el plan no tuvo predicción).
   - Borrar un plan borra también su predicción y su payload pendiente.
   - Observabilidad: nuevo hito `demandRequestedAt` (cabecera `routewaste-demand-requested-at`) y nueva fase **`predict-demand`**.
6. **Front-end**:
   - Paso 3 del stepper: casilla de predicción, radio (300 m por defecto), subdivisiones y tasas por tipo. Se incluye también en la repetición de un plan («Editar»).
   - Pestañas *Planes diarios* / *Predicción de demanda* en el detalle del plan. La segunda solo aparece si el plan tiene predicción.
   - `DemandPredictionMap.vue` (Leaflet en canvas):
     - mapa de calor de población, con 7 clases por cuantiles de una rampa secuencial azul;
     - opacidad de cada celda proporcional a la fracción cubierta por los contenedores del tipo elegido;
     - regiones de Voronoi con contorno neutro;
     - contenedores como marcadores; los huecos están fuera de cobertura;
     - al seleccionar un site, se resaltan en naranja su región y el círculo del radio;
     - tooltips, leyenda y cifras clave;
     - tabla *anterior → prevista* por contenedor (clic = seleccionar), con estado actualizada / sin cambios / fuera de cobertura.
   - Textos en `es` y `en`, y los 503 nuevos traducidos.
7. Documentación: `demand/README.md` (nuevo), `contract/README.md`, `README.md`, `CLAUDE.md`, `observability/README.md` (fase `predict-demand`), `.env.example`, `.gitignore` (venv, `__pycache__/`, `.pytest_cache/`) y workflow `.github/workflows/demand_publish-docker-image.yml` (pytest + imagen).

**Por qué.**

- Voronoi discreto en lugar de polígonos exactos para el cálculo: con la rejilla, la asignación es un `cKDTree` (rápido y exacto a nivel de celda), y las subdivisiones afinan las celdas que corta una frontera. Los polígonos exactos solo se usan para dibujar.
- Los sites evitan que, de dos contenedores en el mismo punto, uno se lleve toda la población. El reparto por capacidad es lo que se pidió.
- El payload pendiente se guarda en Mongo y no en memoria: así la cadena sobrevive a un reinicio del back-end mientras la petición espera en la cola, igual que la del algoritmo.
- **Descartado**: que el algoritmo llame al servicio, porque mezclaría responsabilidades y obligaría al worker a esperar respuestas. También el CSV, porque no tiene geometría.

**Resultado.**

- Tests: back-end **705** (antes 667); demanda (Python) **51**; front-end **178** en 49 ficheros (20 nuevos: ajustes, helpers del mapa, mapper contra el ejemplo del contrato, traducciones). 0 fallos. `npm run build` (vue-tsc + vite) correcto.
- Ejemplo del contrato: 4 contenedores en La Laguna, radio 300 m, 2×2. Salen 8.738,65 L/día y 47 celdas; la pareja en el mismo punto se reparte 603,49 / 1.810,46 L/día (25 % / 75 % por capacidad).
- **Prueba real en Docker** (`npm start`). Se usaron 6 contenedores sintéticos `E2E-DEMAND-*` con las instalaciones y vehículos reales: radio 300 m, 2×2, 3 días.
  - `202 QUEUED` → `COMPLETED` en **1,53 s** desde el POST. El worker de demanda calculó en **25 ms** (respuesta de 84.848 bytes, 350 celdas).
  - Se actualizaron 5 de 6 contenedores:

    | Contenedor | Antes (L/día) | Prevista (L/día) |
    |---|---|---|
    | Orgánico pequeño, 800 L (mismo punto) | 100 | 541,16 |
    | Orgánico grande, 2.400 L (mismo punto) | 100 | 1.623,47 |
    | Orgánico este | 100 | 340,0 |
    | Envases | 100 | 5.447,2 |
    | Resto, Santa Cruz centro | 100 | 15.298,0 |
    | Gran Canaria | 100 | 100 (fuera de cobertura, sin cambios) |

  - El algoritmo usó la demanda nueva: el contenedor de Santa Cruz aparece con `dailyDemandLitersPerDay: 15298` y `OVERFLOWED` el día 1.
  - La pestaña se revisó con capturas de Playwright: mapa, selección, cambio de tipo y tabla, sin errores en consola.
  - Después se borraron el plan y los contenedores de prueba. La BD quedó como estaba (25 contenedores, 11 vehículos, 3 instalaciones, 6 planes) y las colecciones `demandpredictions` y `pendingalgorithmexecutions` quedaron vacías. La pila se paró al terminar.

**Verificación.**

- `mvn -o test` (back-end).
- `pytest` (demand) con regeneración del ejemplo.
- `npx vitest run` y `npm run build` (front-end).
- La prueba real de arriba.
- **No verificado**:
  - el camino 503 con el runner `docker` en Docker (solo con tests unitarios);
  - la fase `predict-demand` en Grafana (no se levantó `otel-lgtm`);
  - Sheriff;
  - `asyncapi validate`;
  - el consumo de memoria del worker de demanda.

**Observaciones del modelo.**

- Con 300 m y un solo contenedor de resto en el centro de Santa Cruz, toda la población del radio (3.825 habitantes) va a ese contenedor: 15.298 L/día para 3.200 L de capacidad. El modelo es correcto, pero supone que nadie camina más allá del radio y que no hay otros contenedores. Con datos reales completos (todos los contenedores de la zona) el reparto es más fino.
- Las tasas son orientativas y conviene calibrarlas.

**Pendiente.**

- La invalidación de planes se hace contenedor a contenedor (varias consultas a Mongo por contenedor cambiado). Con cientos de contenedores convendría hacerla en lote.
- El worker de demanda no tiene trazas ni métricas OpenTelemetry. Su tiempo solo se ve dentro de `predict-demand`.
- Lo no verificado de arriba.
- `git rm --cached` de `loadtest/__pycache__` (ya ignorado).
- Commit.

---

## 13 · 2026-12-29 · Predicción solo para la ejecución, sin tipos; búsqueda por nombre; 50 contenedores Test1

**Petición.**

1. La demanda prevista **no debe actualizar** la demanda diaria de los contenedores: solo sirve para esa ejecución, en el payload que se envía al algoritmo.
2. La predicción **no se separa por tipos**: todos los contenedores se tratan igual («por ahora»), como si no se reciclara.
3. En la visualización, lo mismo: se ven **todos** los contenedores y, si se quiere, se filtra.
4. En el stepper, la búsqueda de instalaciones (paso 1) y de contenedores (paso 2) debe ser **por nombre**, no por ubicación.
5. Un JSON con **50 contenedores repartidos por Santa Cruz** según el mapa de población, con posiciones realistas y nombres que empiecen por `Test1-` para filtrarlos en el stepper.

**Qué se hizo.**

1. **Solo para la ejecución (back-end).** `CompleteDemandPredictionService` ya no depende de `ContainerRepository` ni de `InvalidateInfrastructurePlansOnEntityEditUseCase` (constructor de 9 a 7 argumentos en `ServiceConfiguration`). La demanda «anterior» de cada contenedor se lee del **payload pendiente** con el nuevo `AlgorithmExecutionPayloadSerializer.containerDemands` (implementado en `JacksonAlgorithmExecutionPayloadSerializer`); un contenedor previsto que no esté en el payload se omite con un aviso. La demanda prevista se pone en el payload de todos los contenedores cubiertos (`ContainerDemandUpdate.isApplied()` = no `outOfCoverage`) y se despacha el algoritmo. Nombres de la respuesta REST: `updatedContainers` → `appliedContainers` (`DemandPrediction.countAppliedContainers()`), `containerUpdates[].updated` → `applied`.
2. **Sin tipos (worker Python).** `voronoi_demand.py` agrupa en *sites* los contenedores del mismo punto sea cual sea su tipo y hace **una sola** consulta `cKDTree` y un solo Voronoi. La tasa pasa a ser un número: `litersPerInhabitantPerDay`, por defecto **7,2 L/hab/día** = suma de las fracciones anteriores (4,0 + 1,6 + 0,9 + 0,5 + 0,2), es decir, residuo mezclado. `wasteType` es opcional e informativo (viaja para filtrar). El resumen gana `coveredPopulation` y desaparecen `wasteTypes` y `sites[].wasteType`.
3. **Contrato.** `demand-request.schema.json` (tasa numérica 0–1000, `wasteType` opcional), `demand-result.schema.json` (sin totales por tipo, con `coveredPopulation`) y descripciones de `demand-asyncapi.yaml`. Se cambió **en el sitio, sin subir a la versión 2**, porque la versión 1 de la predicción nunca se publicó ni se hizo commit (entrada 12). Ejemplos regenerados (back-end primero y luego Python): 6,5 L/hab/día, 36.424,38 L/día y 5.603,75 habitantes cubiertos; el contenedor de envases compite ahora con los orgánicos.
4. **Front-end.**
   - Paso 3: un único campo de tasa (con unidad traducida, error y pista con el valor por defecto); el resumen la incluye. `parseDemandPredictionSettings` acepta peticiones guardadas con tasas por tipo y usa el valor por defecto.
   - Pestaña *Predicción de demanda* (`DemandPredictionMap.vue`): sin selector de tipo. Se ven todos los contenedores, regiones y celdas, con filtros opcionales en una fila: **nombre** (sin mayúsculas ni tildes), **tipos de residuo** y **estado** (prevista aplicada, sin cambios, fuera de cobertura), más «Quitar filtros». Los filtros afectan a marcadores y tabla. Las regiones de sites sin contenedores visibles quedan tenues (con su entrada en la leyenda) para no perder el reparto. El mapa se ajusta a lo filtrado. Las fichas muestran los contenedores con demanda prevista, la población cubierta, la demanda de la ejecución y los parámetros. La tabla gana la columna *Tipo* y una línea «Mostrando X de Y · L/día en la ejecución». Una nota explica que los contenedores no se modifican.
   - El mapa usa `zoomSnap: 0.25`. Con zoom entero, 50 contenedores en unos 8,4 km se quedaban en zoom 12 (unos 46 km de ancho, media isla), porque el zoom 13 solo cubre unos 7,9 km en ese alto.
   - i18n es/en actualizado (claves nuevas `filters.*`, `status.applied`, `table.shown|wasteType|empty`, `rate*`, `note`, `executionDemand`; borradas las de tipo).
5. **Búsqueda por nombre en el stepper.** `use-algorithm-execution.ts` pasa `name` a `getFacilities` y `getContainers` en lugar de la dirección; `Step1Content.vue` y `Step2Content.vue` usan «Buscar por nombre» con lupa (`data-testid` `step1-facility-name-filter` y `step2-container-name-filter`). El back-end ya admitía `name`.
6. **`bulk-import-examples/containers-test1-santa-cruz.json`.**
   - Lo genera un script que lee la rejilla sin volcarla: solo se imprimieron agregados.
   - Las posiciones salen de las celdas pobladas, con probabilidad proporcional a la población, dentro de un contorno **conservador** de Santa Cruz que deja fuera La Laguna y El Rosario (Radazul/Tabaiba). Ese contorno tiene 251 celdas pobladas y 177.712 habitantes; Anaga queda fuera.
   - Cada posición se desplaza al azar hasta 80 m dentro de la celda, con al menos 280 m entre sitios (mínimo real: 286 m) y semilla fija.
   - Resultado: 38 sitios, 34 contenedores sueltos y 4 ecopuntos de 4 (resto, envases, papel, vidrio) a 1,5 m entre sí, con `serviceZone` `DISTRICT`. En total 50 contenedores: 20 de resto, 10 de envases, 7 de papel, 7 de vidrio y 6 orgánicos.
   - Nombres `Test1-NN <barrio> (<tipo>)`, numerados de norte a sur. El barrio es el centro aproximado más cercano y solo es una etiqueta.
   - Capacidades típicas: 1.100, 2.400 o 3.200 L; 2.500 o 3.000 L el vidrio. La demanda actual es una fracción de la capacidad según el tipo.
   - Las posiciones caen dentro de celdas habitadas, pero no están ajustadas a calles.
7. **Documentación.** `CLAUDE.md`, `README.md`, `demand/README.md`, `contract/README.md` y `observability/README.md` (la fase `predict-demand` ya no actualiza contenedores). Se corrigió además el comando del CLI de demanda: el paquete no está instalado en el venv y hace falta `PYTHONPATH=src` (pytest lo añade por su configuración, pero `python -m routewaste_demand.cli` fallaba).

**Por qué.**

- Que la predicción solo viva en la ejecución evita cambiar datos maestros con una estimación y deja de invalidar otros planes. Así, la entrada pendiente de «invalidación por lotes» deja de tener sentido.
- La demanda anterior se toma del payload, no de Mongo, porque es la que la ejecución habría usado. No hace falta otra lectura y no depende de ediciones posteriores.
- Una sola tasa refleja «no se recicla». Separar tipos queda para cuando se modele el reciclaje.

**Resultado.**

- CLI con los 50 contenedores `Test1-`, radio 300 m, 2×2 y 7,2 L/hab/día:
  - 38 sitios, 0 fuera de cobertura y 492 celdas dibujadas;
  - 121.910 habitantes cubiertos y 877.752,6 L/día en total;
  - por contenedor, una mediana de 14.816 L/día (mínimo 1.710 y máximo 47.754).
- Esto es muy superior a su capacidad (1.100–3.200 L): 50 contenedores para unos 122.000 habitantes son unos 2.400 habitantes por contenedor. El algoritmo los verá desbordados cada día. Para pruebas con demandas cercanas a la capacidad conviene un radio menor o una tasa menor; con datos reales, muchos más contenedores.
- Capturas con Playwright de la pestaña nueva, en un Vite propio (puerto 5199):
  - la API real se usó solo para lecturas; la respuesta de `demand-prediction` era simulada con la salida del CLI;
  - todos visibles (50 de 50), filtro «ofra» (4 de 50, 85.743 L/día), vidrio (7 de 50, 106.041,2 L/día) y selección resaltada en naranja con el radio;
  - sin errores en consola;
  - en el paso 1, escribir «planta» lanza `GET /facilities/?page=0&size=10&name=planta`.

**Verificación.**

- Back-end: `mvn -o clean test-compile` y `mvn -o test`, con 705 tests y 0 fallos. Se reescribieron `DemandPredictionParametersTests` y `CompleteDemandPredictionServiceTests`; este último comprueba que la demanda anterior sale del payload, que solo cambia el payload, que se omiten los contenedores que no están en la petición y la idempotencia. También se actualizaron `AlgorithmExecutionRequestBodyDemandTests`, `DemandPayloadContractTests`, `ContainerDemandUpdateTests` y `DemandPredictionTests`.
- Demand: 53 tests pasan (51 antes), con nuevos tests de tipos que compiten juntos, tasa por defecto y tasa sobrescrita.
- Front-end: `npx vitest run` pasa 49 ficheros y 184 tests, y `npm run build` termina bien.
- **No verificado en Docker.** La pila completa estaba en marcha, arrancada por el usuario con el código anterior, y no se reconstruyó ni se reinició. Por eso no se ha probado de punta a punta que los contenedores conserven su demanda en Mongo; queda cubierto por los tests unitarios.

**Pendiente.**

- Desplegar estos cambios en la pila Docker (`npm start`, que reconstruye back-end, worker de demanda y front) y repetir la prueba real: importar el JSON `Test1-`, ejecutar con predicción, comprobar que la demanda de los contenedores no cambia y que el algoritmo recibe la prevista, y borrar los datos de prueba.
- La búsqueda por nombre usa el texto como expresión regular sin escapar (`ContainerMongoRepository` y `FacilityMongoRepository`). Un nombre con `(` o `[` falla, así que conviene `Pattern.quote`. Es anterior a este cambio.
- Separar la predicción por tipo de residuo cuando se modele el reciclaje.

## 14 · 2026-12-29 · Escenario SIM1: 200 contenedores, 3 instalaciones y 6 camiones

**Petición.** Ficheros JSON para un escenario `SIM1` con unos 200 contenedores repartidos según el mapa de calor de población, 3 instalaciones y los vehículos necesarios. Al ejecutar el plan debe verse una ejecución realista: el camión recorre los contenedores por rutas lógicas y la ciudad funciona como debería. Se recoge la mayoría, pero algunos quedan desbordados o muy llenos para que se vean los colores. Todas las entidades empiezan por `SIM1` para poder filtrarlas.

**Qué se hizo.**

1. **`bulk-import-examples/sim1/`** con `sim1-facilities.json` (3), `sim1-vehicles.json` (6), `sim1-containers.json` (200) y un `README.md` con el orden de importación, el reparto de vehículos del paso 1, los parámetros del paso 3 y el resultado esperado.
2. Los generó un script de un solo uso, que no está en el repositorio. Lee la rejilla de población sin volcarla y calibra los datos ejecutando el jar real del algoritmo (`algorithm-1.0-SNAPSHOT-jar-with-dependencies.jar`, payload por stdin).
   - **Contenedores**: sitios muestreados por población dentro del contorno de Santa Cruz de la entrada 13, a 150 m como mínimo, con 24 parejas en las zonas más densas. Todos de resto (1.100, 2.400 o 3.200 L). La demanda va del 28 % al 85 % de la capacidad según la población, con 10 puntos calientes del 105 % al 128 %. En total, 278.850 L/día.
   - **Instalaciones**: Base Norte en El Toscal, Transferencia Centro en El Mayorazgo y Base Sur en Añaza. Al agrupar por cercanía quedan 102, 69 y 29 contenedores.
   - **Flota**: búsqueda exhaustiva de combinaciones de camiones de 26, 20 y 12 m³, hasta 6 por base. Cada camión vacía como mucho 2 cargas al día (`MAX_FACILITY_VISITS = 3`, contando la salida). El Norte queda al 93 % de su demanda (144.000 de 154.220 L) y el Centro y el Sur al 105 %.
3. **Parámetros recomendados del paso 3**: 7 días, inicio 06:00, recogida 3 min, traslado 4 min, pesos distancia 0,8 y llenado 0,2, presupuesto 1.000.000 € y sin predicción de demanda.

**Por qué.**

- La dinámica del algoritmo es determinista. Si la flota de un grupo puede con su demanda, se recoge todo cada día; si no, lo pendiente crece día a día. Con todas las bases al 97 % se recogía todo y no se veían colores al final del día. Con el 90–93 % en todas, el sistema colapsaba (110 de 200 recogidos el día 7). Dejar corto solo el Norte da un deterioro gradual y visible sin colapso.
- **Peso de distancia 0,8.** Con el 0,4 por defecto las rutas zigzaguean: mediana de 370 m entre contenedores, p90 de 1,23 km y 957 km en total. Con 0,8 quedan en 241 m, 693 m y 732 km.
- **Todos de resto.** El algoritmo mete cualquier tipo en el mismo camión (solo cambia la densidad), así que mezclar fracciones daría rutas poco realistas.
- **Sin predicción de demanda.** Con la población real, 200 contenedores tendrían una demanda muy superior a su capacidad (ver la entrada 13).

**Resultado.** Los ficheros se importaron en un back-end de prueba: el jar del back-end en el puerto 8099, base de datos desechable `db-sim1-check`, runner Docker con `algorithm.docker.image=sensor-app_algorithm:latest`. Se ejecutó el plan como lo haría el stepper. El resultado es idéntico al del jar:

- plan `VALID`, 1.907.090 L recogidos y 731,6 km en 7 días;
- coste estimado de 660.000 €, la apertura de las instalaciones;
- 28 de las 42 rutas acaban en un contenedor (ver «Pendiente»).

| Día | Recogidos | Mapa de rutas (fin del día) V/Á/R | Monitorización (antes de recoger) V/Á/R |
|---|---|---|---|
| 1 | 195 | 195 / 5 / 0 | 44 / 146 / 10 |
| 4 | 183 | 184 / 16 / 0 | 43 / 131 / 26 |
| 7 | 173 | 174 / 26 / 0 | 35 / 133 / 32 |

- Cada camión hace de 18 a 41 paradas al día y de 12 a 24 km. La última parada es a las 11:42.
- Los que quedan sin recoger (50–95 %) se concentran en Duggi, Cuatro Torres y Los Llanos, el extremo de las rutas de la Base Norte.
- Un mapa con teselas de OSM (captura con Playwright, solo local) muestra los 200 puntos en tierra y en zonas urbanas.

**Verificación.**

- JSON válido en UTF-8 sin BOM, con nombres únicos que empiezan todos por `SIM1`.
- `POST /{facilities,vehicles,containers}/bulk/import`: 3, 6 y 200 creados, 0 fallos.
- `GET ...?name=SIM1` devuelve exactamente 3, 6 y 200, con las tildes intactas.
- Plan `COMPLETED` en menos de 2 s.
- Después se borró `db-sim1-check` (`dropDatabase` en el Mongo de WSL) y se paró el back-end de prueba. No quedan contenedores Docker sueltos (`docker run --rm`).
- No se tocó la base de datos ni la pila Docker del usuario.
- La pila Docker en marcha ya tiene el código de la entrada 13 (imágenes de las 18:48–18:51 UTC; el front servido incluye `step2-container-name-filter`), así que la búsqueda `SIM1` del stepper funciona en ella.

**Pendiente.**

- Probarlo en la UI. En el paso 2 hay que poner 50 filas y pulsar «Seleccionar todos» en las 4 páginas, porque el botón solo marca la página visible.
- **Rutas que acaban en un contenedor.** En `Algorithm.java`, tras la segunda descarga el camión recoge un contenedor más y la ruta termina allí sin volver a la base (28 de 42 rutas en SIM1). Hay dos formas de corregirlo: cortar la ruta al alcanzar `MAX_FACILITY_VISITS`, o añadir la vuelta final a la instalación. Cualquiera de las dos cambia los números de SIM1, que habría que recalibrar.
- El perfil `memory` del back-end no arranca: falta un `DailyPlanRepository` en memoria y `persistAlgorithmExecutionResultService` lo necesita. Es anterior a este cambio.
- El modelo de tiempos usa un traslado constante por salto, sea cual sea la distancia, y no tiene límite de jornada. Las horas son orientativas.

## 15 · 2026-12-30 · Distancia máxima diaria por camión en lugar de límite de descargas

**Petición.** Que cada camión tenga una distancia máxima diaria, definible en la ejecución y leída por el algoritmo. El camión recoge hasta agotarla y vuelve a la instalación, sin límite de veces que descarga, porque un límite de conducción es más realista. Y decir qué distancia debería usar SIM1 para que funcione de forma realista.

**Qué se hizo.**

1. **Contrato** (`contract/schemas/algorithm-request.schema.json`): campo opcional `maxDailyDistanceKilometers` (número, > 0 y ≤ 1000). Es compatible hacia atrás, así que la versión sigue en 1. Ejemplos regenerados con `-Droutewaste.contract.regenerate=true`.
2. **Algoritmo**:
   - Nuevo VO `MaxDailyDistanceKilometers`, campo nuevo en `DeliveryPlanningProblem` y lectura en `DeliveryPlanningProblemJsonFileSupplier` (ausente o `null` = sin límite).
   - `Algorithm.buildGreedyRoute`: desaparece `MAX_FACILITY_VISITS`. Un contenedor solo es candidato si `recorrido + d(actual, c) + d(c, instalación) ≤ límite`. Al llenarse, el camión vuelve, descarga y sigue. Cuando no cabe ninguno más, vuelve y descarga, así que toda ruta acaba en la instalación.
   - La normalización de distancia y llenado se hace solo entre los candidatos alcanzables.
3. **Back-end**:
   - VO `MaxDailyDistanceKilometers` y campo en `InfrastructurePlan`.
   - Deserializer de la petición y `StartAlgorithmExecutionCommand` (11 componentes).
   - `AlgorithmController` pone 30 km por defecto si la petición no trae el campo.
   - Payload del algoritmo, Mongo (`maxDailyDistanceKilometers`) y respuesta del detalle del plan.
4. **Front-end**:
   - Campo «Distancia máxima diaria por camión» en el paso 3 (`Step3Content.vue`, `utils/max-daily-distance.ts`, 30 km por defecto). Va en el comando, en el JSON de la petición y en el resumen.
   - El detalle del plan muestra el límite (`InfrastructurePlanGeneralInfo.vue`). Textos en `es` y `en`.
5. **Arreglo de la reejecución de planes.** El `executionRequestJson` que guarda el back-end trae los VOs como objetos (`{"value": 7}`, `{"value": "06:00:00", "formatted": "06:00"}`) y los pesos anidados en `greedyWeights`. `applyExecutionRequestFromJson` solo entendía números sueltos, así que al reejecutar se perdían los días, los tiempos, la hora de inicio y los pesos. Ahora `readSnapshotNumber` y `readSnapshotTime` aceptan los dos formatos.
6. **Documentación**: `README.md` (entrada y fase 2 del algoritmo), `CLAUDE.md` y `bulk-import-examples/sim1/README.md` (paso 3 con 19 km, resultados nuevos y por qué 19 km).

**Por qué.**

- La distancia se mide en línea recta (haversine), como el resto del algoritmo, e incluye la vuelta. Por carretera es del orden de 1,3 veces más.
- **30 km por defecto**: holgado para una ciudad. Un límite ausente en el algoritmo significa «sin límite», para que los payloads antiguos sigan funcionando.
- La reejecución se arregló aquí porque el campo nuevo también tenía que leerse del JSON guardado y el fallo afectaba a todos los parámetros.

**Resultado.** Calibración de SIM1 con el jar nuevo (misma flota, pesos 0,8 / 0,2, recogida 3 min, traslado 4 min, inicio 06:00, 7 días):

| Límite | Recogidos al día | Observaciones |
|---|---|---|
| Sin límite | 200 | Norte 1 lo hace todo solo (55,6 km, 6 descargas). Norte 2, Norte 3 y Centro 2 no salen. Última parada a las 20:33. |
| 10 / 12 / 14 km | 117→91 / 131→102 / 146→108 | Colapsa. |
| 16 km | 166→145 | 76 rojos el día 7. |
| 18 km | 190→164 | Empeora poco a poco (rojos 10→42). |
| 18,5 km | 180–189 | Estable. |
| **19 km** | **178–195, estable** | Rojos antes de recoger 10–32, ámbar al acabar 3–20. Todos los camiones trabajan (2–3 descargas, 15,6–19 km; Sur 1 12,6 km). Última parada a las 11:32. |
| 19,5 km | 191–197 | Ámbar 1–8. |
| 20 km | 195–199 | Ámbar 0–3: casi no hay colores. |
| 25 / 30 km | 200 | Algún camión sobra. |

- **Recomendación para SIM1: 19 km** (unos 25 km por carretera). En total son 730 km en 7 días, con una mediana de 234 m entre contenedores (p90 693 m). Ninguna de las 42 rutas acaba en un contenedor (antes, 28).
- Es un orden de magnitud realista. Un [estudio del área metropolitana de Barcelona](https://www.uned.es/universidad/facultades/en/dam/jcr:154b4932-a668-4228-ad31-c8aec91fd562/PFM_Carlos_Salvador_Vazquez.pdf) da rutas diarias de 15 a 37 km. El [manual de la JICA](https://openjicareport.jica.go.jp/pdf/171025_03.pdf) pone como ejemplo 25 km productivos más 12 km muertos.

**Verificación.**

- `algorithm`: 117 tests, 0 fallos (antes 108). El test del límite de 2 descargas se sustituyó por 4 de distancia.
- `back-end`: 712 tests, 0 fallos, 4 omitidos. Incluye el VO, el deserializer, el servicio de inicio, el plan pendiente y el contrato.
- `front-end`: 51 ficheros y 194 tests de Vitest (antes 49 y 184). Hay tests nuevos de `max-daily-distance` y de la reejecución con los dos formatos de JSON. `vue-tsc -b` y `vite build` sin errores.
- Prueba REST con el jar del back-end en el puerto 8099 y el runner Docker:
  - Con 19 km: 202, plan `COMPLETED` y `VALID`, ruta más larga de 19,00 km, 42 de 42 rutas acaban en la instalación.
  - Sin el campo: se aplican 30 km, ruta más larga de 29,98 km, 35 de 35 acaban en la instalación.
  - Con 0 km: 400 en el campo `maxDailyDistanceKilometers`.
- **Incidente en esa prueba.**
  - `--spring.data.mongodb.uri=…/db-sim1-check` no basta: `MongoConfiguration` toma el nombre de `spring.data.mongodb.database`, que vale `db-application`. La entrada 14 sí pasó `--spring.data.mongodb.database=db-sim1-check`.
  - El back-end de prueba escribió en la BD local `db-application` (Mongo de WSL, no el de Docker):
    - 6 instalaciones `SIM1` (dos importaciones);
    - 6 vehículos y 200 contenedores;
    - 2 planes (`10806812-…`, `5b48abfe-…`) con 6 asignaciones, 168 planes diarios y 5.608 estados diarios.
  - No modificó ningún otro plan. Al final de la entrada se borraron exactamente esos documentos (el script comprobaba antes cada recuento y abortaba si alguno no coincidía). `db-application` quedó con 10 planes, 3 instalaciones, 10 vehículos y 25 contenedores.
  - Sin `--algorithm.docker.image`, el runner usa `docker compose` y reconstruyó la imagen `sensor-app_algorithm:latest` (12:30:04 UTC) con el código nuevo.
  - El worker en marcha sigue con la imagen anterior, y el back-end y el front de la pila son del 29-12.

**Pendiente.**

- Desplegar con `npm start`, que reconstruye todas las imágenes con el código nuevo, y probar SIM1 en la UI con 19 km.
- Las distancias son en línea recta. Un factor de rodeo configurable o distancias por carretera (OSRM) harían el límite más fiel.
- No hay límite de jornada (horas): con traslados constantes por salto, las horas siguen siendo orientativas.
- Para back-ends de prueba: derivar el nombre de la BD de la URI cuando no se da `spring.data.mongodb.database`, o pasar siempre las dos propiedades.

## 16 · 2026-12-30 · `npm start` desde otra carpeta: nombre de proyecto de Compose fijo

**Petición.** El usuario lanzó `npm start` desde WSL en `/mnt/wsl/docker-desktop-bind-mounts/Ubuntu/bf382f87…`. Las imágenes se construyeron, pero `docker compose up` falló: «The container name "/mongo" is already in use».

**Qué se hizo.**

1. Diagnóstico:
   - Esa carpeta es un montaje de Docker Desktop del mismo repositorio (`findmnt` → `C:\[/Users/vdort/Desktop/UNIVERSIDAD/TFG/sensor-app]`), así que las imágenes de las 12:52–12:55 UTC llevan el código nuevo (el `dist` tiene `maxDailyDistanceKilometers`).
   - `docker-compose.yml` no tenía `name:`, así que Compose tomó el nombre del proyecto de la carpeta (`bf382f87…`). Ese proyecto creó dos volúmenes vacíos (`bf382f87…_mongodb_volume` y `…_rabbitmq_volume`) y chocó con los `container_name` fijos del proyecto `sensor-app`, que siguió en marcha con las imágenes anteriores.
2. `docker-compose.yml`: `name: sensor-app` al principio. Desde esa carpeta, `docker compose config` ya da `name: sensor-app`, y con el override del runner Docker también.
3. `CLAUDE.md` (sección Docker) lo explica.
4. Despliegue con `npm start -- --no-open` desde el repositorio.

**Por qué.** Fijar el nombre es más robusto que pedir que se lance siempre desde una carpeta llamada `sensor-app`. Además, conserva los volúmenes de siempre (`sensor-app_mongodb_volume`…), porque el proyecto ya se llamaba así.

**Resultado.**

- `npm start -- --no-open` terminó con código 0. Recreó `back-end`, `front-end`, `sensor-app-algorithm-worker-1` y `sensor-app-demand-worker-1` con las imágenes nuevas, ya por nombre y no por un id suelto.
- `mongo` y `rabbitmq` siguieron en marcha con sus volúmenes.
- Comprobación en la pila:
  - el front servido (`index-CVDSrfX1.js`) incluye `maxDailyDistanceKilometers` en `ExecuteAlgorithm`;
  - `POST /api/v1/algorithms/execute` con `maxDailyDistanceKilometers: 0` responde con el error de validación nuevo (sin crear plan).
- La entrada 15 queda desplegada.

**Pendiente.**

- Borrar los dos volúmenes vacíos del proyecto `bf382f87…` (`docker volume rm bf382f87c24c7477cc1ec5cb60031c0667192a022d0248db47b7c0ad16f86e38_mongodb_volume bf382f87c24c7477cc1ec5cb60031c0667192a022d0248db47b7c0ad16f86e38_rabbitmq_volume`).

---

## Pendientes abiertos

| Pendiente | Origen | Cómo cerrarlo |
|-----------|--------|---------------|
| Medir concurrencia 10 y 20 | Entrada 5 | Liberar RAM (cerrar aplicaciones) y lanzar `python loadtest/run.py --concurrency 10,20`. Con el límite de WSL de la entrada 8, quizá haya que subir `memory` a 8 GB. |
| Aplicar el límite de memoria de WSL2 | Entrada 8 | `npm run stop`, `wsl --shutdown` y `npm start`. |
| ~~Persistencia con patrón N+1~~ | Entradas 1 y 5 | ✅ Resuelto en la entrada 7 (5.960 → 9 comandos en `persist-result`). |
| N+1 en `resolve-entities` (≈314 comandos con 300 contenedores) | Entradas 7 y 9 | La mitad ya no existe: desde la entrada 9 las entidades se resuelven una sola vez (antes, en la validación y en el job). Queda usar `findAllById` en `ExecuteAlgorithmService`. |
| Logs INFO por documento en los conversores de Mongo (≈560 KB a Loki por ejecución de 300) | Entrada 7 | Bajar a DEBUG los `logger.info` de `adapter/mongodb/reader` y `adapter/mongodb/writer`. |
| N+1 al leer el detalle de un plan (`InfrastructurePlanReadingConverter` carga cada estado diario y su contenedor por separado) | Entrada 7 | Mismo enfoque con `$in` en los conversores de lectura. |
| ~~Runner RabbitMQ~~ | Petición inicial | ✅ Hecho en la entrada 9. |
| Prueba de carga RabbitMQ vs Docker | Entrada 9 | Con RAM libre (< 85 %): `npm start` → `python loadtest/run.py --label rabbitmq`; `npm run start:docker-runner` → `python loadtest/run.py --label docker`. Comparar con la entrada 7. Desde la entrada 10 hay 1 worker por defecto: anotar el número de workers junto a los resultados (`ALGORITHM_WORKERS=2` para medir con 2). |
| Comprobar las trazas con RabbitMQ en Tempo | Entradas 9 y 11 | `npm run start:observability`, ejecutar y ver si `algorithm.execution` cuelga del `POST` y si aparecen los spans del worker (`algorithm.requests process` → `algorithm.solve`); forma esperada en `observability/README.md`. |
| Verificar los paneles del worker en Grafana | Entrada 11 | Con la observabilidad activa: comprobar que existen `routewaste_worker_executions_total`, `routewaste_worker_solve_duration_seconds_*` y `jvm_memory_used_bytes{service_name="routewaste-algorithm-worker"}`, y ajustar las consultas de los paneles 23–26 si los nombres difieren. |
| Validar `contract/asyncapi.yaml` con la CLI de AsyncAPI | Entrada 11 | `npx @asyncapi/cli validate contract/asyncapi.yaml`. |
| Probar el timeout del worker en Docker | Entrada 11 | `ALGORITHM_WORKER_SOLVE_TIMEOUT_SECONDS=1` en `.env` con un problema grande (p. ej. 300 contenedores de la prueba de carga) y comprobar `FAILED` con el motivo. |
| Ruta inexistente responde 500 | Entrada 11 | Tratar `NoResourceFoundException` como 404 en `GlobalExceptionHandler`. |
| ~~Pool de `@Async` limitado a 8~~ | Entrada 5 | ✅ Entrada 9: `@Async` eliminado. RabbitMQ limita la concurrencia a los workers; el runner Docker tiene su pool (8 hilos, cola de 100). |
| Ejecutar Sheriff sobre el código nuevo | Entrada 1 | `./sheriff.sh` y revisar `sheriff_errors.json`. |
| ~~BOM UTF-8 en `algorithm/payload-test.json`~~ | Entrada 1 | ✅ Entrada 9: `AlgorithmPipeline` quita el BOM (CLI y worker). |
| `loadtest/__pycache__/*.pyc` versionado | Entradas 9 y 12 | `__pycache__/` ya está en `.gitignore` (entrada 12); falta `git rm --cached -r loadtest/__pycache__`. |
| ~~Invalidación de planes por lotes tras predecir la demanda~~ | Entrada 12 | ✅ Ya no aplica: desde la entrada 13 la predicción no modifica contenedores ni invalida planes. |
| Telemetría del worker de demanda | Entrada 12 | Instrumentar `demand/` con OpenTelemetry (span `demand.predict`, contador por resultado) y ver la fase `predict-demand` en Grafana. |
| Probar el 503 de la predicción con el runner Docker | Entrada 12 | `npm run start:docker-runner` y ejecutar con «Predecir la demanda diaria» marcado: debe responder 503 y el plan quedar `FAILED`. |
| Validar `contract/demand-asyncapi.yaml` con la CLI de AsyncAPI | Entrada 12 | `npx @asyncapi/cli validate contract/demand-asyncapi.yaml`. |
| Calibrar la tasa de generación por habitante | Entradas 12 y 13 | Comparar con datos reales de recogida (kg/hab/año y densidad en contenedor) y ajustar `DEFAULT_LITERS_PER_INHABITANT_PER_DAY` (7,2) en `demand/`, back-end y front. |
| Probar la entrada 13 de punta a punta en Docker | Entrada 13 | Ya desplegada: imágenes reconstruidas a las 18:48–18:51 UTC del 29-12, y el front servido incluye la búsqueda por nombre. Falta importar `bulk-import-examples/containers-test1-santa-cruz.json`, ejecutar con predicción y comprobar que la demanda de los contenedores no cambia y que el algoritmo recibe la prevista; borrar los `Test1-`. |
| Búsqueda por nombre como regex sin escapar | Entrada 13 | `Pattern.quote(criteria.getName())` (y la dirección) en `ContainerMongoRepository` y `FacilityMongoRepository`. |
| Predicción por tipo de residuo (reciclaje) | Entrada 13 | Volver a un Voronoi por tipo con tasas por fracción cuando se modele el reciclaje. |
| Probar SIM1 en la UI | Entradas 14 y 15 | Tras `npm start`, importar `bulk-import-examples/sim1/` (instalaciones, vehículos, contenedores), ejecutar con el reparto y los parámetros de su `README.md` (19 km) y comprobar rutas y colores. |
| ~~Rutas que acaban en un contenedor tras la segunda descarga~~ | Entrada 14 | ✅ Entrada 15: sin `MAX_FACILITY_VISITS`; toda ruta acaba en la instalación (0 de 42 en SIM1). |
| ~~Desplegar la distancia máxima diaria~~ | Entrada 15 | ✅ Entrada 16: desplegada con `npm start`. |
| Volúmenes vacíos del proyecto `bf382f87…` | Entrada 16 | `docker volume rm bf382f87c24c7477cc1ec5cb60031c0667192a022d0248db47b7c0ad16f86e38_mongodb_volume bf382f87c24c7477cc1ec5cb60031c0667192a022d0248db47b7c0ad16f86e38_rabbitmq_volume`. |
| ~~Borrar los datos de la prueba REST de `db-application`~~ | Entrada 15 | ✅ Borrados en la misma entrada: 2 planes con sus datos diarios, 6 instalaciones, 6 vehículos y 200 contenedores `SIM1`. |
| Distancias por carretera | Entrada 15 | Factor de rodeo configurable o distancias de OSRM en el algoritmo; ahora son en línea recta. |
| Back-end de prueba escribe en `db-application` si solo se cambia la URI | Entrada 15 | Pasar siempre `--spring.data.mongodb.database=…` (y `--algorithm.docker.image=…` para no reconstruir la imagen), o derivar la BD de la URI en `MongoConfiguration`. |
| El perfil `memory` no arranca | Entrada 14 | Añadir `InMemoryDailyPlanRepository` (y los demás repositorios que falten) en `adapter/memory/`. |
| Commit de los cambios posteriores a `012c86b` | Entradas 4–16 | `application-dev.yml`, `loadtest/`, persistencia por lotes, RabbitMQ, `contract/`, worker (salud, timeout, telemetría), predicción de demanda (`demand/`, back-end, front-end), búsqueda por nombre del stepper, `bulk-import-examples/containers-test1-santa-cruz.json` y `bulk-import-examples/sim1/`, distancia máxima diaria (contrato, algoritmo, back-end, front-end), `name: sensor-app` en `docker-compose.yml`, documentación y este diario. |

---

## Plantilla para nuevas entradas

```markdown
## N · AAAA-MM-DD · Título

**Petición.** Qué se pidió.

**Qué se hizo.** Cambios principales y ficheros.

**Por qué.** Decisiones y alternativas descartadas.

**Resultado.** Números, tablas, estado final.

**Verificación.** Tests y pruebas reales.

**Pendiente.** Lo que queda (y añadirlo a "Pendientes abiertos").
```
