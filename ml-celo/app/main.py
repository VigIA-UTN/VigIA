"""
Microservicio de Detección de Celo
Evalúa el aumento sostenido de actividad motora para diagnosticar
el inicio de un evento reproductivo 
"""

# pyrefly: ignore [missing-import]
from fastapi import FastAPI
# pyrefly: ignore [missing-import]
from fastapi.responses import JSONResponse
# pyrefly: ignore [missing-import]
from pydantic import BaseModel, Field, TypeAdapter, ValidationError
from typing import Any, List, Optional, Tuple
import math
import os
# pyrefly: ignore [missing-import]
import numpy as np
# pyrefly: ignore [missing-import]
import joblib
from pathlib import Path
from contextlib import asynccontextmanager

from .correlacion import get_logger, instalar_middleware
from .errores import instalar_handlers, respuesta_error

try:
    import tensorflow as tf
except ImportError:
    tf = None

model = None
scaler = None

log = get_logger("ml-celo")

# Debe coincidir con la escala usada en generate_dataset.py / train_baseline_rnn.py
DIST_SCALE_FACTOR = 100000

# La LSTM se entrenó solo con ventanas de 24hs a 5 min (train_multiseed.py
# descarta los días que no tienen exactamente 288 puntos): otro largo es una
# entrada que el modelo nunca vio. El backend arma la ventana (VentanaTelemetria).
SAMPLES_PER_DAY = 288

# Umbral de decisión sobre la probabilidad del modelo (P(celo) > CELO_THRESHOLD).
# Se saca a config en lugar de hardcodear 0.5 porque, con class_weight balanceado,
# el umbral que maximiza F1 sobre la curva Precision-Recall NO es 0.5 (ver
# run_summary.json de la corrida elegida en ml-training/celo/models/.../run_summary.json,
# campo "best_threshold_f1"). Default 0.5 es un fallback conservador si no se
# configura nada; en producción se espera CELO_THRESHOLD seteado explícitamente.
CELO_THRESHOLD = float(os.getenv("CELO_THRESHOLD", "0.5"))

def calentar_modelo():
    """
    Hace una predicción descartable antes de aceptar requests. La primera llamada a
    model.predict_on_batch arma el grafo de TensorFlow (con predict() y 0,5 vCPU tardaba ~1,4 s contra ~0,6 s
    de las siguientes), y se la comía el primer request del backend, que corta a los 2 s.
    """
    try:
        model.predict_on_batch(np.zeros((1, SAMPLES_PER_DAY, 2)))
        log.info("Modelo calentado: la primera predicción ya no paga el armado del grafo.")
    except Exception as e:
        # No impide arrancar: el primer request solo vuelve a pagar el armado del grafo.
        log.warning("No se pudo calentar el modelo: %s", e)

@asynccontextmanager
async def lifespan(app: FastAPI):
    global model, scaler
    if tf is None:
        log.warning("tensorflow no está instalado. No se podrá cargar el modelo.")
    else:
        models_dir = Path(__file__).parent / "models"
        model_path = models_dir / "modelo_celo_lstm.keras"
        scaler_path = models_dir / "scaler_celo.joblib"

        if model_path.exists() and scaler_path.exists():
            model = tf.keras.models.load_model(model_path)
            scaler = joblib.load(scaler_path)
            log.info("Modelo y scaler de normalización cargados correctamente. "
                     "Umbral de decisión (CELO_THRESHOLD) = %s", CELO_THRESHOLD)
            calentar_modelo()
        else:
            log.warning("No se encontró el modelo en %s. Ejecute el script de entrenamiento primero.", models_dir)
    yield

app = FastAPI(title="VigIA - Microservicio de Detección de Celo", lifespan=lifespan)
instalar_middleware(app, log)
instalar_handlers(app, log)

class PuntoTelemetria(BaseModel):
    # 0-9, según protocolo real de la caravana Lansitec. Fuera de rango el modelo
    # recibiría un valor que nunca vio en el entrenamiento.
    moveState: int = Field(ge=0, le=9)
    # Una posición imposible (GPS roto) mete distancias enormes que el modelo
    # lee como actividad.
    latitud: float = Field(ge=-90, le=90, allow_inf_nan=False)
    longitud: float = Field(ge=-180, le=180, allow_inf_nan=False)

class PrediccionCeloResponse(BaseModel):
    evento_celo: bool
    confianza_modelo: float
    ventana_optima_horas: int

@app.get("/health")
def health():
    # Sin modelo todas las predicciones fallan con 503: el health lo refleja
    # para que el healthcheck no dé por sano un servicio que no puede predecir.
    if model is None:
        return JSONResponse(status_code=503,
                            content={"status": "degraded", "service": "ml-celo", "model_loaded": False})
    return {"status": "ok", "service": "ml-celo", "model_loaded": True}

@app.post("/api/internal/ml/celo/predict", response_model=PrediccionCeloResponse)
def predict(serie: List[PuntoTelemetria]):
    """
    Request: serie temporal de la telemetría del animal de las últimas 24 horas
    (SAMPLES_PER_DAY puntos, 1 cada 5 min).

    Es def y no async def: model.predict_on_batch bloquea, y en una corrutina frenaba el event
    loop entero (también el /health) mientras predecía. FastAPI corre los def en su
    pool de threads.
    """
    log.info("Request recibida para predicción de celo con %d puntos.", len(serie))

    # Un problema de los datos es 422 (el backend no reintenta); el 503 queda
    # para fallas del servicio, como el modelo sin cargar.
    problema = _problema_de_largo(serie)
    if problema:
        log.warning("Payload inválido: %s", problema)
        return respuesta_error(422, "Payload Invalido", problema)

    try:
        prob = _predecir([serie])[0]
        resultado = _resultado(prob)
        log.info("Inferencia exitosa: celo=%s, confianza=%.4f", resultado["evento_celo"], prob)
        return PrediccionCeloResponse(**resultado)
    except Exception as e:
        log.error("Error durante la inferencia: %s", e)
        return respuesta_error(503, "Internal Server Error", str(e))


