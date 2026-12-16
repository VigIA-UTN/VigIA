package dev.vigia.backend.dto;

import dev.vigia.backend.model.Sexo;
import lombok.Builder;
import lombok.Data;

/** Un individuo del pedigrí resumido: un progenitor en la ficha, o una opción del selector de madre/padre. */
@Data
@Builder
public class IndividuoResumenResponse {
    private Long individuoId;
    /** Null si es un registro externo (toro de IA, ancestro que nunca estuvo en el campo). */
    private Long animalId;
    private String nombre;
    private Sexo sexo;
    /** False si el animal está dado de baja: sigue pudiendo ser progenitor. Null en los externos. */
    private Boolean activo;
}
