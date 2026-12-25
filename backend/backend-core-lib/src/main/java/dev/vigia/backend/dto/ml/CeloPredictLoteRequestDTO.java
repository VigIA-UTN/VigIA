package dev.vigia.backend.dto.ml;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** Request de ml-celo /predict/lote: varias ventanas de /predict, cada una con el id de su caravana. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CeloPredictLoteRequestDTO {
    private List<Item> items;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item {
        private Long id;
        private List<PuntoTelemetriaDTO> serie;
    }
}
