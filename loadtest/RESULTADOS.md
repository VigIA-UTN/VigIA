# Prueba de carga: línea de base (25.000 sensores, 500 clientes)

Cuatro corridas del 17/10/2026 sobre el stack de Docker local, con el código después de las tareas 1 a 6 de `tasks/plan-carga.md` y los arreglos de sesión compartida y `ExitOnOutOfMemoryError`. Los datos crudos de cada corrida están en `resultados/<corrida>/`: `muestras.csv` (observador), `resumen.txt`, `k6-resumen.txt`, `k6.csv.gz` y `bitacora.txt`.

## Configuración

| | |
|---|---|
| Máquina | Windows 11 con Docker Desktop: 32 CPU y 15,4 GB compartidos por todos los contenedores, k6 incluido. Sin límites por contenedor |
| Versiones | TimescaleDB 2.29.2 (PostgreSQL 16, `max_connections` 100), Java 17, Spring Boot 3.3.1, k6 1.8.1 |
| JVM | API `-Xmx512m`, worker `-Xmx128m` (`backend/Dockerfile`) |
| Pools | Hikari por defecto: 10 conexiones en la API y 10 en el worker |
| ML | ml-celo, ml-salud y ml-geo: un proceso uvicorn cada uno (con `--reload`) |
| Jobs | Los horarios de Railway: celo y salud cada 6 h, geo cada 15 min, anestro a las 2 AM. Celo, salud y geo corren de a uno |
| Sensores | 25.000: un GNSS cada 5 min y un heartbeat por hora cada uno, ~90 uplinks/s |
| Clientes | 500 productores: 1.500 streams SSE abiertos y una recarga de animales, mapa y alertas cada ~60 s, ~25 requests/s |
| Datos | Semilla de 500 × 50 con 24 h de historial y las últimas 6 h pendientes para celo y salud (1.875.000 filas). El worker se reinicia al empezar, así el ciclo de 6 h corre dentro de la prueba |

**Vara del webhook** (timeout por defecto de TTN, 5 s): errores < 0,1 %, p99 < 1 s y ninguno de 5 s o más. **Clientes:** p95 < 2 s.

## Corridas

| | Estable | +1 ms a la base | RabbitMQ pausado | Ráfaga |
|---|---|---|---|---|
| Duración | 90 min | 90 min | 15 min (pausa de 60 s en el minuto 5) | 3 min (se cortó sola) |
| Uplinks | 487.480 | 487.500 | 81.135 | 54.214, subiendo hasta ~640/s |
| Webhook p50 / p95 / p99 | 7 / 18 / 102 ms | 24 / 32 / 130 ms | 8 / 89 / 664 ms | 13 ms / 1,41 s / 6,94 s |
| Webhook máximo | 2,9 s | 1,9 s | 4,96 s | 10 s (timeout) |
| Errores del webhook | 0 | 1 (500) | 1 (500) | 317 (0,58 %, timeouts) |
| Minutos que cumplen la vara | 88 de 91 | 88 de 91 | 13 de 16 | 1 de 4 |
| Navegación p95: animales / mapa / alertas | 57 / 132 / 5 ms | 225 / 351 / 11 ms | 58 / 133 / 5 ms | 142 / 308 / 12 ms |
| Hikari API: máx. activas (p95), máx. en espera | 6 (3), 0 | **10 (8)**, 3 | 4 (3), 0 | 10 (3), 37 |
| Hikari worker: máx. activas (p95), máx. en espera | 10 (2), 33 | 10 (4), 59 | 10 (10), 33 | 10 (10), **187** |
| Postgres: máx. `active` / `idle in transaction` | 9 / 6 | 10 / 12 | 11 / 9 | 10 / 9 |
| CPU pico: base / API / worker | 126 / 355 / 202 % | 99 / 371 / 161 % | 115 / 422 / 144 % | 273 / 1567 / 909 % |
| CPU ml-celo / ml-salud mientras corren | ~83 % / ~84 % (un núcleo) | — / ~74 % | ~82 % / — | ~85 % / — |
| Memoria: base / API / worker / k6 | 4,0 GB / 1,4 GB / 756 MB / 1,8 GB | 4,2 GB / 1,4 GB / 721 MB / 1,8 GB | — | — |
| Reinicios de API o worker | 0 | 0 | 0 | 0 |

