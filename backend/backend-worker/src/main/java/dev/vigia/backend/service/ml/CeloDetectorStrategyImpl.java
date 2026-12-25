package dev.vigia.backend.service.ml;

import dev.vigia.backend.mensajeria.PublicadorDeAlertas;
import dev.vigia.backend.client.MlCeloClient;
import dev.vigia.backend.client.MlServicioDegradadoException;
import dev.vigia.backend.dto.ml.AlertaEventDTO;
import dev.vigia.backend.dto.ml.PuntoTelemetriaDTO;
import dev.vigia.backend.dto.ml.CeloPredictLoteRequestDTO;
import dev.vigia.backend.dto.ml.CeloPredictLoteResponseDTO;
import dev.vigia.backend.dto.ml.CeloPredictResponseDTO;
import dev.vigia.backend.model.EstadoReproductivo;
import dev.vigia.backend.model.TipoReproductivo;
import dev.vigia.backend.model.OrigenEstado;
import dev.vigia.backend.model.Alerta;
import dev.vigia.backend.model.Animal;
import dev.vigia.backend.model.Caravana;
import dev.vigia.backend.model.Sexo;
import dev.vigia.backend.model.DisparadorAlerta;
import dev.vigia.backend.model.EstadoAlerta;
import dev.vigia.backend.model.EstadoInferencia;
import dev.vigia.backend.model.SeveridadAlerta;
import dev.vigia.backend.model.Telemetria;
import dev.vigia.backend.repository.AlertaRepository;
import dev.vigia.backend.repository.TelemetriaRepository;
import dev.vigia.backend.repository.EstadoReproductivoRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static dev.vigia.backend.service.ml.VentanaTelemetria.SAMPLES_PER_DAY;
import static dev.vigia.backend.service.ml.VentanaTelemetria.puntosParaMl;

@Slf4j
@Service
public class CeloDetectorStrategyImpl implements DetectorStrategy {

        private final MlCeloClient mlCeloClient;
        private final TelemetriaRepository telemetriaRepository;
        private final AlertaRepository alertaRepository;
        private final EstadoReproductivoRepository estadoReproductivoRepository;
        private final PublicadorDeAlertas publicadorDeAlertas;
        private final double coberturaMinima;
        private final int huecoMaximoMinutos;

        public CeloDetectorStrategyImpl(
                        MlCeloClient mlCeloClient,
                        TelemetriaRepository telemetriaRepository,
                        AlertaRepository alertaRepository,
                        EstadoReproductivoRepository estadoReproductivoRepository,
                        PublicadorDeAlertas publicadorDeAlertas,
                        @Value("${vigia.celo.cobertura-minima:0.9}") double coberturaMinima,
                        @Value("${vigia.celo.hueco-maximo-minutos:60}") int huecoMaximoMinutos) {
                this.mlCeloClient = mlCeloClient;
                this.telemetriaRepository = telemetriaRepository;
                this.alertaRepository = alertaRepository;
                this.estadoReproductivoRepository = estadoReproductivoRepository;
                this.publicadorDeAlertas = publicadorDeAlertas;
                this.coberturaMinima = coberturaMinima;
                this.huecoMaximoMinutos = huecoMaximoMinutos;
        }

        /**
         * Lo que queda por evaluar de una caravana: lo arma {@link #preparar} (por caravana) y lo consume
         * {@link #evaluarLote} (por chunk, con una sola llamada a ml-celo).
         */
        public record EvaluacionCelo(Caravana caravana, Animal animal, List<Telemetria> telemetria,
                        List<PuntoTelemetriaDTO> serie, String correlationId) {
        }

        /** Una caravana sola: un lote de uno. El job de celo usa {@link #preparar} y {@link #evaluarLote} por chunk. */
        @Override
        public void process(List<Telemetria> telemetriaList, String correlationId) {
                preparar(telemetriaList, correlationId).ifPresent(evaluacion -> evaluarLote(List.of(evaluacion)));
        }

