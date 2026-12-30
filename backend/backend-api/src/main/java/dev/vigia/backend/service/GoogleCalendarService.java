package dev.vigia.backend.service;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import dev.vigia.backend.client.GoogleCalendarClient;
import dev.vigia.backend.client.GoogleCalendarClient.Autorizacion;
import dev.vigia.backend.config.GoogleCalendarProperties;
import dev.vigia.backend.dto.GoogleAutorizacionResponse;
import dev.vigia.backend.dto.GoogleCalendarEstadoResponse;
import dev.vigia.backend.dto.GoogleCalendarEstadoResponse.Estado;
import dev.vigia.backend.dto.GoogleConexionRequest;
import dev.vigia.backend.dto.GoogleDesconexionResponse;
import dev.vigia.backend.dto.GoogleEventoResponse;
import dev.vigia.backend.dto.GooglePreferenciasRequest;
import dev.vigia.backend.dto.GooglePreferenciasResponse;
import dev.vigia.backend.exception.GoogleCalendarException;
import dev.vigia.backend.model.EstadoGoogleConexion;
import dev.vigia.backend.model.GoogleConexion;
import dev.vigia.backend.model.Usuario;
import dev.vigia.backend.repository.GoogleConexionRepository;
import dev.vigia.backend.repository.GoogleSincronizacionRepository;
import dev.vigia.backend.repository.UsuarioRepository;
import dev.vigia.backend.security.CifradorTokenGoogle;
import dev.vigia.backend.security.JwtUtil;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * La conexión de cada usuario con su Google Calendar y la lectura de sus eventos personales, que no se guardan ni se
 * loguean. El usuario sale siempre del JWT.
 * <p>
 * Sin @Transactional en la clase: una llamada a Google dentro de una transacción retendría una conexión del pool hasta
 * que Google conteste.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GoogleCalendarService {

    private static final String PROPOSITO_STATE = "google-calendar";
    private static final Duration VIGENCIA_STATE = Duration.ofMinutes(10);
    private static final String STATE_USUARIO = "usuario";
    private static final String STATE_LECTURA = "lectura";

    private final GoogleCalendarProperties propiedades;
    private final GoogleCalendarClient google;
    private final CifradorTokenGoogle cifrador;
    private final JwtUtil jwtUtil;
    private final GoogleConexionRepository conexionRepository;
    private final GoogleSincronizacionRepository sincronizacionRepository;
    private final UsuarioRepository usuarioRepository;

    public GoogleCalendarEstadoResponse estado(String email) {
        if (!propiedades.completas()) {
            return GoogleCalendarEstadoResponse.sinConexion(Estado.NO_DISPONIBLE);
        }
        return conexionRepository.findById(idUsuario(email))
                .map(GoogleCalendarService::aResponse)
                .orElse(GoogleCalendarEstadoResponse.sinConexion(Estado.DESCONECTADO));
    }

    /** Para conectar o reconectar. Pide el permiso de lectura solo a quien ya había elegido ver sus eventos. */
    public GoogleAutorizacionResponse autorizacion(String email) {
        exigirDisponible();
        Long usuarioId = idUsuario(email);
        GoogleConexion conexion = conexionRepository.findById(usuarioId).orElse(null);
        return new GoogleAutorizacionResponse(
                urlAutorizacion(usuarioId, conexion, conexion != null && conexion.isLecturaActiva()));
    }

    /** Guarda la conexión con lo que Google mandó de vuelta. */
    public GoogleCalendarEstadoResponse conectar(GoogleConexionRequest request, String email) {
        exigirDisponible();
        Long usuarioId = idUsuario(email);
        // El state dice quién empezó la conexión. Sin este control, alguien podría mandarle su propio enlace a otro: la
        // víctima autoriza, y sus eventos personales aparecen en la cuenta de VigIA del atacante. Al revés, una víctima
        // podría quedar conectada al Google del atacante, que recibiría los eventos de su establecimiento.
        Claims state = jwtUtil.leerTokenDeProposito(request.state(), PROPOSITO_STATE)
                .filter(datos -> usuarioId.equals(datos.get(STATE_USUARIO, Long.class)))
                .orElseThrow(() -> new IllegalArgumentException(
                        "El enlace de Google venció o no es tuyo. Volvé a conectar desde el calendario"));

        Autorizacion autorizacion = canjear(request.code());
        if (!autorizacion.calendario()) {
            throw new IllegalArgumentException("Falta el permiso para crear el calendario de VigIA en tu cuenta. "
                    + "Volvé a conectar y dejalo marcado en la pantalla de Google");
        }
        if (autorizacion.refreshToken() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Google no dio un acceso permanente. Quitá a "
                    + "VigIA de las conexiones de tu cuenta de Google y volvé a conectar");
        }

        GoogleConexion conexion = conexionRepository.findById(usuarioId).orElseGet(() -> nuevaConexion(usuarioId));
        if (conexion.getGoogleEmail() != null && !conexion.getGoogleEmail().equalsIgnoreCase(autorizacion.email())) {
            // Los calendarios ya creados están en la otra cuenta.
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya conectaste la cuenta "
                    + conexion.getGoogleEmail() + ". Para usar otra, primero desconectala");
        }
        conexion.setGoogleEmail(autorizacion.email());
        conexion.setRefreshTokenCifrado(cifrador.cifrar(autorizacion.refreshToken()));
        conexion.setEstado(EstadoGoogleConexion.CONECTADA);
        conexion.setLecturaPermitida(autorizacion.lectura());
        // Google devuelve también los permisos dados antes: tenerlo no quiere decir que el usuario quiera leer ahora.
        conexion.setLecturaActiva(autorizacion.lectura() && state.get(STATE_LECTURA, Boolean.class));
        conexion.setIntentos(0);
        conexion.setProximoIntento(null);
        return aResponse(conexionRepository.save(conexion));
    }

    private Autorizacion canjear(String code) {
        try {
            return google.canjearCodigo(code);
        } catch (GoogleCalendarException e) {
            if (e.esPermisoVencido()) {
                throw new IllegalArgumentException("El código de Google venció o ya se usó. Volvé a conectar");
            }
            throw e;
        }
    }

    private static GoogleConexion nuevaConexion(Long usuarioId) {
        GoogleConexion conexion = new GoogleConexion();
        conexion.setUsuarioId(usuarioId);
        conexion.setEnvioActivo(true);
        return conexion;
    }

    /** Las dos casillas. Prender la lectura sin el permiso no la prende: devuelve adónde ir a darlo. */
    @Transactional
    public GooglePreferenciasResponse cambiarPreferencias(GooglePreferenciasRequest request, String email) {
        exigirDisponible();
        Long usuarioId = idUsuario(email);
        GoogleConexion conexion = conexionRepository.findById(usuarioId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Primero conectá tu cuenta de Google"));
        if (request.envioActivo() != null) {
            if (request.envioActivo() && !conexion.isEnvioActivo() && conexion.getIntentos() > 0) {
                // Venía esperando un reintento: quien lo vuelve a prender no tiene por qué esperar.
                conexion.setIntentos(0);
                conexion.setProximoIntento(null);
            }
            conexion.setEnvioActivo(request.envioActivo());
        }
        boolean faltaPermiso = Boolean.TRUE.equals(request.lecturaActiva()) && !conexion.isLecturaPermitida();
        if (request.lecturaActiva() != null && !faltaPermiso) {
            conexion.setLecturaActiva(request.lecturaActiva());
        }
        return new GooglePreferenciasResponse(aResponse(conexion),
                faltaPermiso ? urlAutorizacion(usuarioId, conexion, true) : null);
    }

    /**
     * Borra de Google los calendarios de VigIA, revoca el permiso y olvida la conexión. Lo último pasa aunque Google
     * falle.
     */
    public GoogleDesconexionResponse desconectar(String email) {
        exigirDisponible();
        Long usuarioId = idUsuario(email);
        GoogleConexion conexion = conexionRepository.findById(usuarioId).orElse(null);
        if (conexion == null) {
            return new GoogleDesconexionResponse(true);
        }
        // Antes de leer qué calendarios hay: si no, la sincronización podría crear otro mientras se borran estos.
        sincronizacionRepository.interrumpir(usuarioId);
        boolean eliminados = eliminarCalendarios(conexion);
        cifrador.descifrar(conexion.getRefreshTokenCifrado())
                .ifPresent(token -> intentar(usuarioId, () -> google.revocar(token)));
        // Los calendarios y los eventos copiados se van en cascada. InBatch: si otro pedido ya la borró, no falla.
        conexionRepository.deleteAllByIdInBatch(List.of(usuarioId));
        return new GoogleDesconexionResponse(eliminados);
    }

    private boolean eliminarCalendarios(GoogleConexion conexion) {
        Long usuarioId = conexion.getUsuarioId();
        List<String> calendarios = sincronizacionRepository.calendarios(usuarioId);
        if (calendarios.isEmpty()) {
            return true;
        }
        String accessToken;
        try {
            accessToken = accessToken(conexion);
        } catch (GoogleCalendarException e) {
            avisar(usuarioId, e);
            return false;
        }
        boolean todos = true;
        for (String calendarId : calendarios) {
            // Si uno falla, los demás se borran igual.
            todos &= intentar(usuarioId, () -> google.eliminarCalendario(accessToken, calendarId));
        }
        return todos;
    }

    private static boolean intentar(Long usuarioId, Runnable llamada) {
        try {
            llamada.run();
            return true;
        } catch (GoogleCalendarException e) {
            avisar(usuarioId, e);
            return false;
        }
    }

    private static void avisar(Long usuarioId, GoogleCalendarException e) {
        log.warn("Desconexión del usuario {}: {}", usuarioId, e.getMessage());
    }

    /** Los eventos personales del usuario en el período, extremos incluidos. Vacío si no eligió verlos. */
    public List<GoogleEventoResponse> eventosPersonales(LocalDate desde, LocalDate hasta, String email) {
        exigirDisponible();
        EventoService.validarPeriodo(desde, hasta);
        Optional<GoogleConexion> conexion = conexionRepository.findById(idUsuario(email))
                .filter(GoogleConexion::isLecturaActiva);
        if (conexion.isEmpty()) {
            return List.of();
        }
        return google.eventosPersonales(accessToken(conexion.get()), desde, hasta);
    }

    /**
     * Un access token para llamar a Google en nombre del usuario. Si Google ya no acepta el permiso (o el token
     * guardado no se puede descifrar), lo borra, deja la conexión en RECONECTAR y lanza una excepción con
     * {@link GoogleCalendarException#esPermisoVencido()}. No llamarlo dentro de una transacción.
     */
    public String accessToken(GoogleConexion conexion) {
        try {
            return google.renovarAccessToken(cifrador.descifrar(conexion.getRefreshTokenCifrado())
                    .orElseThrow(() -> new GoogleCalendarException("la lectura del token guardado", null,
                            GoogleCalendarException.INVALID_GRANT)));
        } catch (GoogleCalendarException e) {
            if (e.esPermisoVencido()) {
                conexionRepository.marcarReconectar(conexion.getUsuarioId(), conexion.getRefreshTokenCifrado());
            }
            throw e;
        }
    }

    // ── Apoyo ────────────────────────────────────────────────────────────────

    private String urlAutorizacion(Long usuarioId, GoogleConexion conexion, boolean conLectura) {
        String state = jwtUtil.generarTokenDeProposito(PROPOSITO_STATE,
                Map.of(STATE_USUARIO, usuarioId, STATE_LECTURA, conLectura), VIGENCIA_STATE);
        return google.urlAutorizacion(state, conLectura, conexion == null ? null : conexion.getGoogleEmail());
    }

    private void exigirDisponible() {
        if (!propiedades.completas()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "La conexión con Google Calendar no está disponible");
        }
    }

    private Long idUsuario(String email) {
        return usuarioRepository.findByEmail(email).map(Usuario::getId)
                .orElseThrow(() -> new AccessDeniedException("Usuario no encontrado"));
    }

    private static GoogleCalendarEstadoResponse aResponse(GoogleConexion conexion) {
        return new GoogleCalendarEstadoResponse(
                conexion.getEstado() == EstadoGoogleConexion.CONECTADA ? Estado.CONECTADO : Estado.RECONECTAR,
                conexion.getGoogleEmail(), conexion.isEnvioActivo(), conexion.isLecturaActiva());
    }
}
