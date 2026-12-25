package dev.vigia.backend.deteccion;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El job de celo manda las ventanas de todo el chunk en una sola llamada a ml-celo /predict/lote, cada una con el id
 * de su caravana (ver tasks/plan-rendimiento-salud.md, Task 8). A-101 y A-103 tienen 24 h completas y ninguna alerta
 * de celo.
 */
@DisplayName("Rendimiento - El job de celo predice el chunk entero en una llamada — IT")
class LoteCeloIT extends DeteccionItBase {

    @Autowired
    @Qualifier("celoJob")
    private Job celoJob;

    @Test
    @DisplayName("Dos caravanas en el mismo chunk: una sola llamada a /predict/lote con las dos ventanas")
    void unaLlamadaPorChunk() throws Exception {
        ML.responder(MlSimulado.CELO_PREDICT,
                "{\"evento_celo\": false, \"confianza_modelo\": 0.12, \"ventana_optima_horas\": 0}");
        Long a101 = idAnimal(EST_A, "A-101");
        Long a103 = idAnimal(EST_A, "A-103");
        marcarUltimaLecturaPendiente(a101, "celo");
        marcarUltimaLecturaPendiente(a103, "celo");

        correr(celoJob);

        assertThat(ML.llamadas(MlSimulado.CELO_PREDICT_LOTE)).isEqualTo(1);
        JsonNode lote = json(ML.recibidos(MlSimulado.CELO_PREDICT_LOTE).get(0));
        assertThat(lote.path("items").findValuesAsText("id"))
                .containsExactlyInAnyOrder(idCaravana(a101).toString(), idCaravana(a103).toString());
        assertThat(lote.path("items").get(0).path("serie").size()).isEqualTo(288);
        assertThat(lecturasSinEvaluar(a101, "celo") + lecturasSinEvaluar(a103, "celo")).isZero();
    }

    @Test
    @DisplayName("ml-celo rechaza la ventana de una caravana: esa pasa a ERROR y la otra se evalúa igual")
    void itemRechazadoNoArrastraAlResto() throws Exception {
        Long a101 = idAnimal(EST_A, "A-101");
        Long a103 = idAnimal(EST_A, "A-103");
        Long rechazada = idCaravana(a101);
        marcarUltimaLecturaPendiente(a101, "celo");
        marcarUltimaLecturaPendiente(a103, "celo");
        ML.responder(MlSimulado.CELO_PREDICT_LOTE, cuerpo -> {
            List<String> resultados = new ArrayList<>();
            try {
                for (JsonNode item : json(cuerpo).path("items")) {
                    long id = item.path("id").asLong();
                    resultados.add(id == rechazada
                            ? "{\"id\": " + id + ", \"error\": \"serie: datos invalidos\"}"
                            : "{\"id\": " + id + ", \"evento_celo\": true, \"confianza_modelo\": 0.95, "
                                    + "\"ventana_optima_horas\": 12, \"error\": null}");
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            return "{\"resultados\": [" + String.join(",", resultados) + "]}";
        });

        correr(celoJob);

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM telemetria WHERE caravana_id = ? "
                + "AND estado_inferencia_celo = 'ERROR'", Integer.class, rechazada)).isEqualTo(1);
        assertThat(alertas(a101, "CELO")).isEmpty();
        assertThat(lecturasSinEvaluar(a103, "celo")).isZero();
        assertThat(alertas(a103, "CELO")).hasSize(1);
    }
}
