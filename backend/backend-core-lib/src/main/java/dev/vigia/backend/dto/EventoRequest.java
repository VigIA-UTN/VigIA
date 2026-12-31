package dev.vigia.backend.dto;

import java.time.LocalDate;
import java.time.LocalTime;

import com.fasterxml.jackson.annotation.JsonFormat;

import dev.vigia.backend.model.TipoEvento;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** Alta o edición de un evento del calendario. El establecimiento va en la URL del alta y no se puede cambiar. */
@Data
public class EventoRequest {
    @NotBlank(message = "El título es obligatorio")
    @Size(max = 120, message = "El título admite hasta 120 caracteres")
    private String titulo;
    @NotNull(message = "La fecha es obligatoria")
    private LocalDate fecha;
    /** Null: todo el día. */
    @JsonFormat(pattern = "HH:mm")
    private LocalTime hora;
    @NotNull(message = "El tipo es obligatorio")
    private TipoEvento tipo;
    @Size(max = 120, message = "El lugar admite hasta 120 caracteres")
    private String lugar;
    @Size(max = 1000, message = "La descripción admite hasta 1000 caracteres")
    private String descripcion;
    /** Solo en la edición, donde es obligatoria: la que devolvió la API. Si ya no es la actual, responde 409. */
    private Long version;

    /** Los mismos años que el formulario. Con los extremos que admite LocalDate, la base falla. */
    @AssertTrue(message = "La fecha tiene que estar entre los años 2000 y 2099")
    private boolean isFechaEnRango() {
        return fecha == null || (fecha.getYear() >= 2000 && fecha.getYear() <= 2099);
    }
}
