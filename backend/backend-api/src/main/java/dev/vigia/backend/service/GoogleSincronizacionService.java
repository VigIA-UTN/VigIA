package dev.vigia.backend.service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import dev.vigia.backend.client.GoogleCalendarClient;
import dev.vigia.backend.client.GoogleCalendarClient.DatosEvento;
import dev.vigia.backend.config.GoogleCalendarProperties;
import dev.vigia.backend.exception.GoogleCalendarException;
import dev.vigia.backend.model.GoogleConexion;
import dev.vigia.backend.repository.GoogleConexionRepository;
import dev.vigia.backend.repository.GoogleSincronizacionRepository;
import dev.vigia.backend.repository.GoogleSincronizacionRepository.Accion;
import dev.vigia.backend.repository.GoogleSincronizacionRepository.Tarea;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Copia los eventos de VigIA al Google Calendar de cada usuario conectado. Cada corrida compara lo que hay con lo que
 * debería haber y aplica la diferencia: así, una falla, un corte a la mitad o un cambio de membresía se arreglan en la
 * corrida siguiente, sin que nadie tenga que avisar. A los logs van solo ids y cantidades.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GoogleSincronizacionService {

    private static final String INTERVALO_MS = "${app.google-calendar.intervalo-ms:30000}";

    // Con los dos topes, una pasada termina antes que el turno de dos minutos aunque Google conteste lento.
    private static final int MAX_TAREAS = 50;
    private static final Duration MAX_DURACION = Duration.ofSeconds(60);

    private final GoogleCalendarProperties propiedades;
    private final GoogleSincronizacionRepository repositorio;
    private final GoogleConexionRepository conexionRepository;
    private final GoogleCalendarService conexiones;
    private final GoogleCalendarClient google;

    // ponytail: de a un usuario. Si una corrida empieza a tardar minutos, repartirlos en varios hilos: el turno ya
    // evita que dos tomen al mismo.
    @Scheduled(initialDelayString = INTERVALO_MS, fixedDelayString = INTERVALO_MS)
    public void sincronizar() {
        if (!propiedades.completas()) {
            return;
        }
        for (Long usuarioId : repositorio.usuariosConTareas()) {
            try {
                sincronizar(usuarioId);
            } catch (RuntimeException e) {
                // No es una falla de Google. El turno vence solo y se vuelve a probar.
                log.error("Falló la sincronización con Google del usuario {}", usuarioId, e);
            }
        }
    }

    private void sincronizar(Long usuarioId) {
        Optional<LocalDateTime> turno = repositorio.tomar(usuarioId);
        if (turno.isPresent()) {
            conexionRepository.findById(usuarioId)
                    .ifPresent(conexion -> new Pasada(conexion, turno.get()).correr());
        }
    }

    /** Lo que se hace por un usuario en una corrida. */
    @RequiredArgsConstructor
    private final class Pasada {

        private final GoogleConexion conexion;
        private final LocalDateTime turno;
        private final long limite = System.nanoTime() + MAX_DURACION.toNanos();

        /** Los calendarios creados en esta pasada, por establecimiento. */
        private final Map<Long, String> creados = new HashMap<>();
        private String accessToken;
        private boolean tokenRenovado;

        private int enviados;
        private int borrados;
        private int rechazados;
        private int calendariosBorrados;

        void correr() {
            GoogleCalendarException falla = null;
            try {
                hacerTareas();
                repositorio.liberar(conexion.getUsuarioId(), turno);
            } catch (GoogleCalendarException e) {
                falla = e;
                if (e.esFaltaDePermiso()) {
                    conexionRepository.marcarReconectar(conexion.getUsuarioId(), conexion.getRefreshTokenCifrado());
                } else if (!e.esPermisoVencido()) {
                    repositorio.posponer(conexion.getUsuarioId(), turno);
                }
            }
            if (falla != null) {
                log.warn("{}. Se frenó: {}", resumen(), falla.getMessage());
            } else if (enviados + borrados + rechazados + calendariosBorrados > 0) {
                log.info(resumen());
            }
        }

        private String resumen() {
            return ("Google Calendar del usuario %d: %d eventos enviados, %d borrados, %d rechazados, "
                    + "%d calendarios borrados").formatted(conexion.getUsuarioId(), enviados, borrados, rechazados,
                            calendariosBorrados);
        }

        private void hacerTareas() {
            List<Tarea> tareas = repositorio.tareas(conexion.getUsuarioId(), MAX_TAREAS);
            if (tareas.isEmpty()) {
                return;
            }
            accessToken = conexiones.accessToken(conexion);
            for (Tarea tarea : tareas) {
                if (System.nanoTime() - limite > 0 || !corresponde(tarea)) {
                    return;
                }
                hacerRenovandoToken(tarea);
            }
        }

        /** Mientras Google contestaba, el usuario pudo desconectar, reconectar o apagar el envío. */
        private boolean corresponde(Tarea tarea) {
            return repositorio.envioActivo(conexion.getUsuarioId(), turno)
                    .map(activo -> activo || tarea.accion() == Accion.BORRAR_CALENDARIO)
                    .orElse(false);
        }

        /** Un 401 se arregla una vez con otro access token. Repetir la tarea desde el principio no duplica nada. */
        private void hacerRenovandoToken(Tarea tarea) {
            try {
                hacer(tarea);
            } catch (GoogleCalendarException e) {
                if (!e.esStatus(401) || tokenRenovado) {
                    throw e;
                }
                tokenRenovado = true;
                accessToken = conexiones.accessToken(conexion);
                hacer(tarea);
            }
        }

        private void hacer(Tarea tarea) {
            switch (tarea.accion()) {
                case BORRAR_CALENDARIO -> borrarCalendario(tarea.googleCalendarId());
                case BORRAR_COPIA -> {
                    try {
                        google.eliminarEvento(accessToken, tarea.googleCalendarId(), tarea.eventoId());
                        borrados++;
                    } catch (GoogleCalendarException e) {
                        anotarRechazo(tarea, e);
                    }
                    repositorio.olvidarCopia(conexion.getUsuarioId(), tarea.eventoId());
                }
                case ACTUALIZAR, INSERTAR -> enviar(tarea);
            }
        }

        private void borrarCalendario(String calendarId) {
            google.eliminarCalendario(accessToken, calendarId);
            repositorio.olvidarCalendario(conexion.getUsuarioId(), calendarId);
            calendariosBorrados++;
        }

        private void enviar(Tarea tarea) {
            String calendarId = calendarioPara(tarea);
            if (calendarId == null) {
                return;
            }
            if (!escribir(calendarId, tarea)) {
                // El usuario borró el calendario en Google: después de una espera se crea otro y se copia todo de
                // nuevo. Se borra igual, y con espera, por si ese 404 fuera un error de Google: que no se acumulen.
                borrarCalendario(calendarId);
                throw new GoogleCalendarException("el envío a un calendario que ya no está", 404, "notFound");
            }
            repositorio.guardarCopia(conexion.getUsuarioId(), calendarId, tarea.eventoId(), tarea.version());
        }

        /** El calendario del establecimiento, que se crea la primera vez. Null si el usuario desconectó mientras. */
        private String calendarioPara(Tarea tarea) {
            String existente = tarea.googleCalendarId() != null ? tarea.googleCalendarId()
                    : creados.get(tarea.establecimientoId());
            if (existente != null) {
                return existente;
            }
            String nuevo = google.crearCalendario(accessToken, "VigIA · " + tarea.establecimiento());
            boolean guardado = false;
            try {
                guardado = repositorio.guardarCalendario(conexion.getUsuarioId(), turno, tarea.establecimientoId(),
                        nuevo);
            } finally {
                // Sin su id guardado, después nadie podría encontrarlo para borrarlo.
                if (!guardado) {
                    google.eliminarCalendario(accessToken, nuevo);
                }
            }
            if (!guardado) {
                return null;
            }
            creados.put(tarea.establecimientoId(), nuevo);
            return nuevo;
        }

        /** False si el calendario ya no está en Google. */
        private boolean escribir(String calendarId, Tarea tarea) {
            DatosEvento evento = new DatosEvento(tarea.eventoId(), tarea.titulo(), tarea.lugar(),
                    tarea.descripcion(), tarea.fecha(), tarea.hora());
            try {
                if (!actualizarOInsertar(calendarId, evento, tarea.accion() == Accion.ACTUALIZAR)) {
                    return false;
                }
                enviados++;
            } catch (GoogleCalendarException e) {
                anotarRechazo(tarea, e);
            }
            return true;
        }

        /**
         * Que Google rechace un evento no puede trabar a los demás: queda como hecho y se vuelve a probar cuando
         * alguien lo edite. Cualquier otra falla sigue de largo y frena la pasada.
         */
        private void anotarRechazo(Tarea tarea, GoogleCalendarException e) {
            if (!e.esRechazo()) {
                throw e;
            }
            log.warn("Google rechazó el evento {} del usuario {}: {}", tarea.eventoId(), conexion.getUsuarioId(),
                    e.getMessage());
            rechazados++;
        }

        /**
         * Lo anotado puede no coincidir con lo que hay en Google, si una pasada se cortó o si el usuario borró la
         * copia: un evento que no está se inserta, y uno que ya estaba (409) se actualiza. False si falta el
         * calendario.
         */
        private boolean actualizarOInsertar(String calendarId, DatosEvento evento, boolean copiado) {
            if (copiado) {
                try {
                    google.actualizarEvento(accessToken, calendarId, evento);
                    return true;
                } catch (GoogleCalendarException e) {
                    // Puede faltar el evento o el calendario: lo dice el alta, donde solo puede faltar el calendario.
                    if (!e.esInexistente()) {
                        throw e;
                    }
                }
            }
            try {
                google.insertarEvento(accessToken, calendarId, evento);
            } catch (GoogleCalendarException e) {
                if (e.esInexistente()) {
                    return false;
                }
                if (!e.esStatus(409)) {
                    throw e;
                }
                google.actualizarEvento(accessToken, calendarId, evento);
            }
            return true;
        }
    }
}
