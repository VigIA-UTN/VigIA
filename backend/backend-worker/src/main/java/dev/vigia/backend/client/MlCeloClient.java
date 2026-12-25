package dev.vigia.backend.client;

import dev.vigia.backend.dto.ml.CeloPredictLoteRequestDTO;
import dev.vigia.backend.dto.ml.CeloPredictLoteResponseDTO;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Cliente de ml-celo. Circuit breaker y reintentos envuelven solo la llamada
 * HTTP; si persiste el fallo (timeout, 5xx, circuito abierto) lanza {@link MlServicioDegradadoException}.
 */
@Slf4j
@Component
public class MlCeloClient {

    private final RestClient restClient;

    @Autowired
    public MlCeloClient(@Value("${vigia.ml.celo-url}") String celoUrl,
            @Value("${vigia.ml.celo-timeout-ms}") long timeoutMs, RestClient.Builder restClientBuilder) {
        this(MlClientes.construir(restClientBuilder, celoUrl, timeoutMs));
    }

    /** Para tests: recibe un RestClient ya configurado (p. ej. atado a MockRestServiceServer). */
    public MlCeloClient(RestClient restClient) {
        this.restClient = restClient;
    }

    /** Varias ventanas en una llamada (ver CeloDetectorStrategyImpl.evaluarLote). */
    @CircuitBreaker(name = "celoML")
    @Retry(name = "celoML", fallbackMethod = "fallbackPredictLote")
    @SuppressWarnings("null")
    public CeloPredictLoteResponseDTO predictLote(CeloPredictLoteRequestDTO request, String correlationId) {
        log.info("Llamando a microservicio de celo (predict/lote, {} ítems) con correlationId: {}",
                request.getItems().size(), correlationId);
        return restClient.post()
                .uri("/api/internal/ml/celo/predict/lote")
                .header("X-Correlation-ID", correlationId)
                .body(request)
                .retrieve()
                .body(CeloPredictLoteResponseDTO.class);
    }

    public CeloPredictLoteResponseDTO fallbackPredictLote(CeloPredictLoteRequestDTO request, String correlationId,
            Throwable t) {
        throw MlClientes.errorDeServicio("ml-celo", correlationId, t);
    }
}
