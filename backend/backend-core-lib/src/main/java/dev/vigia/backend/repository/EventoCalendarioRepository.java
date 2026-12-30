package dev.vigia.backend.repository;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import dev.vigia.backend.model.EventoCalendario;

@Repository
public interface EventoCalendarioRepository extends JpaRepository<EventoCalendario, Long> {

    /** Eventos del período, extremos incluidos. En cada día van primero los de todo el día (sin hora). */
    @Query("SELECT e FROM EventoCalendario e WHERE e.establecimiento.id = :establecimientoId "
            + "AND e.fecha BETWEEN :desde AND :hasta ORDER BY e.fecha, e.hora NULLS FIRST, e.id")
    List<EventoCalendario> findDelPeriodo(@Param("establecimientoId") Long establecimientoId,
            @Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    @Query("SELECT count(e) FROM EventoCalendario e WHERE e.establecimiento.id = :establecimientoId "
            + "AND e.fecha >= :desde")
    long countDesde(@Param("establecimientoId") Long establecimientoId, @Param("desde") LocalDate desde);
}
