package dev.vigia.backend.controller;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import dev.vigia.backend.dto.EventoRequest;
import dev.vigia.backend.dto.EventoResponse;
import dev.vigia.backend.exception.GlobalExceptionHandler;
import dev.vigia.backend.service.EventoService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * Calendario compartido del establecimiento. Los 400 por reglas y los 403 los traduce GlobalExceptionHandler; los
 * demás errores, CalendarioExceptionHandler.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class EventoController {

    private final EventoService eventoService;

    /**
     * GET /api/v1/establecimientos/{id}/eventos?desde&hasta: los eventos del período, extremos incluidos, por fecha y
     * hora. En cada día van primero los de todo el día.
     *
     * @return 400 si el período es inválido o pasa de 366 días; 403 si no es miembro del establecimiento
     */
    @GetMapping("/establecimientos/{id}/eventos")
    @PreAuthorize("hasRole('PRODUCTOR') or hasRole('VETERINARIO') or hasRole('CAMPERO')")
    public List<EventoResponse> listar(@PathVariable("id") Long establecimientoId,
            @RequestParam("desde") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam("hasta") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            Authentication authentication) {
        return eventoService.listar(establecimientoId, desde, hasta, authentication.getName());
    }

    /**
     * POST /api/v1/establecimientos/{id}/eventos
     *
     * @return 201 con el evento, 400 si hay datos inválidos o el establecimiento ya tiene 1000 eventos de hoy en
     *         adelante, 403 si no es miembro del establecimiento
     */
    @PostMapping("/establecimientos/{id}/eventos")
    @PreAuthorize("hasRole('PRODUCTOR') or hasRole('VETERINARIO') or hasRole('CAMPERO')")
    @ResponseStatus(HttpStatus.CREATED)
    public EventoResponse crear(@PathVariable("id") Long establecimientoId,
            @Valid @RequestBody EventoRequest request, Authentication authentication) {
        return eventoService.crear(establecimientoId, request, authentication.getName());
    }

    /**
     * PUT /api/v1/eventos/{id}: lo edita quien lo creó o un productor del establecimiento. Pasar uno de antes a hoy o
     * después tiene el mismo tope que el alta.
     *
     * @return 200 con el evento, 400 si hay datos inválidos o falta la versión, 403 si no lo puede editar, 404 si no
     *         existe, 409 si otro lo cambió después de la versión enviada
     */
    @PutMapping("/eventos/{id}")
    @PreAuthorize("hasRole('PRODUCTOR') or hasRole('VETERINARIO') or hasRole('CAMPERO')")
    public EventoResponse editar(@PathVariable("id") Long eventoId, @Valid @RequestBody EventoRequest request,
            Authentication authentication) {
        return eventoService.editar(eventoId, request, authentication.getName());
    }

    /**
     * DELETE /api/v1/eventos/{id}: lo borra quien lo creó o un productor del establecimiento.
     *
     * @return 204, 403 si no lo puede borrar, 404 si no existe, 409 si otro lo cambió o borró en ese instante
     */
    @DeleteMapping("/eventos/{id}")
    @PreAuthorize("hasRole('PRODUCTOR') or hasRole('VETERINARIO') or hasRole('CAMPERO')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void eliminar(@PathVariable("id") Long eventoId, Authentication authentication) {
        eventoService.eliminar(eventoId, authentication.getName());
    }

    /** La versión enviada quedó vieja, o la detectó @Version porque otro cambió o borró el evento a la vez. */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<Map<String, Object>> conflicto() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(GlobalExceptionHandler.errorBody(HttpStatus.CONFLICT,
                "Otra persona modificó o borró este evento. Actualizá el calendario y volvé a intentar"));
    }
}
