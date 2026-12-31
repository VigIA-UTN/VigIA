package dev.vigia.backend.service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import dev.vigia.backend.dto.EventoRequest;
import dev.vigia.backend.dto.EventoResponse;

/**
 * Calendario compartido del establecimiento. Todas las operaciones exigen que el usuario sea hoy miembro activo de un
 * establecimiento activo.
 */
public interface EventoService {

    int MAX_DIAS = 366;

    /** Eventos de hoy en adelante por establecimiento: cada uno se copia al Google de todos los miembros. */
    int MAX_PROXIMOS = 1000;

    /** Los eventos entre {@code desde} y {@code hasta}, incluidos, por fecha y hora. */
    List<EventoResponse> listar(Long establecimientoId, LocalDate desde, LocalDate hasta, String email);

    EventoResponse crear(Long establecimientoId, EventoRequest request, String email);

    EventoResponse editar(Long eventoId, EventoRequest request, String email);

    void eliminar(Long eventoId, String email);

    /**
     * Rechaza un período invertido, de más de 366 días o con años que la base o Google no aceptan. Un año más de cada
     * lado que los eventos: el calendario pide semanas completas.
     */
    static void validarPeriodo(LocalDate desde, LocalDate hasta) {
        if (desde.isAfter(hasta)) {
            throw new IllegalArgumentException("La fecha desde no puede ser posterior a la fecha hasta");
        }
        if (ChronoUnit.DAYS.between(desde, hasta) >= MAX_DIAS) {
            throw new IllegalArgumentException("El período admite hasta " + MAX_DIAS + " días");
        }
        if (desde.getYear() < 1999 || hasta.getYear() > 2100) {
            throw new IllegalArgumentException("El período tiene que estar entre los años 1999 y 2100");
        }
    }
}
