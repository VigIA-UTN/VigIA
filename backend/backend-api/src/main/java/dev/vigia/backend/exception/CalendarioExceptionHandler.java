package dev.vigia.backend.exception;

import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import dev.vigia.backend.controller.EventoController;
import dev.vigia.backend.controller.GoogleCalendarController;
import lombok.extern.slf4j.Slf4j;

/**
 * Errores de los endpoints del calendario. Acá y no en GlobalExceptionHandler, para no cambiar la respuesta de los
 * demás; sin estos handlers el error sale por /error, sin mensaje. Va primero porque GlobalExceptionHandler también
 * atendería una fecha inválida, por su causa, con un mensaje en inglés.
 */
@Slf4j
@RestControllerAdvice(assignableTypes = { EventoController.class, GoogleCalendarController.class })
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CalendarioExceptionHandler {

    @ExceptionHandler
    public ResponseEntity<Map<String, Object>> datosInvalidos(MethodArgumentNotValidException ex) {
        return error(HttpStatus.BAD_REQUEST, ex.getAllErrors().stream()
                .map(DefaultMessageSourceResolvable::getDefaultMessage)
                .sorted()
                .collect(Collectors.joining(". ")));
    }

    @ExceptionHandler({ HttpMessageNotReadableException.class, MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class })
    public ResponseEntity<Map<String, Object>> formatoInvalido() {
        return error(HttpStatus.BAD_REQUEST,
                "Falta un dato o tiene un formato inválido. Las fechas van como AAAA-MM-DD y la hora como HH:MM");
    }

    @ExceptionHandler
    public ResponseEntity<Map<String, Object>> conStatus(ResponseStatusException ex) {
        return error(HttpStatus.valueOf(ex.getStatusCode().value()), ex.getReason());
    }

    @ExceptionHandler
    public ResponseEntity<Map<String, Object>> google(GoogleCalendarException ex) {
        if (ex.esPermisoVencido()) {
            return error(HttpStatus.CONFLICT, "Google ya no acepta el permiso. Volvé a conectar tu cuenta");
        }
        log.warn(ex.getMessage());
        return error(HttpStatus.BAD_GATEWAY, "Google no respondió bien. Probá de nuevo en unos minutos");
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String mensaje) {
        return ResponseEntity.status(status).body(GlobalExceptionHandler.errorBody(status, mensaje));
    }
}