- **Los 3 minutos fuera de la vara en las corridas largas:** el primero (worker recién reiniciado, en frío) y dos picos durante el ciclo de celo y salud (p99 2,1–2,2 s y máximo 2,9 s en la estable; p99 1,1–1,3 s con +1 ms). Ninguno llegó a 5 s.
- **Los errores del webhook en las corridas estables son el `UPDATE 0` de TimescaleDB:** un heartbeat y un job actualizan la misma fila al mismo tiempo, y la base aplica solo uno (ver "Hallazgos"). Fue 1 de 487.500 con +1 ms y 1 de 81.135 en la de RabbitMQ; en el checkpoint B, 2 de 54.134.
- **Los streams:** cada uno se reconecta a los 30 min, cuando el servidor cierra el `SseEmitter`. k6 cuenta ese cierre como un request fallido (~3.000 por corrida larga, ~0,5 % del total de requests) y la API lo loguea como ERROR. No es una falla: el navegador también reconecta.

### El ciclo de 6 h (1,875 millones de filas pendientes)

| | Estable | +1 ms |
|---|---|---|
| Salud | **52,6 min**, 25.000 predicciones (~8 animales/s) | **94,7 min**, 24.830 predicciones (~4,4/s) |
| Celo | **34,2 min**, 24.787 predicciones (~12 caravanas/s) | No llegó a empezar en los 90 min |
| Ciclo completo | **~87 min de 6 h (24 %)** | **Más de 95 min; estimado ~2,5–3 h** (si celo se estira como salud, ~60 min) |
| Geo | Esperó todo el ciclo: 87 min entre largadas, contra su intervalo de 15 | Igual: 100 min entre largadas |

El orden (salud primero o celo primero) lo decide qué tarea programada toma el lock antes al arrancar el worker.

### RabbitMQ pausado

- **Pausado de 15:31:15 a 15:32:15.** En el minuto de la pausa, el webhook llegó a p99 4,48 s y máximo **4,96 s**, al borde de los 5 s de TTN, sin errores. Al minuto siguiente estaba en p99 19 ms.
- **El publish a RabbitMQ bloquea el hilo del webhook mientras dura la pausa.** Desde la tarea 1 no retiene conexión a la base, así que el pool no se agota por eso.
- **Con una pausa de más de ~5 s,** los uplinks de TTN empezarían a vencer.

### Ráfaga (con los clientes andando)

- **Límite: ~318 uplinks/s,** el último minuto que cumple la vara. Es ~3,5 veces la carga normal. El minuto siguiente, a ~477/s, ya fue a p99 2,3 s.
- **Se cortó sola a los 174 s,** con una tasa objetivo de ~643/s (p99 6,9 s, 0,58 % de errores, todos timeouts de 10 s). k6 descartó 5.235 iteraciones por quedarse sin VUs.
- **El worker se quedó sin conexiones** (10 de 10 con hasta 187 en espera), y la navegación de los clientes también se resintió: la API llegó a 37 en espera, y el mapa a p99 1,3 s.
- **Esta vez no hubo `OutOfMemoryError`:** la tarea 8 llegó a ~850/s sin clientes. Si pasa, desde ahora el worker sale y Docker lo reinicia.

## Hallazgos durante la prueba

Detalles y estado de cada uno en `tasks/plan-carga.md`, "Noticed".

| Hallazgo | Estado |
|---|---|
| El job de anestro con 25.000 animales no terminaba (12 min y `OutOfMemoryError`) y frenaba a celo, salud y geo | Arreglado (tareas 4–6): ~2 s, a las 2 AM, en su propio hilo |
| En TimescaleDB, el segundo de dos `UPDATE` simultáneos sobre la misma fila no actualiza nada | Entre jobs, evitado (celo, salud y geo de a uno). Webhook contra job: 1–2 uplinks perdidos cada ~50.000–500.000 |
| Sin memoria, la JVM quedaba viva pero sin atender, hasta reiniciarla a mano | Arreglado en el Dockerfile (`ExitOnOutOfMemoryError`). Falta revisar Railway (ver `MEMORY.md`) |
| Requests simultáneos de usuarios distintos con la misma cookie de sesión se mezclaban las identidades | Arreglado (`JwtAuthFilter`); medido: 530 de 2.000 antes, 0 después |
| Cada 403 crea una sesión HTTP que dura 30 min; muchos 403 llenan la memoria de la API | Pendiente |
| Salud saltea a cualquier animal con un solo uplink perdido en 24 h (necesita 288 puntos) | Pendiente: decisión de producto |
| El cierre de cada stream SSE a los 30 min se loguea como ERROR | Pendiente: ruido en los logs |

## Conclusiones

