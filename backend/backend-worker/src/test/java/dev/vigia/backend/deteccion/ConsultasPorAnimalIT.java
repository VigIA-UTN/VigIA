package dev.vigia.backend.deteccion;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;

import java.sql.Timestamp;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Viajes a la base por animal en los jobs de celo y salud (ver tasks/plan-rendimiento-salud.md, Phase 5). Por cada
 * caravana con lecturas pendientes quedan tres: su telemetría de 24 h, el chequeo de alerta reciente y el UPDATE que
 * la marca; una caravana sin pendientes cuesta solo la de 24 h. El animal y su perfil vienen en la página del
 * reader, sin una consulta por caravana, y la página no cuenta el total de caravanas. Sin el EntityGraph de
 * CaravanaRepository.paginaDeActivas, el fixture pasa de 42 a 70 sentencias (medido 2026-12-25). Las estadísticas de Hibernate no incluyen la metadata de Spring Batch (va por JDBC).
 */
@DisplayName("Rendimiento - Tres consultas por animal en los jobs de celo y salud — IT")
class ConsultasPorAnimalIT extends SaludItBase {

    private static final int CONSULTAS_POR_CARAVANA = 3;

    @Autowired
    @Qualifier("celoJob")
    private Job celoJob;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Value("${vigia.salud.tamano-chunk:25}")
    private int tamanoChunkSalud;

    @Value("${vigia.celo.tamano-chunk:25}")
    private int tamanoChunkCelo;

    @Test
    @DisplayName("Salud: tres consultas por caravana con pendientes, más una por página del reader")
    void salud() throws Exception {
        ML.responder(MlSimulado.SALUD_PREDICT, SIN_DESVIO);
        // Todos con perfil: sin calibraciones, que hacen sus propias consultas.
        jdbcTemplate.update("INSERT INTO perfiles_referencia (animal_id, perfil_json, fecha_calculo) "
                + "SELECT a.id, ?, ? FROM animales a WHERE NOT EXISTS "
                + "(SELECT 1 FROM perfiles_referencia p WHERE p.animal_id = a.id)",
                PERFIL, Timestamp.valueOf(LocalDateTime.now().minusDays(1)));
        int conPendientes = marcarPendientesUltimas23h("estado_inferencia_salud");

        Statistics estadisticas = medir(saludJob);

        assertThat(ML.llamadas(MlSimulado.SALUD_PREDICT)).isPositive();
        assertThat(estadisticas.getPrepareStatementCount())
                .isLessThanOrEqualTo(esperadas(conPendientes, tamanoChunkSalud));
    }

    @Test
    @DisplayName("Celo: tres consultas por caravana con pendientes, más una por página del reader")
    void celo() throws Exception {
        ML.responder(MlSimulado.CELO_PREDICT,
                "{\"evento_celo\": false, \"confianza_modelo\": 0.12, \"ventana_optima_horas\": 0}");
        int conPendientes = marcarPendientesUltimas23h("estado_inferencia_celo");

        Statistics estadisticas = medir(celoJob);

        assertThat(ML.llamadas(MlSimulado.CELO_PREDICT)).isPositive();
        assertThat(estadisticas.getPrepareStatementCount())
                .isLessThanOrEqualTo(esperadas(conPendientes, tamanoChunkCelo));
    }

    @Test
    @DisplayName("Cada job mira su propio estado: lecturas pendientes de salud no hacen evaluar a celo")
    void soloSuPropioEstado() throws Exception {
        int conPendientesSalud = marcarPendientesUltimas23h("estado_inferencia_salud");
        assertThat(conPendientesSalud).isPositive();

        correr(celoJob);

        assertThat(ML.llamadas(MlSimulado.CELO_PREDICT_LOTE)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM telemetria WHERE estado_inferencia_salud = "
                + "'PENDIENTE'", Integer.class)).isPositive();
    }

    private Statistics medir(Job job) throws Exception {
        Statistics estadisticas = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        estadisticas.setStatisticsEnabled(true);
        estadisticas.clear();
        try {
            correr(job);
            return estadisticas;
        } finally {
            estadisticas.setStatisticsEnabled(false);
        }
    }

    /**
     * Tres por caravana con pendientes, una (la de 24 h, vacía de pendientes) por cada otra caravana activa, y una por
     * página del reader: todas las caravanas activas, más la última, vacía, que lo termina.
     */
    private long esperadas(int conPendientes, int tamanoPagina) {
        int activas = caravanasActivas();
        long paginas = (activas + tamanoPagina - 1) / tamanoPagina + 1;
        return (long) CONSULTAS_POR_CARAVANA * conPendientes + (activas - conPendientes) + paginas;
    }

    private int caravanasActivas() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM caravanas WHERE activo = 1", Integer.class);
    }

    /** Con la hora de la JVM, como el job: dentro de su ventana de 24 h. Devuelve las caravanas que quedan con pendientes. */
    private int marcarPendientesUltimas23h(String columna) {
        Timestamp desde = Timestamp.valueOf(LocalDateTime.now().minusHours(23));
        jdbcTemplate.update("UPDATE telemetria SET " + columna + " = 'PENDIENTE' WHERE fecha_hora > ?", desde);
        return jdbcTemplate.queryForObject("SELECT count(DISTINCT t.caravana_id) FROM telemetria t "
                + "JOIN caravanas c ON c.id = t.caravana_id WHERE c.activo = 1 AND t.fecha_hora > ?", Integer.class, desde);
    }
}