        /**
         * Todo lo de una caravana salvo la predicción: las reglas que la dejan afuera y el armado de la ventana. Vacío
         * si no hay nada que predecir; en ese caso la telemetría ya quedó marcada (o pendiente, si falló algo
         * degradado).
         */
        public Optional<EvaluacionCelo> preparar(List<Telemetria> telemetriaList, String correlationId) {
                if (telemetriaList == null || telemetriaList.isEmpty()) {
                        return Optional.empty();
                }
                try {
                        return armarEvaluacion(telemetriaList, correlationId);
                } catch (RuntimeException e) {
                        registrarFalla(telemetriaList, correlationId, e);
                        return Optional.empty();
                }
        }

        /**
         * Una llamada a ml-celo por todo el lote (la LSTM cuesta ~5 ms con 1 ventana y ~15 ms con 50; ver
         * tasks/plan-rendimiento-salud.md). Después, por caravana, lo mismo que antes con /predict: marcar y, si hay
         * celo, alertar. Con ml-celo degradado todo el lote queda pendiente; un ítem que ml-celo rechaza pasa a ERROR
         * solo. Los ítems van con el id de la caravana: el animal puede faltar.
         */
        public void evaluarLote(List<EvaluacionCelo> evaluaciones) {
                if (evaluaciones.isEmpty()) {
                        return;
                }
                String correlationId = UUID.randomUUID().toString();
                log.info("Lote de celo {}: {} caravanas ({}).", correlationId, evaluaciones.size(),
                                evaluaciones.stream().map(e -> e.caravana().getId() + "/" + e.correlationId()).toList());

                CeloPredictLoteResponseDTO response;
                try {
                        response = mlCeloClient.predictLote(CeloPredictLoteRequestDTO.builder()
                                        .items(evaluaciones.stream().map(e -> CeloPredictLoteRequestDTO.Item.builder()
                                                        .id(e.caravana().getId()).serie(e.serie()).build()).toList())
                                        .build(), correlationId);
                } catch (RuntimeException e) {
                        evaluaciones.forEach(ev -> registrarFalla(ev.telemetria(), correlationId, e));
                        return;
                }

                Map<Long, CeloPredictLoteResponseDTO.Resultado> porCaravana = new HashMap<>();
                if (response != null && response.getResultados() != null) {
                        response.getResultados().forEach(r -> porCaravana.put(r.getId(), r));
                }
                for (EvaluacionCelo evaluacion : evaluaciones) {
                        try {
                                aplicarResultado(evaluacion, porCaravana.get(evaluacion.caravana().getId()));
                        } catch (RuntimeException e) {
                                registrarFalla(evaluacion.telemetria(), evaluacion.correlationId(), e);
                        }
                }
        }

        private void aplicarResultado(EvaluacionCelo evaluacion, CeloPredictLoteResponseDTO.Resultado resultado) {
                if (resultado == null) {
                        throw new IllegalStateException(
                                        "ml-celo no devolvió resultado para la caravana " + evaluacion.caravana().getId());
                }
                if (resultado.getError() != null) {
                        // Lo que /predict habría rechazado con 422: repetirlo daría lo mismo.
                        log.warn("ml-celo rechazó la ventana de la caravana {} (correlationId: {}): {}",
                                        evaluacion.caravana().getId(), evaluacion.correlationId(), resultado.getError());
                        marcar(evaluacion.telemetria(), EstadoInferencia.ERROR);
                        return;
                }
                CeloPredictResponseDTO response = resultado.getPrediccion();
                log.info("Respuesta de microservicio de celo recibida para la caravana {}: {}",
                                evaluacion.caravana().getId(), response);
                marcarCompletados(evaluacion.telemetria());
                if (response != null && response.isEventoCelo()) {
                        generarAlerta(evaluacion.animal(), response);
                }
        }

        private Optional<EvaluacionCelo> sinEvaluar(List<Telemetria> telemetriaList) {
                marcarCompletados(telemetriaList);
                return Optional.empty();
        }