**1. ¿Esta máquina aguanta 25.000 sensores? Sí.**
- **El webhook,** a ritmo real: 0 errores en 487.480 uplinks, p99 102 ms y 88 de 91 minutos dentro de la vara. Los minutos fuera no pasaron de 2,9 s.
- **Los 500 clientes,** con los streams abiertos, quedaron muy por debajo de su vara (p95 < 140 ms).
- **El ciclo de 6 h** entra holgado (87 min).
- **Margen:** ~3,5 veces la carga normal antes de salir de la vara.
- **Con +1 ms** el webhook sigue bien, pero el ciclo y la navegación se estiran (abajo).

**2. El primer cuello de botella: los modelos de ML, y cómo se los llama.**
- **Un núcleo cada uno:** ml-salud y ml-celo trabajan a ~83 % todo el ciclo, que es un núcleo, porque son un proceso uvicorn cada uno.
- **Una llamada por animal, en serie:** cada job hace una llamada por caravana, de a una, y los tres jobs corren de a uno.
- **El ciclo:** 87 min sin latencia; con 1 ms más por consulta, salud solo ya tarda 95 min.
- **Detrás vienen:**
  - **El pool del worker,** que se llena (10 de 10) durante el ciclo y en las ráfagas. Cada chunk retiene su conexión durante las llamadas al modelo.
  - **El pool de la API con latencia** (p95 8 de 10 con +1 ms), por el mapa: ~4 consultas por animal hacen +1 ms → +200 ms por request.

**3. Pools recomendados.**
- **Worker: 20.** Toca 10 con 33–59 en espera durante el ciclo, y 187 en la ráfaga.
- **API: 20.** Con +1 ms, su p95 ya es 8 de 10.
- **Postgres:** con `max_connections` en 100 alcanza (20 + 20 + mantenimiento).
- **Mejor que solo agrandar:**
  - **Worker:** que no retenga la conexión mientras espera al modelo; es la causa de que se llene.
  - **API:** que el mapa no haga consultas por animal; es lo que la latencia multiplica.
  - **Heap del worker:** subir `-Xmx128m`. En régimen anda (756 MB de RSS), pero es lo que se agotó en la ráfaga de la tarea 8.

**4. Los números de partida para el plan de ML a escala.**
- **Tasas, sin latencia:** celo ~12 caravanas/s y salud ~8 animales/s, con un proceso por modelo y llamadas de a una.
- **Con +1 ms:** salud baja a ~4,4/s, y celo debería bajar parecido.
- **Ciclo de 25.000 animales:** ~87 min sin latencia (24 % de las 6 h) y ~2,5–3 h estimado con 1 ms (~45 %).
- **Hasta dónde da:** crece lineal con los animales, así que con la latencia de Railway deja de entrar en 6 h a partir de ~50.000.
- **Las palancas, de la más barata a la más cara:**
  1. Varios workers de uvicorn por modelo, sin `--reload`.
  2. Predicciones en lote: varias caravanas por llamada.
  3. No retener la conexión a la base durante la llamada.
  4. Paralelizar por caravana sin que dos jobs escriban la misma fila a la vez.

## Rendimiento de los jobs de salud y celo (25/12/2026)

Plan y tareas: `tasks/plan-rendimiento-salud.md`. Mismo stack local y la misma semilla de 25.000 animales con 6 h pendientes. Cambios:
- **Tarea 1:** salud marca sus lecturas con un `UPDATE` por animal, en vez de uno por fila.
- **Tareas 2–3:** ml-salud tiene `/predict/lote`, y el worker manda un chunk de 25 animales por llamada (`VIGIA_SALUD_TAMANO_CHUNK`).

La línea de base es el código commiteado (`89f0aeb`) medido el mismo día. Las cifras de octubre de arriba no sirven de base: celo, sin cambios en este plan, ya bajó de 34,2 a 10,4 min por otros arreglos de noviembre.

### Salud, sin k6 (solo el job)

| | Ciclo completo | Animales/s | Contra la base |
|---|---|---|---|
| Base (`89f0aeb`) | 14,5 min | 29 | — |
| Tarea 1 (un `UPDATE` por animal) | 10,5 min | 39 | 1,4× |
| Tareas 1–3, chunk 10 | 2,9 min | 145 | 5,0× |
| **Tareas 1–3, chunk 25 (por defecto)** | **2,4 min** | **171** | **5,9×** |
| Tareas 1–3, chunk 50 | 2,3 min | 181 | 6,3× |
| Base, +1 ms a la base | ~53 min | 7,8 | — |
| **Tareas 1–3, +1 ms a la base** | **6,7 min** | **63** | **7,9×** |

