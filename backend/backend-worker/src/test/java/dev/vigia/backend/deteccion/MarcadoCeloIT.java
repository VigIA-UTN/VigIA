package dev.vigia.backend.deteccion;

import dev.vigia.backend.model.Caravana;
import dev.vigia.backend.model.EstadoInferencia;
import dev.vigia.backend.model.Telemetria;
import dev.vigia.backend.repository.CaravanaRepository;
import dev.vigia.backend.repository.TelemetriaRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El job de celo marca la telemetría evaluada con un UPDATE por animal, no uno por fila (52 % de la pasada a 25.000
 * animales; ver tasks/plan-rendimiento-salud.md, Task 6), y solo las lecturas que leyó.
 */
@DisplayName("Rendimiento - El job de celo marca la telemetría con un UPDATE por animal — IT")
class MarcadoCeloIT extends DeteccionItBase {

    private static final String CELO_NEGATIVO =
            "{\"evento_celo\": false, \"confianza_modelo\": 0.12, \"ventana_optima_horas\": 0}";

    @Autowired
    @Qualifier("celoJob")
    private Job celoJob;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private TelemetriaRepository telemetriaRepository;

    @Autowired
    private CaravanaRepository caravanaRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("Las 24 h pendientes de un animal quedan evaluadas sin ningún UPDATE por fila")
    void sinUpdatePorFila() throws Exception {
        ML.responder(MlSimulado.CELO_PREDICT, CELO_NEGATIVO);
        Long a101 = idAnimal(EST_A, "A-101");
        assertThat(marcarPendientesUltimas23h(idCaravana(a101))).isGreaterThan(100);

        Statistics estadisticas = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        estadisticas.setStatisticsEnabled(true);
        estadisticas.clear();
        try {
            correr(celoJob);
            assertThat(estadisticas.getEntityStatistics(Telemetria.class.getName()).getUpdateCount()).isZero();
        } finally {
            estadisticas.setStatisticsEnabled(false);
        }
        assertThat(ML.llamadas(MlSimulado.CELO_PREDICT)).isEqualTo(1);
        assertThat(lecturasSinEvaluar(a101, "celo")).isZero();
    }

    @Test
    @DisplayName("Una lectura que llega después de leer la ventana sigue PENDIENTE")
    void soloLasLecturasLeidas() {
        Long a101 = idAnimal(EST_A, "A-101");
        Long caravanaId = idCaravana(a101);
        marcarPendientesUltimas23h(caravanaId);
        List<Long> leidas = jdbcTemplate.queryForList("SELECT id FROM telemetria WHERE caravana_id = ? "
                + "AND estado_inferencia_celo = 'PENDIENTE'", Long.class, caravanaId);
        insertarLecturaNueva(a101);

        // Rango amplio a propósito, que incluye la lectura nueva: lo que la deja afuera tienen que ser los ids.
        new TransactionTemplate(transactionManager).executeWithoutResult(estado -> {
            Caravana caravana = caravanaRepository.findById(caravanaId).orElseThrow();
            int marcadas = telemetriaRepository.marcarEstadoInferenciaCelo(caravana,
                    LocalDateTime.now().minusHours(25), LocalDateTime.now().plusMinutes(1), leidas,
                    EstadoInferencia.COMPLETADO);
            assertThat(marcadas).isEqualTo(leidas.size());
        });

        assertThat(lecturasSinEvaluar(a101, "celo")).isEqualTo(1);
    }

    /** Con la hora de la JVM, como el job (now() de la base puede estar en otra zona): dentro de su ventana de 24 h. */
    private int marcarPendientesUltimas23h(Long caravanaId) {
        return jdbcTemplate.update("UPDATE telemetria SET estado_inferencia_celo = 'PENDIENTE' "
                + "WHERE caravana_id = ? AND fecha_hora > ?", caravanaId,
                Timestamp.valueOf(LocalDateTime.now().minusHours(23)));
    }
}
