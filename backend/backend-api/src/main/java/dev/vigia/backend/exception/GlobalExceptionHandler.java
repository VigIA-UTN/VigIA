package dev.vigia.backend.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;

import java.time.Instant;
import java.util.Map;

/**
 * Manejador global de excepciones HTTP.
 * Convierte excepciones de dominio en respuestas HTTP consistentes.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * Argumentos inválidos (rangos, enums desconocidos, etc.) → 400 Bad Request.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(errorBody(HttpStatus.BAD_REQUEST, ex.getMessage()));
    }

    /**
     * Acceso no autorizado a un recurso → 403 Forbidden.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(errorBody(HttpStatus.FORBIDDEN, ex.getMessage()));
    }

    /**
     * La alerta ya fue procesada por otro usuario → 409 Conflict.
     */
    @ExceptionHandler(AlertaYaProcesadaException.class)
    public ResponseEntity<Map<String, Object>> handleAlertaYaProcesada(AlertaYaProcesadaException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(errorBody(HttpStatus.CONFLICT, ex.getMessage()));
    }

    /**
     * El cliente de un stream SSE se desconectó: la respuesta ya no se puede escribir, así que no hay
     * nada que devolver. Sin este handler Spring loguea un WARN por cada pestaña cerrada.
     */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleClienteDesconectado(AsyncRequestNotUsableException ex) {
        // Nada que responder.
    }

    /** El cuerpo de error común; público para los controllers que traducen errores propios. */
    public static Map<String, Object> errorBody(HttpStatus status, String message) {
        return Map.of(
                "timestamp", Instant.now().toString(),
                "status", status.value(),
                "error", status.getReasonPhrase(),
                "message", message != null ? message : "Error inesperado"
        );
    }
}
