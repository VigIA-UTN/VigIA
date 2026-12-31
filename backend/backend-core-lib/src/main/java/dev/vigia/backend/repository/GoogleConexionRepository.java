package dev.vigia.backend.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import dev.vigia.backend.model.GoogleConexion;

@Repository
public interface GoogleConexionRepository extends JpaRepository<GoogleConexion, Long> {

    /**
     * Borra el token que Google rechazó y pide reconectar. Solo si sigue siendo ese: el usuario pudo haber reconectado
     * mientras Google contestaba.
     */
    @Modifying
    @Transactional
    @Query("UPDATE GoogleConexion c SET c.refreshTokenCifrado = null, "
            + "c.estado = dev.vigia.backend.model.EstadoGoogleConexion.RECONECTAR "
            + "WHERE c.usuarioId = :usuarioId AND c.refreshTokenCifrado = :tokenRechazado")
    int marcarReconectar(@Param("usuarioId") Long usuarioId, @Param("tokenRechazado") String tokenRechazado);
}