- **El chunk:** de 25 a 50 se gana 6 %. El heap del worker (`-Xmx128m`) tuvo picos de 93–104 MB con cualquiera de los tres tamaños.
- **Con latencia:** la ganancia crece, porque hay menos viajes a la base y al modelo por animal. Es el caso de Railway y de AWS.
- **Paridad** (`volumen.sh 200 10 20m`, en `resultados/paridad-base` y `paridad-t3`): las mismas alertas por animal (8 de celo, 16 de salud) y p95 de 2,9 contra 3,0 min. Los mismos 5 "Problemas" en las dos. Ya estaban en `c2-vol-200` de noviembre, y salen de cómo se arma la prueba.

### Corrida estable de 90 min con k6 (`resultados/estable-lotes`)

| | |
|---|---|
| Salud | **3,1 min** la primera pasada (25.000 predicciones, ~134/s con los clientes andando); 2,9 y 2,7 min las siguientes |
| Celo | 10,4 min la primera pasada y 5,5 las siguientes (sin cambios en este plan) |
| Ciclo celo + salud | **~13,5 min de 6 h (4 %)**, contra ~87 min en octubre |
| Webhook | 485.958 uplinks, 0 errores, p50 / p95 / p99 7 / 35 / 105 ms, máximo 2,5 s (minuto 1, en frío). Cumplen la vara 90 de 91 minutos |
| Navegación p95: animales / mapa / alertas | 11 / 14 / 10 ms |
| Hikari worker | Máximo 10 activas (p95 3), 0 en espera. En octubre llegaba a 33 en espera |
| Alertas | 1.000 de salud, 500 de celo y 500 de aislamiento. Ninguna sobra ni falta |
| Reinicios | 0 |

- **Un `/predict/lote` de 25 animales** (456 KB) medido aparte con 200 llamadas: p50 34 ms, p95 59 ms, p99 64 ms.
- **Los ~3.000 requests fallidos de k6** son los cierres de los streams SSE a los 30 min, como en octubre.

### Dónde se va el tiempo ahora (`resultados/flame/t3-salud`, async-profiler)

**El hilo del job:**

| Parte | % |
|---|---|
| La llamada a `/predict/lote` | 31 |
| La consulta de 24 h por animal | 16 |
| La consulta de pendientes por animal (ya leída por el reader) | 14 |
| El `UPDATE` por animal | 14 |
| El reader | 9 |
| El commit | 6 |
| El chequeo de alerta abierta | 4 |
| El perfil | 3 |

- **ml-salud:** `predict_proba` es ~23 %. Validar cada item con pydantic es ~24 %, y parsear el request ~18 %.
- **El próximo cuello:** las tres consultas por animal (24 h, pendientes, `UPDATE`) suman ~44 %. Se pueden llevar a una por chunk, en la misma línea que la tarea 1.

### Celo (fase 4, tareas 6–8)

El perfil de la tarea 5 (`resultados/flame/t3-celo`): el `UPDATE` por fila en el commit era 52 % del hilo del job y la llamada a ml-celo 33 %. Se aplicó lo mismo que en salud:
- **Tarea 6:** un `UPDATE` por caravana.
- **Tarea 7:** ml-celo `/predict/lote`, con una sola pasada de la LSTM por lote.
- **Tarea 8:** el worker manda un chunk de 25 caravanas por llamada (`VIGIA_CELO_TAMANO_CHUNK`).

**Celo, sin k6** (semilla de 25.000 con salud vacío, sin perfiladores):

| | Ciclo completo | Caravanas/s | Contra la base |
|---|---|---|---|
| Base (celo sin cambios) | 9,0 min | 46 | — |
| Tarea 6 (un `UPDATE` por caravana) | 4,8 min | 88 | 1,9× |
| **Tareas 6–8, chunk 25** | **2,1 min** | **198** | **4,3×** |

- **Un `/predict/lote` de ml-celo:** con 25 caravanas, p50 17 ms y p99 99 ms; con 50, p99 126 ms.
- **Paridad** (`volumen.sh 200 10 20m`, `resultados/paridad-t3` contra `paridad-t8`): las mismas 24 alertas sobre los mismos animales y los mismos 5 "Problemas" de siempre.
- **Ciclo celo + salud:** sin k6, ~4,5 min (2,1 + 2,4), contra ~23,5 min (9,0 + 14,5) antes de este plan. Bajo carga no se volvió a medir.

### Menos viajes a la base por animal (fase 5, tareas 9–11)

