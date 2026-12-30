package dev.vigia.backend.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import lombok.RequiredArgsConstructor;

/**
 * Qué falta copiar a Google y quién se está ocupando. Lo pendiente no se guarda: sale de comparar los eventos con
 * google_eventos. En SQL, porque son comparaciones de tablas enteras.
 * <p>
 * Cada método es una sola sentencia, sin transacción alrededor: nada retiene una conexión mientras contesta Google.
 */
@Repository
@RequiredArgsConstructor
public class GoogleSincronizacionRepository {

    public enum Accion {
        /** El usuario ya no tiene acceso al establecimiento. */
        BORRAR_CALENDARIO,
        /** El evento ya no existe. */
        BORRAR_COPIA,
        /** El evento cambió después de copiarlo. */
        ACTUALIZAR,
        /** El evento es de hoy o posterior y no está copiado. */
        INSERTAR
    }

    /** {@code googleCalendarId} es null si el calendario todavía no se creó. Al borrar, no hay datos del evento. */
    public record Tarea(Accion accion, Long establecimientoId, String establecimiento, String googleCalendarId,
            Long eventoId, Long version, String titulo, String lugar, String descripcion, LocalDate fecha,
            LocalTime hora) {
    }

    /** La hora de la base y no la de la API, que puede tener varias réplicas. Argentina, como el resto del sistema. */
    private static final String AHORA = "(now() AT TIME ZONE 'America/Argentina/Buenos_Aires')";

    /**
     * Las tareas de todos los usuarios. Con el envío apagado solo se borran los calendarios de donde ya no son
     * miembros. Las consultas que la usan tienen que filtrar las conexiones CONECTADA.
     */
    // ponytail: compara todas las copias en cada corrida (unos 100 ms con 390.000). Si llega a pesar, marcar en
    // google_conexiones a los usuarios con cambios.
    private static final String TAREAS = """
            WITH acceso AS (
                SELECT DISTINCT em.usuario_id, em.establecimiento_id, es.nombre
                FROM empleado em
                JOIN usuarios u ON u.id = em.usuario_id AND u.activo = 1
                JOIN establecimientos es ON es.id = em.establecimiento_id AND es.activo = 1
                WHERE em.activo = 1
            ), diferencias AS (
                SELECT gc.usuario_id, 'BORRAR_CALENDARIO' AS accion, gc.establecimiento_id, NULL AS establecimiento,
                       NULL::bigint AS evento_id, NULL::bigint AS version, NULL AS titulo, NULL AS lugar,
                       NULL AS descripcion, NULL::date AS fecha, NULL::time AS hora
                FROM google_calendarios gc
                WHERE NOT EXISTS (SELECT FROM acceso a WHERE a.usuario_id = gc.usuario_id
                                  AND a.establecimiento_id = gc.establecimiento_id)
                UNION ALL
                SELECT ge.usuario_id, CASE WHEN ev.id IS NULL THEN 'BORRAR_COPIA' ELSE 'ACTUALIZAR' END,
                       ge.establecimiento_id, a.nombre, ge.evento_id, ev.version, ev.titulo, ev.lugar,
                       ev.descripcion, ev.fecha, ev.hora
                FROM google_eventos ge
                JOIN acceso a ON a.usuario_id = ge.usuario_id AND a.establecimiento_id = ge.establecimiento_id
                LEFT JOIN eventos_calendario ev ON ev.id = ge.evento_id
                WHERE ev.id IS NULL OR ev.version > ge.version_enviada
                UNION ALL
                SELECT a.usuario_id, 'INSERTAR', a.establecimiento_id, a.nombre, ev.id, ev.version, ev.titulo,
                       ev.lugar, ev.descripcion, ev.fecha, ev.hora
                FROM google_conexiones c
                JOIN acceso a ON a.usuario_id = c.usuario_id
                JOIN eventos_calendario ev ON ev.establecimiento_id = a.establecimiento_id
                    AND ev.fecha >= %s::date
                WHERE NOT EXISTS (SELECT FROM google_eventos ge
                                  WHERE ge.usuario_id = a.usuario_id AND ge.evento_id = ev.id)
            ), tareas AS (
                SELECT d.* FROM diferencias d
                JOIN google_conexiones c ON c.usuario_id = d.usuario_id
                WHERE c.envio_activo OR d.accion = 'BORRAR_CALENDARIO'
            )
            """.formatted(AHORA);

    private static final String DISPONIBLE =
            "estado = 'CONECTADA' AND (proximo_intento IS NULL OR proximo_intento <= " + AHORA + ")";

    private final JdbcClient jdbc;

    /** Los usuarios conectados con algo pendiente, salvo los que esperan un reintento o ya tomó otra réplica. */
    public List<Long> usuariosConTareas() {
        return jdbc.sql(TAREAS + "SELECT usuario_id FROM google_conexiones WHERE " + DISPONIBLE
                        + " AND usuario_id IN (SELECT usuario_id FROM tareas) ORDER BY proximo_intento NULLS FIRST")
                .query(Long.class).list();
    }

    /** Lo pendiente de un usuario: primero los calendarios que sobran, después los eventos más próximos. */
    public List<Tarea> tareas(Long usuarioId, int maximo) {
        return jdbc.sql(TAREAS + """
                        SELECT t.*, gc.google_calendar_id FROM tareas t
                        LEFT JOIN google_calendarios gc
                            ON gc.usuario_id = t.usuario_id AND gc.establecimiento_id = t.establecimiento_id
                        WHERE t.usuario_id = :usuarioId
                        ORDER BY t.accion <> 'BORRAR_CALENDARIO', t.fecha NULLS FIRST, t.evento_id
                        LIMIT :maximo""")
                .param("usuarioId", usuarioId).param("maximo", maximo)
                .query(Tarea.class).list();
    }

