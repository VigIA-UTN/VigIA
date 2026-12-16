package dev.vigia.backend.dto;

import java.time.LocalDate;

import dev.vigia.backend.model.Sexo;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** Alta o edición de un registro externo del pedigrí (toro de IA, ancestro que nunca estuvo en el campo). */
@Data
public class ExternoRequest {
    @NotBlank(message = "El nombre es obligatorio")
    @Size(max = 255, message = "El nombre admite hasta 255 caracteres")
    private String nombre;
    @Size(max = 30, message = "El código NAAB admite hasta 30 caracteres")
    private String codigoNaab;
    @Size(max = 100, message = "El registro admite hasta 100 caracteres")
    private String registro;
    @NotNull(message = "El sexo es obligatorio")
    private Sexo sexo;
    @Size(max = 255, message = "La raza admite hasta 255 caracteres")
    private String raza;
    @PastOrPresent(message = "La fecha de nacimiento no puede ser futura")
    private LocalDate fechaNacimiento;
    /** Progenitores por individuoId; null es desconocido. */
    private Long madreId;
    private Long padreId;
    /** Solo para machos: el campo tiene su semen. En una hembra se ignora. */
    private boolean disponibleServicio;
}