Un log de todas las sentencias durante una pasada de salud mostró ~8,3 viajes a la base por animal, ~5 de más:
- el animal de cada caravana y su perfil, con una consulta aparte cada uno: son el lado `mappedBy` de dos `@OneToOne`, que Hibernate no puede hacer lazy;
- el perfil, otra vez, con `findByAnimal`;
- la consulta de pendientes, que repite la de 24 h;
- un `count(*)` de todas las caravanas por página.

**Los cambios:**
- **Tarea 9:** el reader trae animal y perfil en su página (`@EntityGraph`), con `Slice` en vez de `Page`, y páginas del tamaño del chunk.
- **Tarea 10:** salud lee el perfil del animal.
- **Tarea 11:** una sola consulta de telemetría por caravana.

**Resultado:** salud 3,26 y celo 3,23 viajes por animal. Paridad (`resultados/paridad-t11`): las mismas 24 alertas que `paridad-t8`.

| Pasada completa, 25.000 animales | Antes | Tareas 9–11 |
|---|---|---|
| Salud, sin latencia | 2,43 min | 2,33 min (1,04×) |
| Salud, +1 ms | 6,74 min | **4,08 min (1,65×)** |
| Celo, sin latencia | 2,10 min | 2,12 min (0,99×) |
| Celo, +1 ms | 6,22 min | **3,98 min (1,56×)** |

- **Sin latencia casi no cambia:** en local un viaje a la base cuesta muy poco. La ganancia aparece con latencia, que es el caso de Railway y de AWS.
- **Regresión encontrada:** la página del reader, ahora con los joins, pagina con `OFFSET`. Postgres arma y descarta todas las filas anteriores: 32 ms en el offset 20.000, contra 2,5 ms sin los joins. Es 22,6 % del hilo del job de salud y crece con el cuadrado de la cantidad de caravanas. Arreglada en la tarea 11b (abajo).
- **El hilo del job de salud ahora** (`resultados/flame/t11-salud`):

  | Parte | % |
  |---|---|
  | La llamada a ml-salud | 32,2 |
  | La página del reader | 22,6 |
  | La telemetría de 24 h | 22,2 |
  | El `UPDATE` | 10,8 |
  | El commit | 6,7 |
  | El chequeo de alerta | 3,7 |

### La página del reader sin `OFFSET` (tarea 11b)

El reader pide cada página desde el último id leído (`CaravanasActivasReader`), con los ids de la página en una subconsulta con su propio límite. Con el límite afuera, Postgres elegía un merge join que recorre los animales desde el principio, y la página seguía creciendo (0,13 → 5 ms a lo largo de la corrida).

| La página de 25, según la posición | 0 | 20.000 | 25.100 |
|---|---|---|---|
| `OFFSET` (tareas 9–11) | 0,15 ms | 43,6 ms | 54,5 ms |
| Desde el último id, subconsulta | 0,20 ms | 0,31 ms | 0,61 ms |

| Pasada completa, 25.000 animales | Antes | Tareas 9–11 | Tarea 11b |
|---|---|---|---|
| Salud, sin latencia | 2,43 min | 2,33 min | 2,10 min (1,16×) |
| Salud, +1 ms | 6,74 min | 4,08 min | **3,91 min (1,72×)** |
| Celo, sin latencia | 2,10 min | 2,12 min | 1,78 min (1,18×) |
| Celo, +1 ms | 6,22 min | 3,98 min | **3,61 min (1,72×)** |

- Viajes por animal: los mismos (salud 3,25, celo 3,23); la página ahora tarda 0,21 ms en el log de sentencias, contra ~10 ms.
- Paridad (`resultados/paridad-t11b2`): las mismas 24 alertas que `paridad-t11`.
- El hilo del job de salud (`resultados/flame/t11b2-salud`, 14.150 animales/min contra 11.175): ml-salud 40,8 %, telemetría de 24 h 27,7 %, `UPDATE` 16,6 %, commit 6,7 %, la página 0,6 %, el resto (con el chequeo de alerta) 7,7 %. Las consultas por animal quedan en ~48 % del hilo.
- Las corridas varían ~0,1 min entre repeticiones: la primera versión de la tarea (`t11b`, sin la subconsulta) dio salud 2,03 / 3,79 y celo 1,83 / 3,63.

### Cómo se midió

- **py-spy pausa el proceso por defecto:** con el muestreo común, ml-salud se frenaba a la mitad (13,5/s en vez de 29/s en la base). Las mediciones de tasa se hicieron sin perfiladores, y py-spy se usó con `--nonblocking`.
- **+1 ms:** `tc qdisc add dev eth0 root netem delay 1ms` en el contenedor de la base, quitado después de cada corrida.