        @SuppressWarnings("null")
        private Optional<EvaluacionCelo> armarEvaluacion(List<Telemetria> telemetriaList, String correlationId) {
                Caravana caravana = telemetriaList.get(0).getCaravana();
                Animal animal = caravana.getAnimal();
                if (animal != null && animal.getSexo() == Sexo.MACHO) {
                        // Un toro no entra en celo: sus lecturas se dan por evaluadas para que no queden PENDIENTE.
                        return sinEvaluar(telemetriaList);
                }
                if (animal != null && alertaRepository.existsByAnimalAndTipoAndTsGeneracionAfter(animal,
                                Alerta.TIPO_CELO, java.time.LocalDateTime.now().minusHours(24))) {
                        log.info("Omitiendo inferencia de celo para animal {} porque ya tiene una alerta reciente de celo (últimas 24hs).",
                                        animal.getId());
                        return sinEvaluar(telemetriaList);
                }

                // La LSTM de ml-celo se entrenó con ventanas de SAMPLES_PER_DAY (288) puntos, 24hs a 5 min, y
                // ml-celo rechaza otro largo con 422. Mismo criterio que salud: telemetriaList son todas las
                // lecturas de las ultimas 24hs (CeloBatchConfig), ordenadas por fechaHora; con mas de 288 van
                // las 288 mas recientes y con menos (uplinks perdidos) puntosParaMl rellena los huecos o, si
                // faltan demasiados, se reintenta con la proxima lectura.
                List<PuntoTelemetriaDTO> serie = puntosParaMl(telemetriaList, LocalDateTime.now().minusHours(24),
                                SAMPLES_PER_DAY, coberturaMinima, huecoMaximoMinutos);
                if (serie.isEmpty()) {
                        log.info(
                                        "Animal {} todavia no tiene una ventana completa de 24hs para evaluar celo ({} lecturas; se exige el {} % de los slots de 5 min y ningun hueco de mas de {} min); se reintenta con la proxima lectura.",
                                        animal != null ? animal.getId() : null, telemetriaList.size(),
                                        Math.round(coberturaMinima * 100), huecoMaximoMinutos);
                        return sinEvaluar(telemetriaList);
                }
                if (serie.size() > SAMPLES_PER_DAY) {
                        serie = serie.subList(serie.size() - SAMPLES_PER_DAY, serie.size());
                }
                return Optional.of(new EvaluacionCelo(caravana, animal, telemetriaList, serie, correlationId));
        }

        @SuppressWarnings("null")
        private void generarAlerta(Animal animal, CeloPredictResponseDTO response) {
                log.info("¡Evento de celo detectado con confianza {}!", response.getConfianzaModelo());

                Alerta alerta = new Alerta();
                alerta.setAnimal(animal);
                alerta.setTipo(Alerta.TIPO_CELO);
                alerta.setSeveridad(SeveridadAlerta.ALTA);
                alerta.setTsGeneracion(java.time.LocalDateTime.now());
                alerta.setDisparador(DisparadorAlerta.CELO);
                alerta.setValorUmbral(0.5);
                alerta.setValorDetectado((double) response.getConfianzaModelo());
                alerta.setEstado(EstadoAlerta.PENDIENTE);
                alerta.setConfianzaModelo(response.getConfianzaModelo());
                alerta.setVentanaOptimaHoras(response.getVentanaOptimaHoras());

                alerta.setAccionRecomendada(
                                "Planificar inseminación artificial dentro de la ventana óptima (entre 6 y 24 horas posteriores a la detección: de "
                                                + alerta.getTsGeneracion().plusHours(6)
                                                                .format(DateTimeFormatter
                                                                                .ofPattern("dd/MM/yyyy HH:mm"))
                                                + " a "
                                                + alerta.getTsGeneracion().plusHours(24)
                                                                .format(DateTimeFormatter
                                                                                .ofPattern("dd/MM/yyyy HH:mm"))
                                                + ")");

                alerta.setVentanaInicioIns(alerta.getTsGeneracion().plusHours(6));
                alerta.setVentanaFinIns(alerta.getTsGeneracion().plusHours(24));

                alerta = alertaRepository.save(alerta);

                EstadoReproductivo nuevoEstado = new EstadoReproductivo();
                nuevoEstado.setAnimal(animal);
                nuevoEstado.setEstado(TipoReproductivo.POSIBLE_CELO);
                nuevoEstado.setOrigen(OrigenEstado.AUTOMATICO);
                nuevoEstado.setFechaRegistro(java.time.LocalDateTime.now());

                if (animal != null && animal.getEstadosReproductivos() != null
                                && !animal.getEstadosReproductivos().isEmpty()) {
                        EstadoReproductivo ultimoEstado = animal.getEstadosReproductivos().get(0);
                        nuevoEstado.setFechaUltParto(ultimoEstado.getFechaUltParto());
                        nuevoEstado.setFechaUltInseminacion(ultimoEstado.getFechaUltInseminacion());
                }

                estadoReproductivoRepository.save(nuevoEstado);

                AlertaEventDTO eventDTO = AlertaEventDTO.builder()
                                .id(alerta.getId())
                                .animalId(animal != null ? animal.getId() : null)
                                .tipo(alerta.getTipo())
                                .severidad(alerta.getSeveridad())
                                .tsGeneracion(alerta.getTsGeneracion())
                                .disparador(alerta.getDisparador())
                                .valorUmbral(alerta.getValorUmbral())
                                .valorDetectado(alerta.getValorDetectado())
                                .estado(alerta.getEstado())
                                .confianzaModelo(alerta.getConfianzaModelo())
                                .ventanaOptimaHoras(alerta.getVentanaOptimaHoras())
                                .nueva(true)
                                .build();

                publicadorDeAlertas.publicar(eventDTO);
                log.info("Alerta de celo {} generada; se publica al commitear", alerta.getId());
        }

