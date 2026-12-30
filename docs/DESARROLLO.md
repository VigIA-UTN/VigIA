# VigIA — Guía de desarrollo y despliegue

Cómo levantar VigIA en local, cómo funciona el CI y cómo se despliega en Railway. Para una visión general del proyecto, ver el [README principal](../README.md).

## 🚀 Inicio Rápido (Levantar todo con Docker)

Si querés probar la plataforma completa de una sola vez (Base de datos, Backend, Modelos de ML y el Simulador de Telemetría), podés levantar toda la infraestructura utilizando Docker Compose:

1. Abrí una terminal en la carpeta `/infra`.

2. Generá el secreto con el que la API firma los JWT. Es obligatorio: sin él, o con menos de 32 caracteres, `backend-api` no levanta.

   ```bash
   openssl rand -base64 48
   ```

   Si no tenés `openssl` (por ejemplo, en PowerShell), podés generarlo con Node:

   ```bash
   node -e "console.log(require('crypto').randomBytes(48).toString('base64'))"
   ```

   Pegá el resultado en `infra/.env` (si todavía no tenés ese archivo, crealo a partir de `infra/.env.example`):

   ```bash
   JWT_SECRET=el-valor-que-generaste
   ```

   Ese valor es solo para tu máquina: no lo commitees ni lo reutilices en otro entorno.

3. Ejecutá el comando para construir y levantar todos los servicios en segundo plano:

   ```bash
   docker-compose up -d --build
   ```

4. Para el Frontend, abrí otra terminal en `/frontend` y ejecutá:

   ```bash
   npm install && npm run dev
   ```

Con esto, tendrás corriendo:
- **Backend (APIs):** `http://localhost:8080`
- **Maildev (Mails simulados):** `http://localhost:8025`
- **Frontend:** `http://localhost:5173`
- **Base de Datos (PostgreSQL):** Puerto `5432`
- **Modelos ML:** Corriendo en background y analizando datos automáticamente cada 30 segundos.

Para apagar todo cuando termines:

```bash
cd infra
docker-compose down -v
```

---

## 🛠️ Paso a Paso (Para Desarrollo Local)

Si vas a programar y necesitás levantar servicios específicos para aprovechar tu IDE (autocompletado, debug, live-reload), seguí este paso a paso:

### 1. Levantar Infraestructura (Base de Datos y Mail)

Siempre que vayas a trabajar en el backend, necesitás la base de datos y el servidor de correos encendidos:

```bash
cd infra
docker-compose up -d db mail
```

### 2. Levantar el Backend (Spring Boot Multi-Módulo)

El backend de VigIA está dividido en módulos: `backend-api` (para las APIs REST del frontend), `backend-worker` (Batch jobs y colas asíncronas) y `backend-core-lib` (librerías compartidas).

- **Opción Recomendada (IDE):** Abrí la carpeta `/backend` en tu IDE (IntelliJ, Eclipse). Podés darle 'Run' tanto a la clase principal de `backend-api` como a la de `backend-worker` al mismo tiempo. El IDE no lee `infra/.env`: cargá en la configuración de ejecución las variables que el `application.yaml` de cada módulo usa sin valor por defecto (las `${VAR}` sin `:`), por ejemplo `DB_HOST`, `MAIL_HOST` o `CORS_ORIGINS`; en `backend-api` incluyen `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` y `JWT_SECRET` (cómo generarlo está en *Inicio Rápido*).
- **Opción Alternativa:** Si solo vas a tocar frontend y no querés usar el IDE para Java, podés levantar el backend por Docker como se explica en la sección de *Inicio Rápido*.

### 3. Levantar el Frontend

Si vas a trabajar en la interfaz visual:

```bash
cd frontend
npm install
npm run dev
```

### 4. Levantar Entorno de ML y Simulador (Para Pruebas)

Para probar todo el flujo de alertas, primero prendé los modelos de ML mediante Docker:

