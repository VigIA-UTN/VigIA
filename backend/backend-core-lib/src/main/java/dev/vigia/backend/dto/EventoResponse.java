package dev.vigia.backend.dto;

import java.time.LocalDate;
import java.time.LocalTime;

import com.fasterxml.jackson.annotation.JsonFormat;

import dev.vigia.backend.model.TipoEvento;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class EventoResponse {
    private Long id;
    private Long establecimientoId;
    private String titulo;
    private LocalDate fecha;
    /** Null: todo el día. */
    @JsonFormat(pattern = "HH:mm")
    private LocalTime hora;
    private TipoEvento tipo;
    private String lugar;
    private String descripcion;
    private Long version;
    /** Si el usuario que pregunta puede editarlo y borrarlo: quien lo creó o un productor del establecimiento. */
    private boolean puedeEditar;
}
