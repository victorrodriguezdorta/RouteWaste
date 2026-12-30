# Escenario SIM1: recogida diaria en Santa Cruz de Tenerife

Escenario de prueba para ver el algoritmo funcionando como en una ciudad real: rutas cortas entre contenedores vecinos, cada camión limitado por la distancia que conduce al día (no por las veces que descarga), casi todo recogido cada día y algunos contenedores llenos o desbordados para que se vean los colores. **Todas las entidades empiezan por `SIM1`**, así que se filtran escribiendo `SIM1` en el buscador por nombre.

| Fichero | Contenido |
|---|---|
| `sim1-facilities.json` | 3 instalaciones: `SIM1 Base Norte - El Toscal` (base operativa), `SIM1 Transferencia Centro - El Mayorazgo` (estación de transferencia) y `SIM1 Base Sur - Añaza` (base operativa) |
| `sim1-vehicles.json` | 6 camiones de recogida: 3 para el Norte (`SIM1 Norte 1-3`), 2 para el Centro (`SIM1 Centro 1-2`) y 1 para el Sur (`SIM1 Sur 1`); carga lateral de 26 m³ o trasera de 20 m³ |
| `sim1-containers.json` | 200 contenedores `SIM1-001` … `SIM1-200` (numerados de norte a sur, con el barrio en el nombre) |

## Cómo se generaron

- **Contenedores**: posiciones muestreadas con probabilidad proporcional a la población de la rejilla de 250 m (`demand/data/tenerife_poblacion_250m_2025.geojson`), solo dentro del casco de Santa Cruz, a 150 m como mínimo unos de otros. En las 24 zonas más densas hay parejas de contenedores juntos (a 2 m), como en la calle.
- Todos son de **fracción resto** (`RESIDUAL`), de 1100, 2400 o 3200 L. El algoritmo mete todos los tipos en el mismo camión, así que mezclar fracciones no sería realista.
- **Demanda diaria**: entre el 28 % y el 85 % de la capacidad, mayor en las celdas más pobladas. Además hay 10 «puntos calientes» que generan más de lo que caben en un día (105–128 %).
- **Instalaciones**: la transferencia está en El Mayorazgo, donde están las instalaciones municipales de residuos. Las bases Norte y Sur están en zonas habitadas de los extremos de la ciudad.
- **Flota**: 6 camiones de 20 y 26 m³ (138 000 L por carga de toda la flota). Con 19 km al día cada camión descarga 2 o 3 veces, así que podría vaciar de 276 000 a 414 000 L frente a 278 850 L de demanda: lo que deja contenedores sin recoger es la distancia, sobre todo en los extremos de las zonas Norte y Centro.
- **Volumen**: demanda total de 278 850 L al día. El generador es un script de un solo uso (no está en el repositorio) que calibró los datos contra el `algorithm` real.

## Importación

Importa los ficheros en este orden, con «Importar» en cada listado o con `POST /api/v1/{facilities|vehicles|containers}/bulk/import` (multipart, campo `file`):

1. `sim1-facilities.json`
2. `sim1-vehicles.json`
3. `sim1-containers.json`

## Ejecución en el stepper

1. **Paso 1**: busca `SIM1`, selecciona las 3 instalaciones y asigna los vehículos así (importante, porque los resultados están calibrados con este reparto):

   | Instalación | Vehículos |
   |---|---|
   | SIM1 Base Norte - El Toscal | SIM1 Norte 1, SIM1 Norte 2, SIM1 Norte 3 |
   | SIM1 Transferencia Centro - El Mayorazgo | SIM1 Centro 1, SIM1 Centro 2 |
   | SIM1 Base Sur - Añaza | SIM1 Sur 1 |

2. **Paso 2**: busca `SIM1`, pon 50 filas por página y pulsa «Seleccionar todos» en cada una de las 4 páginas (200 contenedores).
3. **Paso 3**:

   | Parámetro | Valor |
   |---|---|
   | Días | 7 |
   | Hora de inicio | 06:00 |
   | Tiempo medio de recogida | 3 min |
   | Tiempo medio de traslado | 4 min |
   | Peso distancia / peso llenado | 0,8 / 0,2 |
   | Distancia máxima diaria por camión | **19 km** (en línea recta, incluida la vuelta; por carretera son unos 25 km) |
   | Presupuesto máximo | 1 000 000 € (el coste estimado es 660 000 €, la apertura de las 3 instalaciones) |
   | Predicción de demanda | desactivada (con la población real la demanda sería mucho mayor que la de estos 200 contenedores) |

