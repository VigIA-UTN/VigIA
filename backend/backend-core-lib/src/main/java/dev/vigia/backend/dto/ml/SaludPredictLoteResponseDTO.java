package dev.vigia.backend.dto.ml;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Respuesta de ml-salud /predict/lote: un resultado por ítem, con su id. Trae los campos de /predict o, si ml-salud
 * rechazó los datos de ese ítem (lo que /predict respondería con 422), {@code error}.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SaludPredictLoteResponseDTO {
    private List<Resultado> resultados;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Resultado {
        private Long id;
        private String error;
        @JsonUnwrapped
        private SaludPredictResponseDTO prediccion;
    }
}