```bash
cd infra
docker-compose up -d ml-celo ml-salud ml-geo
```

Y luego, levantá el **Simulador** localmente desde tu terminal (necesita Python):

```bash
cd simulador
py -m venv .venv
.\.venv\Scripts\activate
pip install -r requirements.txt
py simulador.py
```

**Nota sobre el tiempo:** Para agilizar las pruebas locales, la frecuencia de simulación y del Batch Scheduler del backend (`backend-worker`) están configuradas a **30 segundos** (en lugar de los típicos 5 a 60 minutos de la vida real). Esto permite generar inferencias rápidamente sin tener que esperar horas.

---

## ⚙️ Extras: CI/CD, Pruebas y Resiliencia

### Integración Continua

VigIA cuenta con un pipeline de CI en GitHub Actions (`.github/workflows/ci.yml`). 
- **Frontend:** Se valida la compilación y el linting.
- **Backend:** `mvn verify` compila y corre los tests unitarios y los de integración (ver *Tests del backend*).
- **Microservicios ML:** Cuentan con suites de pruebas unitarias y de integración (ej: `ml-celo/tests`) utilizando `pytest`, donde se valida el correcto funcionamiento de las inferencias (utilizando mocks de TensorFlow) y se aseguran los contratos HTTP.
- **Cobertura:** cada run publica los reportes como artefactos del workflow: `cobertura-backend` (JaCoCo) y `cobertura-<servicio>` para cada ML (pytest-cov). Ver *Cobertura*.

### Tests del backend

Hay dos tipos de tests en `backend-api` y `backend-worker`:

- **Unitarios** (`*Test`): corren con surefire sobre H2 en memoria, sin Flyway ni RabbitMQ. No necesitan Docker.
- **De integración** (`*IT`): corren con failsafe y extienden `IntegracionBase` (en `src/test/java/dev/vigia/backend` de cada módulo). Levantan con Testcontainers una TimescaleDB (`timescale/timescaledb-ha:pg16`, la misma imagen que `infra/`) y un RabbitMQ reales, Flyway aplica todas las migraciones y Hibernate valida las entidades contra el esquema (`ddl-auto: validate`). Cubren lo que H2 no puede: la hypertable de `telemetria`, los triggers de inmutabilidad y el Fanout de RabbitMQ. El perfil `it` (`application-it.yaml`) es el que pisa la configuración de H2.

Desde `/backend`:

```bash
mvn test
```

corre solo los unitarios.

```bash
mvn verify
```

corre los unitarios y después los de integración. Necesita Docker corriendo (Docker Desktop en Windows/Mac). La primera vez descarga las imágenes (la de TimescaleDB pesa más de 1 GB), después quedan en caché. No hace falta tener levantado `infra/`: los contenedores son propios, arrancan una vez por módulo, los comparten todos sus `*IT` y se borran al terminar. Por eso los `*IT` no pueden asumir una base vacía: cada uno crea los datos que usa.

Para correr un solo test de integración:

```bash
mvn verify -pl backend-api -am -Dit.test=MigracionesIT -Dtest=NINGUNO -Dsurefire.failIfNoSpecifiedTests=false
```

Un test nuevo de integración se nombra `AlgoIT` y extiende `IntegracionBase`; en el worker las migraciones se toman de `backend-api/src/main/resources/db/migration`.

### Cobertura

**Backend (JaCoCo).** `mvn verify` instrumenta los unitarios (`target/jacoco.exec`) y los de integración (`target/jacoco-it.exec`), los fusiona y deja un reporte por módulo en `<módulo>/target/site/jacoco/` (HTML, XML y CSV). Ese reporte cuenta solo los tests del propio módulo. El módulo `backend-coverage` arma además un reporte agregado en `backend-coverage/target/site/jacoco-aggregate/` que atribuye a cada módulo lo que cubren los tests de todos: es el número que vale para `backend-core-lib`, cuyas entidades y DTOs se ejercitan casi enteramente desde api y worker. El código que genera Lombok no se cuenta (`backend/lombok.config`). Con `mvn test` no se genera reporte.