## Resultado esperado

Calculado con el CLI del algoritmo y comprobado con el runner Docker (rutas de 19,00 km como máximo, todas acaban en la instalación):

- 1 937 220 L recogidos en 7 días de 1 951 950 L de demanda, 730 km en total.
- Rutas: mediana de 234 m entre contenedores consecutivos (p90 693 m). **Las 42 rutas acaban en la instalación.** La jornada acaba como tarde a las 11:32.

| Camión | Paradas al día | km al día | Descargas al día | Última parada |
|---|---|---|---|---|
| SIM1 Norte 1 | 21–35 | 18,4–19,0 | 2–3 | 10:57 |
| SIM1 Norte 2 | 28–40 | 16,7–18,9 | 2–3 | 11:32 |
| SIM1 Norte 3 | 29–33 | 15,6–19,0 | 2–3 | 10:43 |
| SIM1 Centro 1 | 36–39 | 18,5–19,0 | 2 | 11:06 |
| SIM1 Centro 2 | 29–32 | 16,8–19,0 | 2 | 10:17 |
| SIM1 Sur 1 | 30 | 12,6 | 2 | 09:58 |

| Día | Recogidos | Mapa de rutas (fin del día): verde / ámbar / rojo | Monitorización (antes de recoger): verde / ámbar / rojo |
|---|---|---|---|
| 1 | 195 | 197 / 3 / 0 | 46 / 144 / 10 |
| 2 | 181 | 180 / 20 / 0 | 42 / 146 / 12 |
| 3 | 178 | 180 / 20 / 0 | 42 / 128 / 30 |
| 4 | 187 | 187 / 13 / 0 | 42 / 126 / 32 |
| 5 | 189 | 189 / 11 / 0 | 42 / 136 / 22 |
| 6 | 189 | 190 / 10 / 0 | 41 / 139 / 20 |
| 7 | 188 | 189 / 11 / 0 | 43 / 134 / 23 |

El sistema se estabiliza: cada día se quedan sin recoger de 5 a 22 contenedores (ámbar al acabar la jornada, en los extremos de las rutas Norte y Centro) y al día siguiente puntúan mejor porque están más llenos (los desbordados tienen prioridad extra). Los 10 «puntos calientes» y los que se quedaron el día anterior aparecen en rojo antes de la recogida.

### Por qué 19 km

Con la misma flota y los mismos parámetros (distancia en línea recta, incluida la vuelta):

| Límite | Recogidos al día | Qué pasa |
|---|---|---|
| Sin límite | 200 | Norte 1 lo recoge todo solo (55,6 km y 6 descargas) y otros 3 camiones no salen. Irreal. |
| 10–14 km | de 117–146 a 91–108 | Muy corto: cada día quedan más sin recoger y el sistema se desborda. |
| 16 km | de 166 a 145 | Sigue empeorando día a día (76 en rojo el día 7). |
| 18 km | de 190 a 164 | Empeora poco a poco. |
| **19 km** | **178–195, estable** | Se recoge casi todo, todos los camiones trabajan y quedan algunos contenedores ámbar y rojos. |
| 20 km | 195–199 | Casi todo verde: se ven pocos colores. |
| 25–30 km | 200 | Todo recogido y algún camión sobra. |

19 km en línea recta son unos 25 km por carretera (factor de rodeo de 1,3, típico en ciudad). Es un orden de magnitud realista para rutas de recogida urbanas: un [estudio del área metropolitana de Barcelona](https://www.uned.es/universidad/facultades/en/dam/jcr:154b4932-a668-4228-ad31-c8aec91fd562/PFM_Carlos_Salvador_Vazquez.pdf) habla de rutas diarias de 15 a 37 km y el [manual de la JICA](https://openjicareport.jica.go.jp/pdf/171025_03.pdf) pone como ejemplo 25 km de recorrido productivo más 12 km de trayecto muerto.

Si cambias el reparto de vehículos, los pesos, los tiempos o la distancia, el resultado cambia. Con peso de distancia 0,4 (el valor por defecto) las rutas son más largas y en zigzag.
