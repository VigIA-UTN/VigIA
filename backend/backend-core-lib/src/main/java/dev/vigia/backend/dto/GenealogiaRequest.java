package dev.vigia.backend.dto;

import lombok.Data;

/** Progenitores de un animal, por individuoId. Null es desconocido (y borra el que había). */
@Data
public class GenealogiaRequest {
    private Long madreId;
    private Long padreId;
}
