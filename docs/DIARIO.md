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

---

## Pendientes abiertos

| Pendiente | Origen | Cómo cerrarlo |
|-----------|--------|---------------|
| Medir concurrencia 10 y 20 | Entrada 5 | Liberar RAM (cerrar aplicaciones) y lanzar `python loadtest/run.py --concurrency 10,20`. Con el límite de WSL de la entrada 8, quizá haya que subir `memory` a 8 GB. |
| Aplicar el límite de memoria de WSL2 | Entrada 8 | `npm run stop`, `wsl --shutdown` y `npm start`. |
| ~~Persistencia con patrón N+1~~ | Entradas 1 y 5 | ✅ Resuelto en la entrada 7 (5.960 → 9 comandos en `persist-result`). |
| N+1 en `resolve-entities` y en la validación de `POST /algorithms/execute` (629 comandos con 300 contenedores) | Entrada 7 | Usar `findAllById` en `RunAlgorithmExecutionJobService` y en la validación del controlador. |
| Logs INFO por documento en los conversores de Mongo (≈560 KB a Loki por ejecución de 300) | Entrada 7 | Bajar a DEBUG los `logger.info` de `adapter/mongodb/reader` y `adapter/mongodb/writer`. |
| N+1 al leer el detalle de un plan (`InfrastructurePlanReadingConverter` carga cada estado diario y su contenedor por separado) | Entrada 7 | Mismo enfoque con `$in` en los conversores de lectura. |
| Runner RabbitMQ | Petición inicial | Implementar `AlgorithmRunner` con `getRunnerName()` = `rabbitmq` y comparar con la entrada 5. |
| Pool de `@Async` limitado a 8 | Entrada 5 | Decidir si se configura `spring.task.execution.pool.*` o se deja así para la comparación. |
| Ejecutar Sheriff sobre el código nuevo | Entrada 1 | `./sheriff.sh` y revisar `sheriff_errors.json`. |
| BOM UTF-8 en `algorithm/payload-test.json` | Entrada 1 | Guardar el fichero sin BOM. |
| Commit de los cambios posteriores a `012c86b` | Entradas 4–7 | `application-dev.yml`, `loadtest/`, persistencia por lotes, documentación y este diario. |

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
