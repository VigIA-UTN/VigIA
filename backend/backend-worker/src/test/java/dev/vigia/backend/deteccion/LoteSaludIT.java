package dev.vigia.backend.deteccion;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El job de salud manda las ventanas de todo el chunk en una sola llamada a ml-salud /predict/lote (ver
 * tasks/plan-rendimiento-salud.md, Task 3). A-101 y A-102 tienen perfil y sus últimas 23 h pendientes.
 */
@DisplayName("Rendimiento - El job de salud predice el chunk entero en una llamada — IT")
class LoteSaludIT extends SaludItBase {

    @Test
    @DisplayName("Dos animales en el mismo chunk: una sola llamada a /predict/lote con las dos ventanas")
    void unaLlamadaPorChunk() throws Exception {
        ML.responder(MlSimulado.SALUD_PREDICT, SIN_DESVIO);
        Long a101 = conPerfilYPendiente("A-101");
        Long a102 = conPerfilYPendiente("A-102");

        correr(saludJob);

        assertThat(ML.llamadas(MlSimulado.SALUD_PREDICT_LOTE)).isEqualTo(1);
        JsonNode lote = json(ML.recibidos(MlSimulado.SALUD_PREDICT_LOTE).get(0));
        assertThat(lote.path("items").findValuesAsText("id")).containsExactlyInAnyOrder(a101.toString(), a102.toString());
        assertThat(lote.path("items").get(0).path("serie").size()).isEqualTo(288);
        assertThat(lecturasSinEvaluar(a101, "salud") + lecturasSinEvaluar(a102, "salud")).isZero();
    }

    @Test
    @DisplayName("ml-salud rechaza la ventana de un animal: esa pasa a ERROR y el otro se evalúa igual")
    void itemRechazadoNoArrastraAlResto() throws Exception {
        Long a101 = conPerfilYPendiente("A-101");
        Long a102 = conPerfilYPendiente("A-102");
        ML.responder(MlSimulado.SALUD_PREDICT_LOTE, cuerpo -> {
            List<String> resultados = new ArrayList<>();
            try {
                for (JsonNode item : json(cuerpo).path("items")) {
                    long id = item.path("id").asLong();
                    resultados.add(id == a101
                            ? "{\"id\": " + id + ", \"error\": \"serie: datos invalidos\"}"
                            : desvio(2, "Disminución de actividad", 0.8).replaceFirst("\\{", "{\"id\": " + id + ", "));
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            return "{\"resultados\": [" + String.join(",", resultados) + "]}";
        });

        correr(saludJob);

        assertThat(lecturasEnError(a101)).isGreaterThan(100);
        assertThat(alertas(a101, "SALUD")).isEmpty();
        assertThat(lecturasSinEvaluar(a102, "salud")).isZero();
        assertThat(alertas(a102, "SALUD")).hasSize(1);
    }

    /** Perfil calculado ayer y las últimas 23 h pendientes, con la hora de la JVM (como el job). */
    private Long conPerfilYPendiente(String identificador) {
        Long animal = idAnimal(EST_A, identificador);
        cargarPerfil(animal);
        jdbcTemplate.update("UPDATE telemetria SET estado_inferencia_salud = 'PENDIENTE' "
                + "WHERE caravana_id = ? AND fecha_hora > ?", idCaravana(animal),
                Timestamp.valueOf(LocalDateTime.now().minusHours(23)));
        return animal;
    }

    private int lecturasEnError(Long animalId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM telemetria WHERE caravana_id = ? "
                + "AND estado_inferencia_salud = 'ERROR'", Integer.class, idCaravana(animalId));
    }
}
