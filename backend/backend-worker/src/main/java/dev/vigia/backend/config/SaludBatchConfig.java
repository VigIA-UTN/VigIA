package dev.vigia.backend.config;

import dev.vigia.backend.model.Caravana;
import dev.vigia.backend.model.EstadoInferencia;
import dev.vigia.backend.model.Telemetria;
import dev.vigia.backend.repository.CaravanaRepository;
import dev.vigia.backend.repository.TelemetriaRepository;
import dev.vigia.backend.service.ml.SaludDetectorStrategyImpl;
import dev.vigia.backend.service.ml.SaludDetectorStrategyImpl.EvaluacionSalud;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.ItemWriter;
import org.springframework.batch.item.data.RepositoryItemReader;
import org.springframework.batch.item.data.builder.RepositoryItemReaderBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Configuration
public class SaludBatchConfig {

    /**
     * Caravanas por chunk: es también el tamaño del lote que va a ml-salud. Más grande abarata la predicción (el
     * bosque cuesta lo mismo con 1 ventana que con 50), pero el chunk retiene en memoria la telemetría de 24 h de
     * todas sus caravanas (~290 entidades cada una) y el worker corre con -Xmx128m (ver plan-rendimiento-salud.md).
     */
    @Value("${vigia.salud.tamano-chunk:25}")
    private int tamanoChunk;

    private final JobRepository jobRepository;
    private final PlatformTransactionManager transactionManager;
    private final CaravanaRepository caravanaRepository;
    private final TelemetriaRepository telemetriaRepository;
    private final SaludDetectorStrategyImpl saludDetectorStrategy;

    @PersistenceContext
    private EntityManager entityManager;

    public SaludBatchConfig(JobRepository jobRepository, PlatformTransactionManager transactionManager,
            CaravanaRepository caravanaRepository, TelemetriaRepository telemetriaRepository,
            SaludDetectorStrategyImpl saludDetectorStrategy) {
        this.jobRepository = jobRepository;
        this.transactionManager = transactionManager;
        this.caravanaRepository = caravanaRepository;
        this.telemetriaRepository = telemetriaRepository;
        this.saludDetectorStrategy = saludDetectorStrategy;
    }

    @Bean
    @SuppressWarnings("null")
    public RepositoryItemReader<Caravana> caravanaItemReaderSalud() {
        return new RepositoryItemReaderBuilder<Caravana>()
                .name("caravanaItemReaderSalud")
                .repository(caravanaRepository)
                .methodName("findByActivoTrue")
                .sorts(Collections.singletonMap("id", Sort.Direction.ASC))
                .build();
    }

    @Bean
    public ItemProcessor<Caravana, EvaluacionSalud> saludProcessor() {
        return caravana -> {
            // Un flush por chunk, al commitear: con el automático, cada consulta revisaba la telemetría de 24 h de
            // las caravanas anteriores del chunk (~2.900 entidades) y mandaba sus UPDATE. Ninguna consulta de una
            // caravana lee lo que escribieron las otras (RNF01; ver FlushPorChunkIT).
            entityManager.setFlushMode(FlushModeType.COMMIT);
            LocalDateTime hace24h = LocalDateTime.now().minusHours(24);
            // Usa el flag de "pendiente" propio de salud (estado_inferencia_salud),
            // no el de celo: comparten Telemetria pero cada pipeline necesita
            // saber por su cuenta que telemetria ya miro, si no el job que
            // corra primero en el ciclo (celo) se "come" el pendiente del otro.
            List<Telemetria> telemetriaPendiente = telemetriaRepository
                    .findByCaravanaAndEstadoInferenciaSaludAndFechaHoraAfter(
                            caravana, EstadoInferencia.PENDIENTE, hace24h);

            if (telemetriaPendiente.isEmpty()) {
                return null; // nada que evaluar: Spring Batch no la pasa al writer
            }
            String correlationId = UUID.randomUUID().toString();
            List<Telemetria> todaLaTelemetria = telemetriaRepository
                    .findByCaravanaAndFechaHoraAfterOrderByFechaHoraAsc(caravana, hace24h);
            // Vacío si no hay que predecir (en calibración, con alerta reciente, etc.): ya quedó marcada.
            return saludDetectorStrategy.preparar(todaLaTelemetria, correlationId).orElse(null);
        };
    }

    /** Las predicciones de todo el chunk, en una sola llamada a ml-salud (ver tasks/plan-rendimiento-salud.md). */
    @Bean
    public ItemWriter<EvaluacionSalud> saludWriter() {
        return chunk -> saludDetectorStrategy.evaluarLote(List.copyOf(chunk.getItems()));
    }

    @Bean
    @SuppressWarnings("null")
    public Step saludStep() {
        return new StepBuilder("saludStep", jobRepository)
                .<Caravana, EvaluacionSalud>chunk(tamanoChunk, transactionManager)
                .reader(caravanaItemReaderSalud())
                .processor(saludProcessor())
                .writer(saludWriter())
                .build();
    }

    @Bean
    @SuppressWarnings("null")
    public Job saludJob() {
        return new JobBuilder("saludJob", jobRepository)
                .start(saludStep())
                .build();
    }
}
