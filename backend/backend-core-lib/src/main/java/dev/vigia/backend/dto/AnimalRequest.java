package dev.vigia.backend.dto;

import java.time.LocalDate;

import dev.vigia.backend.model.EstadoAnimal;
import dev.vigia.backend.model.Sexo;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Positive;
import lombok.Data;

@Data
public class AnimalRequest {
    @NotBlank(message = "El identificador es obligatorio")
    private String idCaravanaOficial;
    private String alias;
    @NotNull(message = "La fecha de nacimiento es obligatoria")
    @PastOrPresent(message = "La fecha de nacimiento no puede ser futura")
    private LocalDate fechaNacimiento;
    private String raza;
    /** Opcional: sin sexo, el animal es HEMBRA (el sistema solo tuvo vacas). */
    private Sexo sexo;
    @NotNull(message = "El rodeo/lote es obligatorio")
    private Long rodeoLoteId;
    private EstadoAnimal estadoActual;
    @NotNull(message = "El establecimiento es obligatorio")
    private Long establecimientoId;

    @Positive(message = "El peso inicial debe ser un valor positivo")
    private Double pesoInicial;

    private Long caravanaId;

    /** Progenitores al dar de alta (individuoId de un animal o de un externo). PUT /animales los ignora. */
    private Long madreId;
    private Long padreId;
}
