# pyrefly: ignore [missing-import]
import pytest
# pyrefly: ignore [missing-import]
from fastapi.testclient import TestClient
from unittest.mock import patch, MagicMock
import sys
import os
# pyrefly: ignore [missing-import]
import numpy as np

# Añadir el directorio app al PYTHONPATH
sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), '..')))

from app.main import app

# Cliente de pruebas
client = TestClient(app)

@pytest.fixture(autouse=True)
def mock_dependencies():
    """
    Mockea el modelo y el scaler de normalización para evitar necesitar
    TensorFlow y el modelo real durante los tests.
    """
    mock_scaler = MagicMock()

    # Simula StandardScaler.transform: mismo comportamiento que el scaler
    # real usado en train_multiseed.py, con mean=[0,0] y std=[1,1] (no-op),
    # para que los tests sigan razonando en términos de moveState "crudo".
    def transform_mock(X_flat):
        return X_flat

    mock_scaler.transform.side_effect = transform_mock

    with patch("app.main.model") as mock_model, \
         patch("app.main.scaler", mock_scaler):

        # Simula la predicción del modelo
        def predict_mock(X, verbose=0):
            # X_input pasó por scaler.transform (no-op en el mock).
            # X[0][0][0] corresponde al moveState del primer punto.
            val = X[0][0][0]
            if val > 5.0:
                # Alta actividad -> probabilidad de celo > 0.5
                return np.array([[0.85]])
            else:
                # Baja actividad -> probabilidad de celo <= 0.5
                return np.array([[0.20]])

        mock_model.predict_on_batch.side_effect = predict_mock
        yield mock_model

def test_health():
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json() == {"status": "ok", "service": "ml-celo", "model_loaded": True}

def serie_24h(moveState, paso=0.0):
    """Ventana de 24 hs a 5 min (288 puntos), el largo que exige ml-celo."""
    return [{"moveState": moveState, "latitud": -34.0 - i * paso, "longitud": -59.0 - i * paso}
            for i in range(288)]

def test_predict_evento_celo_true(mock_dependencies):
    # Payload válido con alta actividad (moveState = 9, el máximo del protocolo)
    payload = serie_24h(9, paso=0.001)
    response = client.post("/api/internal/ml/celo/predict", json=payload)

    assert response.status_code == 200
    data = response.json()
    assert data["evento_celo"] is True
    assert data["confianza_modelo"] == 0.85
    assert data["ventana_optima_horas"] == 12

def test_predict_evento_celo_false(mock_dependencies):
    # Payload válido con baja actividad (moveState = 1)
    payload = serie_24h(1)
    response = client.post("/api/internal/ml/celo/predict", json=payload)

    assert response.status_code == 200
    data = response.json()
    assert data["evento_celo"] is False
    assert data["confianza_modelo"] == 0.20
    assert data["ventana_optima_horas"] == 0

def test_predict_invalid_payload():
    # Payload inválido: falta campo 'moveState'
    payload = [
        {"latitud": -34.0, "longitud": -59.0}
    ]
    response = client.post("/api/internal/ml/celo/predict", json=payload)

    # 422 Unprocessable Entity provisto por FastAPI
    assert response.status_code == 422
    data = response.json()
    assert "detail" in data
    assert data["detail"][0]["type"] == "missing"
    assert data["detail"][0]["loc"] == ["body", 0, "moveState"]

def test_predict_empty_payload(mock_dependencies):
    # Payload vacío -> es un problema de los datos, no del servicio: 422
    payload = []
    response = client.post("/api/internal/ml/celo/predict", json=payload)

    assert response.status_code == 422
    data = response.json()

    # Formato de error estándar verificado
    assert data["error"] == "Payload Invalido"
    assert "serie: debe tener exactamente 288 puntos" in data["mensaje"]
    assert "trace_id" in data


# ---------------------------------------------------------------------------
# /predict/lote
# ---------------------------------------------------------------------------

LOTE = "/api/internal/ml/celo/predict/lote"


def por_fila(X):
    """Como predict_mock, pero una probabilidad por ventana del lote."""
    return np.array([[0.85] if ventana[0][0] > 5.0 else [0.20] for ventana in X])


def test_lote_una_sola_pasada_y_un_resultado_por_item(mock_dependencies):
    mock_dependencies.predict_on_batch.side_effect = por_fila
    items = [{"id": 7, "serie": serie_24h(9, paso=0.001)}, {"id": 3, "serie": serie_24h(1)}]

    response = client.post(LOTE, json={"items": items})

    assert response.status_code == 200
    assert response.json() == {"resultados": [
        {"id": 7, "evento_celo": True, "confianza_modelo": 0.85, "ventana_optima_horas": 12, "error": None},
        {"id": 3, "evento_celo": False, "confianza_modelo": 0.20, "ventana_optima_horas": 0, "error": None},
    ]}
    assert mock_dependencies.predict_on_batch.call_count == 1
    assert mock_dependencies.predict_on_batch.call_args[0][0].shape == (2, 288, 2)


def test_lote_mixto_el_item_malo_vuelve_con_error_y_el_resto_se_evalua(mock_dependencies):
    mock_dependencies.predict_on_batch.side_effect = por_fila
    corta = serie_24h(1)[:100]
    fuera_de_rango = serie_24h(1)
    fuera_de_rango[5] = {"moveState": 12, "latitud": -34.0, "longitud": -59.0}
    items = [{"id": 1, "serie": corta}, {"id": 2, "serie": serie_24h(9)}, {"id": 3, "serie": fuera_de_rango}]

    response = client.post(LOTE, json={"items": items})

    assert response.status_code == 200
    resultados = response.json()["resultados"]
    assert [r["id"] for r in resultados] == [1, 2, 3]
    assert "288 puntos" in resultados[0]["error"] and resultados[0]["evento_celo"] is None
    assert resultados[1]["error"] is None and resultados[1]["evento_celo"] is True
    assert resultados[2]["error"].startswith("serie.5.moveState")
    assert mock_dependencies.predict_on_batch.call_args[0][0].shape == (1, 288, 2)


def test_lote_todos_invalidos_no_llama_al_modelo(mock_dependencies):
    response = client.post(LOTE, json={"items": [{"id": 1, "serie": []}]})

    assert response.status_code == 200
    assert "288 puntos" in response.json()["resultados"][0]["error"]
    mock_dependencies.predict_on_batch.assert_not_called()


@pytest.mark.parametrize("body", [
    {"items": []},
    {"items": [{"id": i, "serie": []} for i in range(201)]},
    {"items": [{"serie": []}]},
    [],
])
def test_lote_vacio_excedido_o_sin_id_responde_422(body):
    assert client.post(LOTE, json=body).status_code == 422


def test_lote_sin_modelo_responde_503():
    with patch("app.main.model", None):
        response = client.post(LOTE, json={"items": [{"id": 1, "serie": serie_24h(1)}]})
    assert response.status_code == 503


def test_lote_falla_del_modelo_responde_503(mock_dependencies):
    mock_dependencies.predict_on_batch.side_effect = RuntimeError("fallo de inferencia")
    response = client.post(LOTE, json={"items": [{"id": 1, "serie": serie_24h(1)}]})
    assert response.status_code == 503
    assert "fallo de inferencia" in response.json()["mensaje"]
