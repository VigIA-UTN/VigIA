package dev.vigia.backend.repository;

import dev.vigia.backend.model.Establecimiento;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EstablecimientoRepository extends JpaRepository<Establecimiento, Long> {
    @Query("SELECT e FROM Establecimiento e JOIN e.empleados v WHERE v.usuario.id = :usuarioId AND v.activo = true")
    List<Establecimiento> findActiveEstablecimientoByUsuarioId(@Param("usuarioId") Long usuarioId);

    @Query("SELECT e FROM Establecimiento e JOIN e.empleados v WHERE v.usuario.email = :email AND v.activo = true")
    List<Establecimiento> findActiveEstablecimientoByUsuarioEmail(@Param("email") String email);

    /** El establecimiento, solo si está activo y el usuario es hoy un miembro activo. */
    @Query("SELECT e FROM Establecimiento e WHERE e.id = :id AND e.activo = true AND EXISTS "
            + "(SELECT v.id FROM Empleado v WHERE v.establecimiento = e AND v.usuario.email = :email AND v.activo = true)")
    Optional<Establecimiento> findActivoConMiembroActivo(@Param("id") Long id, @Param("email") String email);

    /**
     * Bloquea la fila del establecimiento hasta el fin de la transacción. El job geo lo usa para que dos
     * réplicas del worker no analicen el mismo establecimiento a la vez.
     */
    @Query(value = "SELECT id FROM establecimientos WHERE id = :id FOR UPDATE", nativeQuery = true)
    Long bloquear(@Param("id") Long id);
}
