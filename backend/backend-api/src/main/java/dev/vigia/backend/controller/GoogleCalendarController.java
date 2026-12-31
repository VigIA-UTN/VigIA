package dev.vigia.backend.controller;

import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import dev.vigia.backend.dto.GoogleAutorizacionResponse;
import dev.vigia.backend.dto.GoogleCalendarEstadoResponse;
import dev.vigia.backend.dto.GoogleConexionRequest;
import dev.vigia.backend.dto.GoogleDesconexionResponse;
import dev.vigia.backend.dto.GoogleEventoResponse;
import dev.vigia.backend.dto.GooglePreferenciasRequest;
import dev.vigia.backend.dto.GooglePreferenciasResponse;
import dev.vigia.backend.service.GoogleCalendarService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * La conexión del usuario con su propio Google Calendar. Ningún endpoint recibe un usuario: sale del JWT.
 * <p>
 * Sin la configuración de Google, el GET responde NO_DISPONIBLE y los demás 503. Si Google falla, 502.
 */
@RestController
@RequestMapping("/api/v1/google-calendar")
@PreAuthorize("hasRole('PRODUCTOR') or hasRole('VETERINARIO') or hasRole('CAMPERO')")
@RequiredArgsConstructor
public class GoogleCalendarController {

    private final GoogleCalendarService googleCalendarService;

    /** GET /api/v1/google-calendar: el estado de la conexión. No llama a Google. */
    @GetMapping
    public GoogleCalendarEstadoResponse estado(Authentication authentication) {
        return googleCalendarService.estado(authentication.getName());
    }

    /** POST /api/v1/google-calendar/autorizacion: la página de Google para conectar o reconectar, válida 10 minutos. */
    @PostMapping("/autorizacion")
    public GoogleAutorizacionResponse autorizacion(Authentication authentication) {
        return googleCalendarService.autorizacion(authentication.getName());
    }

    /**
     * POST /api/v1/google-calendar/conexion: termina la conexión con lo que Google agregó a la URL de vuelta. El código
     * sirve una sola vez.
     *
     * @return 400 si el state no es de este usuario o venció, si el código ya se usó o si el usuario no dio el permiso
     *         para crear el calendario; 409 si ya tiene conectada otra cuenta de Google
     */
    @PostMapping("/conexion")
    public GoogleCalendarEstadoResponse conectar(@Valid @RequestBody GoogleConexionRequest request,
            Authentication authentication) {
        return googleCalendarService.conectar(request, authentication.getName());
    }

    /**
     * PATCH /api/v1/google-calendar: enviar los eventos a Google y ver los personales.
     *
     * @return el estado y, si falta el permiso de lectura, la página de Google para darlo; 409 si no hay conexión
     */
    @PatchMapping
    public GooglePreferenciasResponse cambiarPreferencias(@RequestBody GooglePreferenciasRequest request,
            Authentication authentication) {
        return googleCalendarService.cambiarPreferencias(request, authentication.getName());
    }

    /** DELETE /api/v1/google-calendar: desconecta aunque Google falle, y dice si pudo borrar los calendarios. */
    @DeleteMapping
    public GoogleDesconexionResponse desconectar(Authentication authentication) {
        return googleCalendarService.desconectar(authentication.getName());
    }

    /**
     * GET /api/v1/google-calendar/eventos?desde&hasta: los eventos personales, leídos de Google en el momento.
     *
     * @return 400 si el período es inválido o pasa de 366 días; 409 si Google ya no acepta el permiso
     */
    @GetMapping("/eventos")
    public ResponseEntity<List<GoogleEventoResponse>> eventos(
            @RequestParam("desde") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam("hasta") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            Authentication authentication) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(googleCalendarService.eventosPersonales(desde, hasta, authentication.getName()));
    }
}
