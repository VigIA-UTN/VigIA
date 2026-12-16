package dev.vigia.backend.repository;

import dev.vigia.backend.model.IndividuoGenealogia;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IndividuoGenealogiaRepository extends JpaRepository<IndividuoGenealogia, Long> {

    /** Si es madre o padre de alguien (pasar el mismo individuo dos veces). */
    boolean existsByMadreOrPadre(IndividuoGenealogia madre, IndividuoGenealogia padre);
}
