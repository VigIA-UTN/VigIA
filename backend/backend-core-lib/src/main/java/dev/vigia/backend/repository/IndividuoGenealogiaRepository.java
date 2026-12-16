package dev.vigia.backend.repository;

import java.util.List;

import dev.vigia.backend.model.IndividuoGenealogia;
import dev.vigia.backend.model.Sexo;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IndividuoGenealogiaRepository extends JpaRepository<IndividuoGenealogia, Long> {

    /** Si es madre o padre de alguien (pasar el mismo individuo dos veces). */
    boolean existsByMadreOrPadre(IndividuoGenealogia madre, IndividuoGenealogia padre);

    /** Los registros externos del establecimiento (individuos sin animal), del sexo pedido o de todos. */
    @Query("SELECT i FROM IndividuoGenealogia i WHERE i.establecimiento.id = :establecimientoId"
            + " AND (:sexo IS NULL OR i.sexo = :sexo)"
            + " AND NOT EXISTS (SELECT a.id FROM Animal a WHERE a.individuo = i) ORDER BY i.nombre")
    List<IndividuoGenealogia> findExternos(@Param("establecimientoId") Long establecimientoId,
            @Param("sexo") Sexo sexo);

    /** El grafo de pedigrí entero del establecimiento: animales del campo y externos. */
    List<IndividuoGenealogia> findByEstablecimientoId(Long establecimientoId);

    /** Para la unicidad del código NAAB: otro individuo del establecimiento con el mismo código normalizado. */
    boolean existsByEstablecimientoIdAndCodigoNaabNormalizadoAndIdNot(Long establecimientoId, String codigo,
            Long id);
}
