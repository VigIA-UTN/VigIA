package dev.vigia.backend.dto.ml;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/** Request de ml-salud /predict/lote: varias ventanas de /predict, cada una con el id de su animal. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SaludPredictLoteRequestDTO {
    private List<Item> items;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item {
        private Long id;
        private List<PuntoTelemetriaDTO> serie;
        private Map<String, Object> perfil;
    }
}