        /**
         * Con ml-celo degradado (timeout, 5xx, circuito abierto) no se toca nada: la telemetría sigue PENDIENTE y
         * el próximo ciclo del batch la vuelve a evaluar. Cualquier otra falla (un 4xx, un error al procesar) daría
         * lo mismo al repetirse, así que las lecturas pendientes pasan a ERROR.
         */
        void registrarFalla(List<Telemetria> telemetriaList, String correlationId, RuntimeException e) {
                if (MlServicioDegradadoException.esDegradacion(e)) {
                        log.warn("ml-celo degradado (Correlation-ID: {}): la telemetría queda pendiente para el próximo ciclo. Motivo: {}",
                                        correlationId, e.getMessage());
                        return;
                }
                log.error("No se pudo evaluar celo (Correlation-ID: {}): la telemetría pendiente pasa a ERROR. Motivo: {}",
                                correlationId, e.getMessage(), e);
                marcar(telemetriaList, EstadoInferencia.ERROR);
        }

        private void marcarCompletados(List<Telemetria> telemetriaList) {
                marcar(telemetriaList, EstadoInferencia.COMPLETADO);
        }

        /**
         * Solo las lecturas que estaban pendientes: las demás ya se evaluaron en otro ciclo. Un UPDATE por animal en
         * vez de uno por fila, como salud. Las entidades no se tocan: si se les cambiara el estado, Hibernate volvería
         * a mandar un UPDATE por fila al commitear.
         */
        private void marcar(List<Telemetria> telemetriaList, EstadoInferencia estado) {
                List<Telemetria> pendientes = telemetriaList.stream()
                                .filter(t -> t.getEstadoInferenciaCelo() == EstadoInferencia.PENDIENTE)
                                .toList();
                if (pendientes.isEmpty()) {
                        return;
                }
                LocalDateTime desde = pendientes.stream().map(Telemetria::getFechaHora)
                                .min(Comparator.naturalOrder()).orElseThrow();
                LocalDateTime hasta = pendientes.stream().map(Telemetria::getFechaHora)
                                .max(Comparator.naturalOrder()).orElseThrow();
                telemetriaRepository.marcarEstadoInferenciaCelo(pendientes.get(0).getCaravana(), desde, hasta,
                                pendientes.stream().map(Telemetria::getId).toList(), estado);
        }
}
