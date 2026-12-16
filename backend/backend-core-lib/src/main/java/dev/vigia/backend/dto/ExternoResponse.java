package dev.vigia.backend.dto;

import java.time.LocalDate;

import dev.vigia.backend.model.Sexo;
import lombok.Builder;
import lombok.Data;

/** Un registro externo del pedigrí. Su id es un individuoId: se usa como madreId/padreId. */
@Data
@Builder
public class ExternoResponse {
    private Long id;
    private String nombre;
    private String codigoNaab;
    private String registro;
    private Sexo sexo;
    private String raza;
    private LocalDate fechaNacimiento;
    private boolean disponibleServicio;
    private IndividuoResumenResponse madre;
    private IndividuoResumenResponse padre;
}
