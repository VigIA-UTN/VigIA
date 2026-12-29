# VigIA - Microservicio de Detección de Celo

Microservicio desarrollado en **Python (FastAPI)** que expone un endpoint de inferencia para detectar celo en ganado bovino.

## Funcionamiento

El microservicio recibe una serie temporal de 24 horas de datos de telemetría de un animal (estado de movimiento, distancia calculada entre coordenadas). Utiliza un modelo neuronal (LSTM) previamente entrenado para predecir si el patrón de movimiento corresponde a un estado de celo, el cual se caracteriza por un aumento drástico y sostenido de la actividad.

### Endpoint Principal
`POST /api/internal/ml/celo/predict`

**Payload esperado:** Una lista de objetos de telemetría.
**Respuesta:** Booleano indicando `evento_celo`, nivel de `confianza_modelo` y la `ventana_optima_horas` para la inseminación.

### Endpoint por lotes
`POST /api/internal/ml/celo/predict/lote`: lo mismo que `/predict` para varias ventanas, en una sola pasada de la LSTM. Es lo que usa el job de celo, un chunk por llamada.

**Payload:** `{"items": [{"id": 12, "serie": [ ...288 puntos... ]}, ...]}`, de 1 a 200 ítems. Sin ítems, con más de 200 o con un ítem sin `id` responde 422.

**Respuesta:** `{"resultados": [{"id": 12, "evento_celo": false, "confianza_modelo": 0.18, "ventana_optima_horas": 0, "error": null}, ...]}`, en el orden del request.
- **Un ítem con datos inválidos** (otro largo que 288, valores fuera de rango) vuelve con `error` y los demás campos en `null`; el resto se evalúa igual.
- **Una falla del servicio** (modelo sin cargar, error al predecir) responde 503 por todo el lote.

## Desarrollo y Pruebas Locales

1. Instalar dependencias:
```bash
pip install -r requirements.txt
```

2. Ejecutar el servidor:
```bash
uvicorn app.main:app --reload --port 8001
```

### Ejecutar Tests
El proyecto cuenta con una suite de pruebas (usando `pytest`) que valida los contratos de solicitud/respuesta y el manejo de errores (incluyendo mocks del modelo de TensorFlow para ejecución rápida en CI).

```bash
pytest tests/ -v
```

## Dependencias
- FastAPI & Uvicorn
- TensorFlow (solo para inferencia del modelo exportado `.keras`)
- NumPy & Pandas
- Pytest (Testing)