    // ── Turnos ───────────────────────────────────────────────────────────────
    // proximo_intento es también el turno: quien toma a un usuario lo corre dos minutos y se guarda ese valor. Si
    // después ya no es el mismo, el usuario desconectó o reconectó, o el turno venció: lo que quede es de otra corrida.

    /** Toma al usuario por dos minutos. Vacío si lo tiene otra corrida o ya no está para sincronizar. */
    public Optional<LocalDateTime> tomar(Long usuarioId) {
        return jdbc.sql("UPDATE google_conexiones SET proximo_intento = " + AHORA + " + interval '2 minutes' "
                        + "WHERE usuario_id = (SELECT usuario_id FROM google_conexiones WHERE usuario_id = :usuarioId "
                        + "AND " + DISPONIBLE + " FOR UPDATE SKIP LOCKED) RETURNING proximo_intento")
                .param("usuarioId", usuarioId)
                .query(LocalDateTime.class).optional();
    }

    /** Le quita el turno a quien lo tenga, y que nadie más lo tome por dos minutos. */
    public void interrumpir(Long usuarioId) {
        jdbc.sql("UPDATE google_conexiones SET proximo_intento = " + AHORA + " + interval '2 minutes' "
                        + "WHERE usuario_id = :usuarioId")
                .param("usuarioId", usuarioId).update();
    }

    /** Si el turno sigue siendo de quien lo tomó, devuelve si el envío está prendido. */
    public Optional<Boolean> envioActivo(Long usuarioId, LocalDateTime turno) {
        return jdbc.sql("SELECT envio_activo FROM google_conexiones "
                        + "WHERE usuario_id = :usuarioId AND proximo_intento = :turno")
                .param("usuarioId", usuarioId).param("turno", turno)
                .query(Boolean.class).optional();
    }

    /** Termina bien: lo que haya quedado sigue en la próxima corrida. */
    public void liberar(Long usuarioId, LocalDateTime turno) {
        jdbc.sql("UPDATE google_conexiones SET intentos = 0, proximo_intento = NULL "
                        + "WHERE usuario_id = :usuarioId AND proximo_intento = :turno")
                .param("usuarioId", usuarioId).param("turno", turno).update();
    }

    /**
     * Termina mal: espera 1 minuto, 2, 4... hasta una hora. Al azar entre la mitad y el total, para que los usuarios
     * que fallaron juntos no vuelvan todos a la vez.
     */
    public void posponer(Long usuarioId, LocalDateTime turno) {
        jdbc.sql("UPDATE google_conexiones SET intentos = intentos + 1, proximo_intento = " + AHORA
                        + " + least(interval '1 hour', interval '1 minute' * power(2, least(intentos, 6))) "
                        + "* (0.5 + random() / 2) WHERE usuario_id = :usuarioId AND proximo_intento = :turno")
                .param("usuarioId", usuarioId).param("turno", turno).update();
    }

    // ── Lo que hay en Google ─────────────────────────────────────────────────

    /**
     * False, sin guardarlo, si el turno ya no vale. FOR SHARE: espera a un {@link #interrumpir} en curso, así quien
     * desconecta ve todos los calendarios que tiene que borrar.
     */
    public boolean guardarCalendario(Long usuarioId, LocalDateTime turno, Long establecimientoId, String calendarId) {
        return jdbc.sql("""
                        INSERT INTO google_calendarios (usuario_id, establecimiento_id, google_calendar_id)
                        SELECT usuario_id, :establecimientoId, :calendarId FROM google_conexiones
                        WHERE usuario_id = :usuarioId AND proximo_intento = :turno FOR SHARE""")
                .param("usuarioId", usuarioId).param("turno", turno)
                .param("establecimientoId", establecimientoId).param("calendarId", calendarId)
                .update() > 0;
    }

    /** Los ids de los calendarios que VigIA creó en la cuenta del usuario. */
    public List<String> calendarios(Long usuarioId) {
        return jdbc.sql("SELECT google_calendar_id FROM google_calendarios WHERE usuario_id = :usuarioId")
                .param("usuarioId", usuarioId).query(String.class).list();
    }

    /** Con el calendario se olvidan sus copias. */
    public void olvidarCalendario(Long usuarioId, String calendarId) {
        jdbc.sql("DELETE FROM google_calendarios WHERE usuario_id = :usuarioId AND google_calendar_id = :calendarId")
                .param("usuarioId", usuarioId).param("calendarId", calendarId).update();
    }

    /**
     * Anota qué versión quedó en ese calendario, si todavía es el del usuario. No mira el turno: la copia ya está en
     * Google, y sin anotarla nadie la borraría si después se borra el evento.
     */
    public void guardarCopia(Long usuarioId, String calendarId, Long eventoId, Long version) {
        jdbc.sql("""
                        INSERT INTO google_eventos (usuario_id, evento_id, establecimiento_id, version_enviada)
                        SELECT usuario_id, :eventoId, establecimiento_id, :version FROM google_calendarios
                        WHERE usuario_id = :usuarioId AND google_calendar_id = :calendarId FOR KEY SHARE
                        ON CONFLICT (usuario_id, evento_id) DO UPDATE SET version_enviada = EXCLUDED.version_enviada""")
                .param("usuarioId", usuarioId).param("calendarId", calendarId)
                .param("eventoId", eventoId).param("version", version).update();
    }

    public void olvidarCopia(Long usuarioId, Long eventoId) {
        jdbc.sql("DELETE FROM google_eventos WHERE usuario_id = :usuarioId AND evento_id = :eventoId")
                .param("usuarioId", usuarioId).param("eventoId", eventoId).update();
    }
}