**Microservicios ML (pytest-cov).** Desde la carpeta de cada servicio:

```bash
python -m pytest tests/ --cov --cov-report=term --cov-report=html
```

Qué se mide está en el `.coveragerc` de cada servicio (`app/` en los servicios, los scripts de `celo/` y `salud/` más `gps_noise_common.py` en `ml-training`), con cobertura de ramas. El HTML queda en `htmlcov/`.

En CI los reportes se publican como artefactos del run: `cobertura-backend` y `cobertura-ml-celo`, `cobertura-ml-salud`, `cobertura-ml-geo`, `cobertura-ml-training`.

#### Línea base

Medida el 2026-10-28 sobre `develop` (`87c9e7f`), antes de escribir tests nuevos para el informe final.

| Módulo | Tests | Líneas | Ramas |
| --- | --- | --- | --- |
| backend-api | 520 unitarios + 14 integración | 66,6 % (3123/4686) | 60,4 % (1032/1708) |
| backend-worker | 117 unitarios + 3 integración | 90,1 % (987/1095) | 69,9 % (274/392) |
| backend-core-lib (agregado) | todos los del backend | 94,4 % (319/338) | 75,7 % (103/136) |
| backend-core-lib (solo sus tests) | 19 unitarios | 30,8 % (104/338) | 25,7 % (35/136) |
| ml-celo | 5 | 81,1 % (60/74) | 57,1 % (8/14) |
| ml-salud | 12 | 92,1 % (151/164) | 73,1 % (19/26) |
| ml-geo | 54 | 99,4 % (157/158) | 98,1 % (51/52) |
| ml-training | 7 | 19,8 % (200/1012) | 13,6 % (21/154) |

En `ml-training` los tests cubren la generación de datasets y el ruido GPS; los scripts de entrenamiento y calibración (`train_*`, `optimize_rnn_ga.py`, `calibracion_dataset.py`, `salud/features_salud.py`) están en 0 %. Los números del backend son del reporte fusionado: suman lo que cubren los unitarios y los de integración.

### Resiliencia (Circuit Breaker)

No es estrictamente obligatorio levantar los contenedores ML para correr el backend. Si el microservicio de Celo está apagado o tarda en responder, el patrón Circuit Breaker (Resilience4j) en el `backend-worker` capturará el error de forma segura, dejará la telemetría como `PENDIENTE` en base de datos para que el próximo ciclo la vuelva a evaluar, y permitirá que la aplicación siga funcionando sin perder datos.

---

## ☁️ Despliegue en Producción (Railway)

Para desplegar VigIA en un entorno de producción como Railway, es necesario configurar correctamente las **Variables de Entorno** de cada servicio. Las credenciales de producción **nunca deben commitearse** en el repositorio (utilice el panel de variables de Railway).

Puede usar el archivo `infra/.env.example` como referencia para conocer todas las variables requeridas.

### Variables por Servicio en Railway:

#### 1. Base de Datos (PostgreSQL / TimescaleDB)
Si utiliza el plugin de PostgreSQL de Railway, este proveerá sus propias credenciales. Asegúrese de que el Backend consuma estos valores:
- `DB_HOST`: Host interno provisto por Railway (ej. `postgres.railway.internal`).
- `DB_PORT`: Puerto de la DB (usualmente `5432`).
- `DB_NAME`: Nombre de la base de datos.
- `DB_USER`: Usuario.
- `DB_PASSWORD`: Contraseña.