def _problema_de_largo(serie) -> Optional[str]:
    if len(serie) != SAMPLES_PER_DAY:
        return (f"serie: debe tener exactamente {SAMPLES_PER_DAY} puntos (24 hs a 5 min); "
                f"se recibieron {len(serie)}")
    return None


def _features(serie: List[PuntoTelemetria]) -> List[List[float]]:
    features = []
    for i in range(len(serie)):
        ms = serie[i].moveState
        if i == 0:
            dist = 0.0
        else:
            lat1, lon1 = serie[i-1].latitud, serie[i-1].longitud
            lat2, lon2 = serie[i].latitud, serie[i].longitud
            # Misma escala que en generate_dataset.py / train_baseline_rnn.py:
            # sin este factor, la distancia queda ~100000 veces más chica
            # que lo que el modelo aprendió y se pierde toda la señal de
            # movimiento al normalizar.
            dist = math.sqrt((lat2 - lat1)**2 + (lon2 - lon1)**2) * DIST_SCALE_FACTOR
        features.append([float(ms), float(dist)])
    return features


def _predecir(series: List[List[PuntoTelemetria]]) -> List[float]:
    """P(celo) de cada ventana, en una sola pasada de la LSTM."""
    if model is None:
        raise ValueError("El modelo de machine learning no está cargado.")
    X_input = np.array([_features(serie) for serie in series])
    if scaler is not None:
        X_input = scaler.transform(
            X_input.reshape(-1, X_input.shape[-1])
        ).reshape(X_input.shape)
    # predict_on_batch y no predict(): predict() arma un pipeline de datos en cada
    # llamada, y con una sola ventana era casi todo el costo (~41 ms contra ~5).
    y_pred_prob = model.predict_on_batch(X_input)
    return [float(fila[0]) for fila in y_pred_prob]


def _resultado(prob: float) -> dict:
    evento = prob > CELO_THRESHOLD
    return {"evento_celo": evento, "confianza_modelo": prob, "ventana_optima_horas": 12 if evento else 0}


LOTE_MAXIMO = 200
_SERIE = TypeAdapter(List[PuntoTelemetria])


class ItemLote(BaseModel):
    id: int
    # Sin tipar a propósito: los puntos se validan por ítem (_validar_item), así un ítem con datos
    # malos vuelve con su error en vez de rechazar el lote entero con 422.
    serie: List[Any]


class PredictLoteRequest(BaseModel):
    items: List[ItemLote] = Field(min_length=1, max_length=LOTE_MAXIMO)


class ResultadoLote(BaseModel):
    id: int
    evento_celo: Optional[bool] = None
    confianza_modelo: Optional[float] = None
    ventana_optima_horas: Optional[int] = None
    error: Optional[str] = None


class PredictLoteResponse(BaseModel):
    resultados: List[ResultadoLote]


def _validar_item(item: ItemLote) -> Tuple[Optional[List[PuntoTelemetria]], Optional[str]]:
    """La serie del ítem, o el mensaje de lo que /predict habría rechazado con 422."""
    try:
        serie = _SERIE.validate_python(item.serie)
    except ValidationError as e:
        return None, "; ".join(f"serie.{'.'.join(str(p) for p in err['loc'])}: {err['msg']}" for err in e.errors())
    problema = _problema_de_largo(serie)
    return (None, problema) if problema else (serie, None)


@app.post("/api/internal/ml/celo/predict/lote", response_model=PredictLoteResponse)
def predict_lote(body: PredictLoteRequest):
    """
    Lo mismo que /predict para varias ventanas a la vez, con una sola pasada de la LSTM (~5 ms con 1 ventana,
    ~15 ms con 50): el batch de celo manda un chunk entero por request (ver tasks/plan-rendimiento-salud.md).

    Cada ítem se valida por separado: uno con datos malos vuelve con `error` (lo que en /predict sería un 422) y el
    resto se evalúa igual. Una falla del servicio (sin modelo, error al predecir) responde 503 por todo el lote, como
    /predict: el backend deja la telemetría pendiente para el próximo ciclo.
    """
    validados = [_validar_item(item) for item in body.items]
    for item, (_, error) in zip(body.items, validados):
        if error:
            log.warning("Ítem %s inválido: %s", item.id, error)
    series = [serie for serie, error in validados if error is None]
    log.info("Request de lote: %d ítems, %d inválidos.", len(body.items), len(body.items) - len(series))

    try:
        siguiente = iter(_predecir(series) if series else [])
        return PredictLoteResponse(resultados=[
            ResultadoLote(id=item.id, error=error) if error else ResultadoLote(id=item.id, **_resultado(next(siguiente)))
            for item, (_, error) in zip(body.items, validados)])
    except Exception as e:
        log.error("Error durante la inferencia del lote: %s", e)
        return respuesta_error(503, "Internal Server Error", str(e))
