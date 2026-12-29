package dev.vigia.backend.client;

import dev.vigia.backend.dto.ml.PerfilCalibracionRequestDTO;
import dev.vigia.backend.dto.ml.PerfilCalibracionResponseDTO;
import dev.vigia.backend.dto.ml.SaludPredictLoteRequestDTO;
import dev.vigia.backend.dto.ml.SaludPredictLoteResponseDTO;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Cliente de ml-salud (cálculo de perfil de referencia y predicción por lotes). Circuit
 * breaker y reintentos envuelven solo cada llamada HTTP; si persiste el fallo (timeout, 5xx, circuito abierto)
 * lanza {@link MlServicioDegradadoException}.
 */
@Slf4j
@Component
public class MlSaludClient {

    private final RestClient restClient;

    @Autowired
    public MlSaludClient(@Value("${vigia.ml.salud-url}") String saludUrl,
            @Value("${vigia.ml.salud-timeout-ms}") long timeoutMs, RestClient.Builder restClientBuilder) {
        this(MlClientes.construir(restClientBuilder, saludUrl, timeoutMs));
    }

    /** Para tests: recibe un RestClient ya configurado (p. ej. atado a MockRestServiceServer). */
    public MlSaludClient(RestClient restClient) {
        this.restClient = restClient;
    }

    /** Varias ventanas en una llamada (ver SaludDetectorStrategyImpl.evaluarLote). Misma resiliencia que calcularPerfil. */
    @CircuitBreaker(name = "saludML")
    @Retry(name = "saludML", fallbackMethod = "fallbackPredictLote")
    @SuppressWarnings("null")
    public SaludPredictLoteResponseDTO predictLote(SaludPredictLoteRequestDTO request, String correlationId) {
        log.info("Llamando a microservicio de salud (predict/lote, {} ítems) con correlationId: {}",
                request.getItems().size(), correlationId);
        return restClient.post()
                .uri("/api/internal/ml/salud/predict/lote")
                .header("X-Correlation-ID", correlationId)
                .body(request)
                .retrieve()
                .body(SaludPredictLoteResponseDTO.class);
    }

    @CircuitBreaker(name = "saludML")
    @Retry(name = "saludML", fallbackMethod = "fallbackPerfil")
    @SuppressWarnings("null")
    public PerfilCalibracionResponseDTO calcularPerfil(PerfilCalibracionRequestDTO request, String correlationId) {
        return restClient.post()
                .uri("/api/internal/ml/salud/perfil")
                .header("X-Correlation-ID", correlationId)
                .body(request)
                .retrieve()
                .body(PerfilCalibracionResponseDTO.class);
    }

    public SaludPredictLoteResponseDTO fallbackPredictLote(SaludPredictLoteRequestDTO request, String correlationId,
            Throwable t) {
        throw MlClientes.errorDeServicio("ml-salud", correlationId, t);
    }

    public PerfilCalibracionResponseDTO fallbackPerfil(PerfilCalibracionRequestDTO request, String correlationId,
            Throwable t) {
        throw MlClientes.errorDeServicio("ml-salud", correlationId, t);
    }
}