#### 2. Message Broker (RabbitMQ)
- `SPRING_RABBITMQ_HOST`: Host interno del servicio RabbitMQ desplegado en Railway (ej. `rabbitmq.railway.internal`).
- `SPRING_RABBITMQ_PORT`: `5672`
- `SPRING_RABBITMQ_USERNAME`: Usuario configurado en RabbitMQ.
- `SPRING_RABBITMQ_PASSWORD`: Contraseña de RabbitMQ.

#### 3. Backend (API y Worker)
- `SPRING_PROFILES_ACTIVE`: **producción → dejar sin setear o `prod`.** El default de la app ya es `prod`, así que un redeploy nunca ejecuta el `DataInitializer` (que limpia y re-siembra la base). **Solo el entorno de `develop` debe setear `SPRING_PROFILES_ACTIVE=dev`** para volver a tener datos de prueba en cada deploy. Única excepción en producción: `prod,demo` en `backend-api` mientras se ensaya o presenta la demo E2E. Borra y vuelve a sembrar solo el establecimiento de la demo y aborta si está mezclado con datos reales; ver [demo/README.md](../demo/README.md). Sacarlo al terminar.
- `CORS_ORIGINS` (solo `backend-api`): URLs de su frontend en producción (ej. `https://vigia-frontend.up.railway.app`).
- `TZ`: `America/Argentina/Buenos_Aires`
- `GOOGLE_CLIENT_ID` y `GOOGLE_CLIENT_SECRET` (solo `backend-api`): credenciales del cliente OAuth de Google para el login con SSO, de Google Cloud Console > APIs y servicios > Credenciales. **Son obligatorias**: el `application.yaml` no trae valores por defecto y la API no levanta sin ellas.
- `GOOGLE_CALENDAR_CLIENT_ID`, `GOOGLE_CALENDAR_CLIENT_SECRET`, `GOOGLE_CALENDAR_REDIRECT_URI` y `GOOGLE_TOKEN_KEY` (solo `backend-api`): conexión con Google Calendar. Son opcionales: si falta alguna, la API levanta igual y el calendario no muestra la tarjeta de Google. El cliente OAuth va en un proyecto de Google Cloud distinto del que usa el login; la URI de redirección es la ruta `/calendario/google` del frontend (ej. `https://vigia-frontend.up.railway.app/calendario/google`) y tiene que estar cargada igual en ese cliente. `GOOGLE_TOKEN_KEY` cifra los tokens guardados: generar una distinta por entorno con `openssl rand -base64 32`; al cambiarla, todos los usuarios tienen que reconectar.
- `JWT_SECRET` (solo `backend-api`): secreto con el que se firman los JWT. **Es obligatorio** y debe tener al menos 32 caracteres: la API no levanta sin él. Generar uno distinto por entorno con `openssl rand -base64 48`; al cambiarlo se invalidan las sesiones abiertas.

> **Datos iniciales de producción:** la base de prod se puebla a mano con `infra/prod/seed_prod.sql` (y se limpia con `infra/prod/wipe_prod.sql`). Ver `infra/prod/README.md`.

**Microservicios de Machine Learning (Usados por el Backend Worker):**
Asegúrese de configurar las URLs apuntando a la red interna de Railway.
- `ML_CELO_URL`: URL interna del servicio (ej. `http://ml-celo.railway.internal:8001`)
- `ML_SALUD_URL`: URL interna del servicio (ej. `http://ml-salud.railway.internal:8002`)
- `ML_GEO_URL` (worker y `backend-api`): URL interna del servicio (ej. `http://ml-geo.railway.internal:8003`)

#### 4. Servidor de Correos (SMTP)
Solo en `backend-api`. Para el envío de alertas reales en producción, configure un proveedor SMTP (SendGrid, AWS SES, Resend, Gmail, etc.):
- `MAIL_HOST`: Host del proveedor (ej. `smtp.sendgrid.net`).
- `MAIL_PORT`: Puerto SMTP (ej. `587`).
- `MAIL_USER`: Usuario SMTP.
- `MAIL_PASSWORD`: Contraseña o API Key SMTP.
