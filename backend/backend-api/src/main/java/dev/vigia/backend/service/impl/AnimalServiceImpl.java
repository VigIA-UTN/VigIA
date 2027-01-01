package dev.vigia.backend.service.impl;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Comparator;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.web.multipart.MultipartFile;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import dev.vigia.backend.dto.AlertaResponse;
import dev.vigia.backend.dto.AnimalAisladoResponse;
import dev.vigia.backend.dto.AnimalIndicadoresSaludResponse;
import dev.vigia.backend.dto.AnimalMapaResponse;
import dev.vigia.backend.dto.AnimalMetricaResponse;
import dev.vigia.backend.dto.AnimalRequest;
import dev.vigia.backend.dto.CargaMasivaResponse;
import dev.vigia.backend.dto.CargaMasivaResult;
import dev.vigia.backend.dto.CohesionPuntoSerie;
import dev.vigia.backend.dto.CohesionResponse;
import dev.vigia.backend.dto.AnimalResponse;
import dev.vigia.backend.dto.EstadoReproductivoCsvRequest;
import dev.vigia.backend.dto.EstadoReproductivoParseResult;
import dev.vigia.backend.dto.CargaMasivaEstadoResponse;
import dev.vigia.backend.dto.FilaEstadoInvalida;
import dev.vigia.backend.dto.IndicadorResponse;
import dev.vigia.backend.dto.EstadoReproductivoRequest;
import dev.vigia.backend.dto.EstadoReproductivoResponse;
import dev.vigia.backend.dto.EstadoSaludRequest;
import dev.vigia.backend.dto.EstadoSaludResponse;
import dev.vigia.backend.dto.IntervencionRequest;
import dev.vigia.backend.dto.IntervencionResponse;
import dev.vigia.backend.dto.RegistroPesoRequest;
import dev.vigia.backend.dto.RegistroPesoResponse;
import dev.vigia.backend.model.Alerta;
import dev.vigia.backend.model.AlertaAnimalAislado;
import dev.vigia.backend.model.Animal;
import dev.vigia.backend.model.DisparadorAlerta;
import dev.vigia.backend.model.Establecimiento;
import dev.vigia.backend.model.EstadoAlerta;
import dev.vigia.backend.model.EstadoAnimal;
import dev.vigia.backend.model.EstadoReproductivo;
import dev.vigia.backend.model.OrigenEstado;
import dev.vigia.backend.model.PerfilReferencia;
import dev.vigia.backend.model.RegistroCohesion;
import dev.vigia.backend.model.EstadoSalud;
import dev.vigia.backend.model.Intervencion;
import dev.vigia.backend.model.TipoEstadoSalud;
import dev.vigia.backend.model.TipoIntervencion;
import dev.vigia.backend.model.RegistroPeso;
import dev.vigia.backend.model.RodeoLote;
import dev.vigia.backend.model.Sexo;
import dev.vigia.backend.model.Rol;
import dev.vigia.backend.model.SeveridadAlerta;
import dev.vigia.backend.model.Telemetria;
import dev.vigia.backend.model.TipoReproductivo;
import dev.vigia.backend.model.Usuario;
import dev.vigia.backend.repository.AlertaRepository;
import dev.vigia.backend.repository.AlertaAnimalAisladoRepository;
import dev.vigia.backend.repository.AnimalRepository;
import dev.vigia.backend.repository.EstablecimientoRepository;
import dev.vigia.backend.repository.EstadoReproductivoRepository;
import dev.vigia.backend.repository.IntervencionRepository;
import dev.vigia.backend.repository.RegistroCohesionRepository;
import dev.vigia.backend.repository.RodeoLoteRepository;
import dev.vigia.backend.repository.TelemetriaRepository;
import dev.vigia.backend.repository.PerfilReferenciaRepository;
import dev.vigia.backend.model.Caravana;
import dev.vigia.backend.model.EstadoSensor;
import dev.vigia.backend.repository.CaravanaRepository;
import dev.vigia.backend.repository.UsuarioRepository;
import dev.vigia.backend.repository.EstadoSaludRepository;
import dev.vigia.backend.repository.RegistroPesoRepository;
import dev.vigia.backend.service.AnimalService;
import dev.vigia.backend.service.AsignacionCaravanasExcelService;
import dev.vigia.backend.service.CargaMasivaService;
import dev.vigia.backend.service.CeloDatoDesactualizadoEvaluator;
import dev.vigia.backend.service.EstadoReproductivoCsvService;
import dev.vigia.backend.service.GenealogiaService;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AnimalServiceImpl implements AnimalService {

        private final AnimalRepository animalRepository;
        private final AlertaRepository alertaRepository;
        private final UsuarioRepository usuarioRepository;
        private final EstablecimientoRepository establecimientoRepository;
        private final RodeoLoteRepository rodeoLoteRepository;
        private final EstadoReproductivoRepository estadoReproductivoRepository;
        private final IntervencionRepository intervencionRepository;
        private final TelemetriaRepository telemetriaRepository;
        private final PerfilReferenciaRepository perfilReferenciaRepository;
        private final EstadoSaludRepository estadoSaludRepository;
        private final RegistroPesoRepository registroPesoRepository;
        private final CaravanaRepository caravanaRepository;
        private final CeloDatoDesactualizadoEvaluator datoDesactualizadoEvaluator;
        private final RegistroCohesionRepository cohesionRepository;
        private final AlertaAnimalAisladoRepository alertaAnimalAisladoRepository;

        @Value("${vigia.salud.calibracion-dias:7}")
        private int calibracionDias;

        private static final double SIGMA_AMARILLO_MOVIMIENTO = 1.0;

        private static final double SIGMA_ROJO_MOVIMIENTO = 2.0;

        private static final long HORAS_SIN_DATOS_MOVIMIENTO = 6;
        private static final int DIAS_COHESION_POR_DEFECTO = 7;

        private final CargaMasivaService cargaMasivaService;
        private final GenealogiaService genealogiaService;
        private final EstadoReproductivoCsvService estadoReproductivoCsvService;
        private final AsignacionCaravanasExcelService asignacionCaravanasExcelService;

        @Override
        @Transactional
        @SuppressWarnings("null")
        public AnimalResponse cargarAnimal(String emailProductor, AnimalRequest request) {
                Usuario productorUser = usuarioRepository.findByEmail(emailProductor)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario productor no encontrado."));

                Establecimiento establecimiento = establecimientoRepository.findById(request.getEstablecimientoId())
                                .orElseThrow(() -> new IllegalArgumentException("Establecimiento no encontrado."));

                boolean productorActivoEnEstablecimiento = establecimiento.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(productorUser) && v.isActivo());

                if (!productorActivoEnEstablecimiento) {
                        throw new AccessDeniedException(
                                        "El productor no pertenece a este establecimiento o no está activo.");
                }

                if (animalRepository.existsByIdCaravanaOficialAndEstablecimientoId(request.getIdCaravanaOficial(),
                                request.getEstablecimientoId())) {
                        throw new IllegalArgumentException(
                                        "El identificador ya se encuentra registrado en este establecimiento.");
                }

                if (request.getAlias() != null && !request.getAlias().isBlank()
                                && animalRepository.existsByAliasAndEstablecimientoId(request.getAlias(),
                                                request.getEstablecimientoId())) {
                        throw new IllegalArgumentException(
                                        "El nombre/alias ya se encuentra registrado en este establecimiento.");
                }

                RodeoLote lote = rodeoLoteRepository.findById(request.getRodeoLoteId())
                                .orElseThrow(() -> new IllegalArgumentException("Rodeo lote no encontrado."));
                if (!lote.getEstablecimiento().getId().equals(establecimiento.getId())) {
                        // Un rodeo de otro establecimiento es un recurso ajeno: 403, como el resto de los accesos cruzados.
                        throw new AccessDeniedException("El rodeo no pertenece al establecimiento.");
                }
                if (!lote.isActivo()) {
                        throw new IllegalArgumentException("El rodeo/lote no está activo.");
                }

                Animal animal = new Animal(establecimiento, lote);

                animal.setIdCaravanaOficial(request.getIdCaravanaOficial());
                animal.setAlias(request.getAlias());
                animal.setFechaNacimiento(request.getFechaNacimiento());
                animal.setRaza(request.getRaza());
                if (request.getSexo() != null) {
                        animal.setSexo(request.getSexo());
                }
                // Sin estado, el alta es un animal activo: un estado null lo dejaría fuera del listado.
                animal.setEstadoActual(request.getEstadoActual() != null ? request.getEstadoActual()
                                : EstadoAnimal.ACTIVO);
                genealogiaService.asignarProgenitores(animal, request.getMadreId(), request.getPadreId());

                Animal savedAnimal = animalRepository.save(animal);

                if (request.getPesoInicial() != null) {
                        RegistroPeso registroInicial = new RegistroPeso();
                        registroInicial.setAnimal(savedAnimal);
                        registroInicial.setValorKg(request.getPesoInicial());
                        registroInicial.setUnidad("kg");
                        registroInicial.setFecha(LocalDate.now());
                        registroInicial.setFechaRegistro(java.time.LocalDateTime.now());
                        registroPesoRepository.save(registroInicial);
                }

                if (request.getCaravanaId() != null) {
                        asignarCaravanaInterna(savedAnimal, request.getCaravanaId());
                        savedAnimal = animalRepository.save(savedAnimal);
                }

                return genealogiaService.conProgenitores(mapToResponse(savedAnimal), savedAnimal);
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public AnimalResponse editarAnimal(Long animalId, String emailProductor, AnimalRequest request) {
                Usuario productorUser = usuarioRepository.findByEmail(emailProductor)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario productor no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                Establecimiento establecimientoActual = animal.getEstablecimiento();
                boolean esProductorOEmpleadoDelEstablecimiento = establecimientoActual.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(productorUser) && v.isActivo());

                if (!esProductorOEmpleadoDelEstablecimiento) {
                        throw new AccessDeniedException(
                                        "El productor no pertenece a este establecimiento o no está activo.");
                }

                if (animal.getEstadoActual().equals(EstadoAnimal.INACTIVO)) {
                        throw new IllegalArgumentException("No se puede editar un animal inactivo.");
                }

                Establecimiento nuevoEstablecimiento = establecimientoActual;
                if (!request.getEstablecimientoId().equals(establecimientoActual.getId())) {
                        nuevoEstablecimiento = establecimientoRepository.findById(request.getEstablecimientoId())
                                        .orElseThrow(() -> new IllegalArgumentException(
                                                        "Nuevo establecimiento no encontrado."));

                        boolean activoEnNuevoEstablecimiento = nuevoEstablecimiento.getEmpleados().stream()
                                        .anyMatch(v -> v.getUsuario().equals(productorUser) && v.isActivo());

                        if (!activoEnNuevoEstablecimiento) {
                                throw new AccessDeniedException(
                                                "El productor no pertenece al nuevo establecimiento destino o no está activo.");
                        }
                }

                if (!request.getIdCaravanaOficial().equals(animal.getIdCaravanaOficial()) ||
                                !request.getEstablecimientoId().equals(establecimientoActual.getId())) {

                        if (animalRepository.existsByIdCaravanaOficialAndEstablecimientoId(
                                        request.getIdCaravanaOficial(),
                                        request.getEstablecimientoId())) {
                                throw new IllegalArgumentException(
                                                "El identificador ya se encuentra registrado en el establecimiento destino.");
                        }
                }

                if (request.getAlias() != null && !request.getAlias().isBlank()
                                && (!request.getAlias().equals(animal.getAlias())
                                                || !request.getEstablecimientoId()
                                                                .equals(establecimientoActual.getId()))
                                && animalRepository.existsByAliasAndEstablecimientoId(request.getAlias(),
                                                request.getEstablecimientoId())) {
                        throw new IllegalArgumentException(
                                        "El nombre/alias ya se encuentra registrado en el establecimiento destino.");
                }

                RodeoLote lote = rodeoLoteRepository.findById(request.getRodeoLoteId())
                                .orElseThrow(() -> new IllegalArgumentException("Rodeo lote no encontrado."));
                if (!lote.getEstablecimiento().getId().equals(nuevoEstablecimiento.getId())) {
                        throw new IllegalArgumentException("El rodeo no pertenece al establecimiento destino.");
                }
                boolean cambioDeRodeo = animal.getRodeoLote() == null
                                || !animal.getRodeoLote().getId().equals(lote.getId());
                if (cambioDeRodeo && !lote.isActivo()) {
                        throw new IllegalArgumentException("El rodeo/lote no está activo.");
                }
                animal.setRodeoLote(lote);

                animal.setEstablecimiento(nuevoEstablecimiento);
                animal.setIdCaravanaOficial(request.getIdCaravanaOficial());
                animal.setAlias(request.getAlias());
                animal.setFechaNacimiento(request.getFechaNacimiento());
                animal.setRaza(request.getRaza());
                // Sin sexo en el pedido se conserva el actual: un cliente viejo no convierte un toro en vaca.
                genealogiaService.validarCambioDeSexo(animal, request.getSexo());
                if (request.getSexo() != null) {
                        animal.setSexo(request.getSexo());
                }

                if (request.getCaravanaId() != null) {
                        if (animal.getCaravana() == null
                                        || !animal.getCaravana().getId().equals(request.getCaravanaId())) {
                                asignarCaravanaInterna(animal, request.getCaravanaId());
                        }
                }

                Animal savedAnimal = animalRepository.save(animal);
                return genealogiaService.conProgenitores(mapToResponse(savedAnimal), savedAnimal);
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public void desactivarAnimal(Long animalId, String emailProductor) {
                Usuario productorUser = usuarioRepository.findByEmail(emailProductor)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario productor no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                Establecimiento establecimiento = animal.getEstablecimiento();

                boolean esProductorOEmpleadoDelEstablecimiento = establecimiento.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(productorUser) && v.isActivo());

                if (!esProductorOEmpleadoDelEstablecimiento) {
                        throw new AccessDeniedException(
                                        "El productor no pertenece a este establecimiento o no está activo.");
                }

                if (animal.getEstadoActual().equals(EstadoAnimal.INACTIVO)) {
                        throw new IllegalArgumentException("El animal no está activo.");
                }

                if (animal.getCaravana() != null) {
                        Caravana caravana = animal.getCaravana();
                        caravana.setEstadoSensor(EstadoSensor.DISPONIBLE);
                        caravana.setActivo(false);
                        caravanaRepository.save(caravana);
                        animal.setCaravana(null);
                }

                animal.setEstadoActual(EstadoAnimal.INACTIVO);
                animalRepository.save(animal);
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public AnimalResponse getAnimalById(Long animalId, String emailProductor) {
                Usuario productorUser = usuarioRepository.findByEmail(emailProductor)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario productor no encontrado."));
                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                Establecimiento establecimiento = animal.getEstablecimiento();

                boolean esProductorOEmpleadoDelEstablecimiento = establecimiento.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(productorUser) && v.isActivo());

                if (!esProductorOEmpleadoDelEstablecimiento && !productorUser.getRol().equals(Rol.ADMINISTRADOR)) {
                        throw new AccessDeniedException(
                                        "El productor no pertenece a este establecimiento o no está activo.");
                }

                return genealogiaService.conProgenitores(mapToResponse(animal), animal);
        }

        @Override
        public List<AnimalResponse> getAllAnimales() {
                List<Animal> animales = animalRepository.findAll();
                return animales.stream().map(this::mapToResponse).toList();
        }

        private record Calibracion(boolean enCurso, int diasRestantes) {
        }

        /**
         * Misma regla que SaludDetectorStrategyImpl en el worker: el animal calibra hasta tener perfil de salud,
         * con los primeros N días de datos de su caravana desde el día en que se le asignó. Null si no tiene
         * perfil ni caravana: no hay calibración que mostrar.
         */
        private Calibracion calibracion(Animal animal) {
                if (perfilReferenciaRepository.existsByAnimal(animal)) {
                        return new Calibracion(false, 0);
                }
                Caravana caravana = animal.getCaravana();
                if (caravana == null) {
                        return null;
                }
                LocalDateTime desdeAsignacion = caravana.getFechaAsignacion() != null
                                ? caravana.getFechaAsignacion().atStartOfDay()
                                : LocalDate.EPOCH.atStartOfDay();
                return calibracionEnCurso(telemetriaRepository
                                .findFirstByCaravanaAndFechaHoraGreaterThanEqualOrderByFechaHoraAsc(caravana, desdeAsignacion)
                                .map(Telemetria::getFechaHora)
                                .orElse(null));
        }

        /** Calibración en curso a partir del primer dato desde la asignación (null: la caravana todavía no transmitió). */
        private Calibracion calibracionEnCurso(LocalDateTime primerDato) {
                if (primerDato == null) {
                        return new Calibracion(true, calibracionDias);
                }
                LocalDate fin = primerDato.plusDays(calibracionDias).toLocalDate();
                // 0 también si ya pasó y el worker todavía no armó el perfil: "finaliza hoy"
                return new Calibracion(true, (int) Math.max(0, ChronoUnit.DAYS.between(LocalDate.now(), fin)));
        }

        /**
         * Listado y mapa: la calibración de cada animal, con la misma regla que {@link #calibracion(Animal)} pero
         * en dos consultas. Los animales sin perfil ni caravana no quedan en el Map.
         */
        private Map<Long, Calibracion> calibracionPorAnimal(List<Animal> animales) {
                if (animales.isEmpty()) {
                        return Map.of();
                }
                Set<Long> conPerfil = perfilReferenciaRepository.findAnimalIdsConPerfil(
                                animales.stream().map(Animal::getId).collect(Collectors.toList()));
                List<Long> caravanasCalibrando = animales.stream()
                                .filter(a -> !conPerfil.contains(a.getId()) && a.getCaravana() != null)
                                .map(a -> a.getCaravana().getId())
                                .collect(Collectors.toList());
                Map<Long, LocalDateTime> primerDatoPorCaravana = caravanasCalibrando.isEmpty() ? Map.of()
                                : telemetriaRepository.findPrimerDatoDesdeAsignacion(caravanasCalibrando).stream()
                                                .collect(Collectors.toMap(TelemetriaRepository.PrimerDato::getCaravanaId,
                                                                TelemetriaRepository.PrimerDato::getFechaHora));

                Map<Long, Calibracion> resultado = new HashMap<>();
                for (Animal animal : animales) {
                        if (conPerfil.contains(animal.getId())) {
                                resultado.put(animal.getId(), new Calibracion(false, 0));
                        } else if (animal.getCaravana() != null) {
                                resultado.put(animal.getId(), calibracionEnCurso(
                                                primerDatoPorCaravana.get(animal.getCaravana().getId())));
                        }
                }
                return resultado;
        }

        private AnimalResponse mapToResponse(Animal animal) {
                EstadoSalud ultimoEstadoSalud = animal.getEstadosSalud().stream()
                                .findFirst()
                                .orElse(null);
                return mapToResponse(animal, ultimoEstadoSalud != null ? ultimoEstadoSalud.getEstado() : null,
                                calibracion(animal));
        }

        /**
         * Listado: arma todos los animales con dos consultas más (estado de salud actual y primer dato de las
         * caravanas que calibran). Espera los animales como los trae el listado, con lote, caravana, perfil y estados
         * reproductivos cargados.
         */
        private List<AnimalResponse> mapToResponses(List<Animal> animales) {
                Map<Long, TipoEstadoSalud> saludPorAnimal = new HashMap<>();
                if (!animales.isEmpty()) {
                        estadoSaludRepository.findUltimoPorAnimal(animales.stream().map(Animal::getId).toList())
                                        .forEach(e -> saludPorAnimal.put(e.getAnimalId(),
                                                        TipoEstadoSalud.valueOf(e.getEstado())));
                }
                Map<Long, Calibracion> calibracionPorAnimal = calibracionPorAnimal(animales);
                return animales.stream()
                                .map(a -> mapToResponse(a, saludPorAnimal.get(a.getId()),
                                                calibracionPorAnimal.get(a.getId())))
                                .collect(Collectors.toList());
        }

        private AnimalResponse mapToResponse(Animal animal, TipoEstadoSalud estadoSalud, Calibracion calibracion) {
                EstadoReproductivo ultimoEstado = animal.getEstadosReproductivos().stream()
                                .findFirst()
                                .orElse(null);

                AnimalResponse.AnimalResponseBuilder builder = AnimalResponse.builder()
                                .id(animal.getId())
                                .idCaravanaOficial(animal.getIdCaravanaOficial())
                                .alias(animal.getAlias())
                                .fechaNacimiento(animal.getFechaNacimiento())
                                .raza(animal.getRaza())
                                .sexo(animal.getSexo())
                                .individuoId(animal.getIndividuo() != null ? animal.getIndividuo().getId() : null)
                                .estadoActual(animal.getEstadoActual())
                                .rodeoLoteId(animal.getRodeoLote() != null ? animal.getRodeoLote().getId() : null)
                                .rodeoLoteNombre(animal.getRodeoLote() != null ? animal.getRodeoLote().getNombre()
                                                : null)
                                .establecimientoId(
                                                animal.getEstablecimiento() != null
                                                                ? animal.getEstablecimiento().getId()
                                                                : null)
                                .fechaAlta(animal.getFechaAlta())
                                .estadoReproductivo(ultimoEstado != null ? ultimoEstado.getEstado() : null)
                                .fechaUltimoParto(ultimoEstado != null ? ultimoEstado.getFechaUltParto() : null)
                                .fechaUltimaInseminacion(
                                                ultimoEstado != null ? ultimoEstado.getFechaUltInseminacion() : null)
                                .estadoSalud(estadoSalud);

                if (animal.getCaravana() != null) {
                        Caravana c = animal.getCaravana();
                        builder.caravanaId(c.getId())
                                        .caravanaDevEui(c.getDevEui())
                                        .caravanaCodigo(c.getCodigo())
                                        .caravanaAlias(c.getAlias())
                                        .caravanaEstado(c.getEstadoSensor())
                                        .caravanaUltimaSenial(c.getUltimaSenial())
                                        .caravanaBateria(c.getBateria());
                }

                if (calibracion != null) {
                        builder.enCalibracion(calibracion.enCurso())
                                        .diasRestantesCalibracion(calibracion.diasRestantes());
                }
                return builder.build();
        }

        @Override
        @org.springframework.transaction.annotation.Transactional(readOnly = true)
        @SuppressWarnings("null")
        public List<AnimalResponse> listarAnimales(String emailUsuario, Long establecimientoId) {

                Usuario usuario = usuarioRepository.findByEmail(emailUsuario)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                if (usuario.getRol().equals(Rol.ADMINISTRADOR)) {
                        return mapToResponses(animalRepository.findByEstadoActualNot(EstadoAnimal.INACTIVO));
                }

                List<Establecimiento> establecimientos = establecimientoRepository
                                .findActiveEstablecimientoByUsuarioEmail(emailUsuario);

                if (establecimientos.isEmpty()) {
                        throw new IllegalArgumentException(
                                        "El usuario no pertenece a ningún establecimiento activo.");
                }

                if (establecimientoId != null) {
                        boolean pertenece = establecimientos.stream()
                                        .anyMatch(e -> e.getId().equals(establecimientoId));
                        if (!pertenece) {
                                throw new org.springframework.security.access.AccessDeniedException(
                                                "No tiene acceso a este establecimiento");
                        }
                        return mapToResponses(animalRepository
                                        .findByEstablecimientoIdInAndEstadoActualNot(List.of(establecimientoId),
                                                        EstadoAnimal.INACTIVO));
                }

                List<Long> establecimientoIds = establecimientos.stream()
                                .map(Establecimiento::getId)
                                .collect(Collectors.toList());

                return mapToResponses(animalRepository
                                .findByEstablecimientoIdInAndEstadoActualNot(establecimientoIds, EstadoAnimal.INACTIVO));
        }

        @Override
        @org.springframework.transaction.annotation.Transactional(readOnly = true)
        @SuppressWarnings("null")
        public List<AnimalMapaResponse> getPosicionesMapa(String emailUsuario, Long establecimientoId) {
                Usuario usuario = usuarioRepository.findByEmail(emailUsuario)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                List<Animal> animales;
                if (usuario.getRol().equals(Rol.ADMINISTRADOR)) {
                        animales = establecimientoId != null
                                        ? animalRepository.findByEstablecimientoIdInAndEstadoActualNot(
                                                        List.of(establecimientoId), EstadoAnimal.INACTIVO)
                                        : animalRepository.findByEstadoActualNot(EstadoAnimal.INACTIVO);
                } else {
                        List<Establecimiento> establecimientos = establecimientoRepository
                                        .findActiveEstablecimientoByUsuarioEmail(emailUsuario);

                        if (establecimientos.isEmpty()) {
                                throw new IllegalArgumentException(
                                                "El usuario no pertenece a ningún establecimiento activo.");
                        }

                        if (establecimientoId != null) {
                                boolean pertenece = establecimientos.stream()
                                                .anyMatch(e -> e.getId().equals(establecimientoId));
                                if (!pertenece) {
                                        throw new AccessDeniedException("No tiene acceso a este establecimiento");
                                }
                                animales = animalRepository.findByEstablecimientoIdInAndEstadoActualNot(
                                                List.of(establecimientoId), EstadoAnimal.INACTIVO);
                        } else {
                                List<Long> establecimientoIds = establecimientos.stream()
                                                .map(Establecimiento::getId)
                                                .collect(Collectors.toList());
                                animales = animalRepository.findByEstablecimientoIdInAndEstadoActualNot(
                                                establecimientoIds, EstadoAnimal.INACTIVO);
                        }
                }

                LocalDateTime hace15Minutos = LocalDateTime.now().minusMinutes(15);

                List<Long> caravanaIds = animales.stream()
                                .filter(a -> a.getCaravana() != null)
                                .map(a -> a.getCaravana().getId())
                                .collect(Collectors.toList());
                Map<Long, Telemetria> ultimaPorCaravana = caravanaIds.isEmpty() ? Map.of()
                                : telemetriaRepository.findUltimaPorCaravana(caravanaIds).stream()
                                                .collect(Collectors.toMap(t -> t.getCaravana().getId(), t -> t));
                Map<Long, Calibracion> calibracionPorAnimal = calibracionPorAnimal(animales);
                Map<Long, List<Alerta>> alertasPorAnimal = alertasPendientesPorAnimal(
                                animales.stream().map(Animal::getId).collect(Collectors.toList()));
                Map<Long, List<AnimalAisladoResponse>> aisladosPorAlerta = animalesAisladosPorAlerta(alertasPorAnimal);

                return animales.stream().map(animal -> {
                        AnimalMapaResponse.AnimalMapaResponseBuilder builder = AnimalMapaResponse.builder()
                                        .id(animal.getId())
                                        .identificador(animal.getIdCaravanaOficial());
                        Calibracion calibracion = calibracionPorAnimal.get(animal.getId());
                        if (calibracion != null) {
                                builder.enCalibracion(calibracion.enCurso())
                                                .diasRestantesCalibracion(calibracion.diasRestantes());
                        }

                        Telemetria t = animal.getCaravana() != null
                                        ? ultimaPorCaravana.get(animal.getCaravana().getId())
                                        : null;
                        if (t != null) {
                                builder.latitud(t.getLatitud());
                                builder.longitud(t.getLongitud());
                                builder.tsUltimaPosicion(t.getFechaHora());
                                builder.sinDatosRecientes(t.getFechaHora().isBefore(hace15Minutos));
                        } else {
                                builder.sinDatosRecientes(true);
                        }

                        builder.alertasAnimal(alertasPorAnimal.getOrDefault(animal.getId(), List.of()).stream()
                                        .map(alerta -> alertaToAlertaResponse(alerta, aisladosPorAlerta))
                                        .collect(Collectors.toList()));

                        return builder.build();
                }).collect(Collectors.toList());
        }

        /** Mismas reglas en el alta manual, la edición y la carga masiva de estados reproductivos. */
        private static void validarAptaParaEstadoReproductivo(Animal animal) {
                if (animal.getEstadoActual().equals(EstadoAnimal.INACTIVO)) {
                        throw new IllegalArgumentException("El animal no está activo.");
                }
                if (animal.getSexo() == Sexo.MACHO) {
                        throw new IllegalArgumentException("Los estados reproductivos son solo para hembras.");
                }
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public EstadoReproductivoResponse registrarEstadoReproductivo(Long animalId, String emailProductor,
                        EstadoReproductivoRequest request) {
                Usuario productorUser = usuarioRepository.findByEmail(emailProductor)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario productor no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                Establecimiento establecimiento = animal.getEstablecimiento();

                boolean productorActivoEnEstablecimiento = establecimiento.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(productorUser) && v.isActivo());

                if (!productorActivoEnEstablecimiento) {
                        throw new AccessDeniedException(
                                        "El productor no pertenece a este establecimiento o no está activo.");
                }

                validarAptaParaEstadoReproductivo(animal);

                LocalDate hoy = LocalDate.now();
                if (request.getFechaUltimoParto() != null && request.getFechaUltimoParto().isAfter(hoy)) {
                        throw new IllegalArgumentException("La fecha de último parto no puede ser futura.");
                }
                if (request.getFechaUltimaInseminacion() != null && request.getFechaUltimaInseminacion().isAfter(hoy)) {
                        throw new IllegalArgumentException("La fecha de última inseminación no puede ser futura.");
                }

                EstadoReproductivo estado = new EstadoReproductivo();
                estado.setAnimal(animal);
                estado.setUsuarioRegistrador(productorUser);
                estado.setEstado(request.getEstado());
                estado.setFechaUltParto(request.getFechaUltimoParto());
                estado.setFechaUltInseminacion(request.getFechaUltimaInseminacion());
                estado.setOrigen(OrigenEstado.MANUAL);
                estado.setFechaRegistro(LocalDateTime.now());

                EstadoReproductivo saved = estadoReproductivoRepository.save(estado);

                if (request.getEstado() == TipoReproductivo.CELO) {
                        Alerta alertaCelo = new Alerta();
                        alertaCelo.setAnimal(animal);
                        alertaCelo.setTipo("Celo Registrado Manualmente");
                        alertaCelo.setSeveridad(SeveridadAlerta.ALTA);
                        alertaCelo.setTsGeneracion(LocalDateTime.now());
                        alertaCelo.setDisparador(DisparadorAlerta.CELO);
                        alertaCelo.setValorUmbral(1.0);
                        alertaCelo.setValorDetectado(1.0);
                        alertaCelo.setEstado(EstadoAlerta.PENDIENTE);
                        alertaCelo.setConfianzaModelo(1.0f);
                        alertaCelo.setVentanaInicioIns(LocalDateTime.now().plusHours(6));
                        alertaCelo.setVentanaFinIns(LocalDateTime.now().plusHours(24));
                        alertaRepository.save(alertaCelo);
                }

                String registradoPor = productorUser.getNombre();
                if (productorUser.getApellido() != null && !productorUser.getApellido().isEmpty()) {
                        registradoPor += " " + productorUser.getApellido();
                } else if (registradoPor == null || registradoPor.isEmpty()) {
                        registradoPor = productorUser.getEmail();
                }

                return EstadoReproductivoResponse.builder()
                                .id(saved.getId())
                                .animalId(animal.getId())
                                .estado(saved.getEstado().name())
                                .fechaUltimoParto(saved.getFechaUltParto())
                                .fechaUltimaInseminacion(saved.getFechaUltInseminacion())
                                .origen(saved.getOrigen().name())
                                .fechaRegistro(saved.getFechaRegistro())
                                .registradoPor(registradoPor)
                                .build();
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public EstadoReproductivoResponse editarEstadoReproductivo(Long animalId, Long estadoId, String emailProductor,
                        EstadoReproductivoRequest request) {
                Usuario productorUser = usuarioRepository.findByEmail(emailProductor)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario productor no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                Establecimiento establecimiento = animal.getEstablecimiento();

                boolean productorActivoEnEstablecimiento = establecimiento.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(productorUser) && v.isActivo());

                if (!productorActivoEnEstablecimiento) {
                        throw new AccessDeniedException(
                                        "El productor no pertenece a este establecimiento o no está activo.");
                }

                validarAptaParaEstadoReproductivo(animal);

                EstadoReproductivo estado = estadoReproductivoRepository.findById(estadoId)
                                .orElseThrow(() -> new IllegalArgumentException("Estado reproductivo no encontrado."));

                if (!estado.getAnimal().getId().equals(animalId)) {
                        // Si el estado es de un animal de otro establecimiento es un acceso cruzado (403); si es de
                        // otro animal del mismo, un dato mal armado (400).
                        if (!estado.getAnimal().getEstablecimiento().getId().equals(animal.getEstablecimiento().getId())) {
                                throw new AccessDeniedException("El estado reproductivo no pertenece a este establecimiento.");
                        }
                        throw new IllegalArgumentException("El estado reproductivo no pertenece a este animal.");
                }

                LocalDate hoy = LocalDate.now();
                if (request.getFechaUltimoParto() != null && request.getFechaUltimoParto().isAfter(hoy)) {
                        throw new IllegalArgumentException("La fecha de último parto no puede ser futura.");
                }
                if (request.getFechaUltimaInseminacion() != null && request.getFechaUltimaInseminacion().isAfter(hoy)) {
                        throw new IllegalArgumentException("La fecha de última inseminación no puede ser futura.");
                }

                estado.setEstado(request.getEstado());
                estado.setFechaUltParto(request.getFechaUltimoParto());
                estado.setFechaUltInseminacion(request.getFechaUltimaInseminacion());
                estado.setUsuarioRegistrador(productorUser);

                EstadoReproductivo saved = estadoReproductivoRepository.save(estado);

                String registradoPor = productorUser.getNombre();
                if (productorUser.getApellido() != null && !productorUser.getApellido().isEmpty()) {
                        registradoPor += " " + productorUser.getApellido();
                } else if (registradoPor == null || registradoPor.isEmpty()) {
                        registradoPor = productorUser.getEmail();
                }

                return EstadoReproductivoResponse.builder()
                                .id(saved.getId())
                                .animalId(animal.getId())
                                .estado(saved.getEstado().name())
                                .fechaUltimoParto(saved.getFechaUltParto())
                                .fechaUltimaInseminacion(saved.getFechaUltInseminacion())
                                .origen(saved.getOrigen().name())
                                .fechaRegistro(saved.getFechaRegistro())
                                .registradoPor(registradoPor)
                                .build();
        }

        // Sin @Transactional a propósito: procesarCargaMasiva marca su transacción rollback-only cuando hay
        // filas con error y devuelve la lista de errores; una transacción externa lo convertiría en un 500
        // (UnexpectedRollbackException).
        @Override
        @SuppressWarnings("null")
        public CargaMasivaResponse cargarAnimalesExcel(MultipartFile file, Long establecimientoId,
                        String emailProductor)
                        throws IOException {

                CargaMasivaResult result = cargaMasivaService.procesarCargaMasiva(file, establecimientoId,
                                emailProductor);

                List<AnimalResponse> animalesResponse = result.getAnimalesExitosos().stream()
                                .map(this::mapToResponse)
                                .collect(Collectors.toList());

                return CargaMasivaResponse.builder()
                                .procesados(result.getProcesados())
                                .fallidos(result.getFallidos())
                                .exitosos(result.getAnimalesExitosos().size())
                                .animales(animalesResponse)
                                .errores(result.getErrores())
                                .build();
        }

        @Override
        @SuppressWarnings("null")
        @Transactional
        public CargaMasivaEstadoResponse cargarEstadosMasivo(MultipartFile file, Long establecimientoId,
                        String emailProductor)
                        throws IOException {

                Usuario productorUser = usuarioRepository.findByEmail(emailProductor)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario productor no encontrado."));

                Establecimiento establecimientoSeleccionado = establecimientoRepository.findById(establecimientoId)
                                .orElseThrow(() -> new IllegalArgumentException("Establecimiento no encontrado."));

                boolean productorActivoEnEstablecimiento = establecimientoSeleccionado.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(productorUser) && v.isActivo());

                if (!productorActivoEnEstablecimiento) {
                        throw new AccessDeniedException(
                                        "El productor no pertenece al establecimiento seleccionado.");
                }

                EstadoReproductivoParseResult parseResult = estadoReproductivoCsvService.parseAndValidate(file);

                int exitosos = 0;
                List<FilaEstadoInvalida> errores = parseResult.getInvalidos();

                for (EstadoReproductivoCsvRequest fila : parseResult.getValidos()) {
                        try {
                                Animal animal = null;
                                if (fila.getIdCaravana() != null && !fila.getIdCaravana().isEmpty()) {
                                        animal = animalRepository
                                                        .findByIdCaravanaOficialAndEstablecimientoId(
                                                                        fila.getIdCaravana(), establecimientoId)
                                                        .orElse(null);
                                }
                                if (animal == null && fila.getAlias() != null && !fila.getAlias().isEmpty()) {
                                        animal = animalRepository
                                                        .findByAliasAndEstablecimientoId(fila.getAlias(),
                                                                        establecimientoId)
                                                        .orElse(null);
                                }

                                if (animal == null) {
                                        throw new IllegalArgumentException(
                                                        "Animal no encontrado con los identificadores proporcionados en este establecimiento.");
                                }

                                validarAptaParaEstadoReproductivo(animal);

                                EstadoReproductivo estado = new EstadoReproductivo();
                                estado.setAnimal(animal);
                                estado.setUsuarioRegistrador(productorUser);
                                estado.setEstado(fila.getEstado());
                                estado.setFechaUltParto(fila.getFechaUltimoParto());
                                estado.setFechaUltInseminacion(fila.getFechaUltimaInseminacion());
                                estado.setOrigen(OrigenEstado.CARGA_MASIVA);
                                estado.setFechaRegistro(LocalDateTime.now());

                                estadoReproductivoRepository.save(estado);
                                exitosos++;
                        } catch (Exception e) {
                                // Una fila que identifica al animal por alias trae la caravana vacía, no null.
                                String animalIdentifier = fila.getIdCaravana() != null && !fila.getIdCaravana().isBlank()
                                                ? fila.getIdCaravana()
                                                : fila.getAlias();
                                errores.add(new FilaEstadoInvalida(fila.getFila(),
                                                animalIdentifier + ": " + e.getMessage()));
                        }
                }

                // Los errores del parseo y los del registro quedan juntos, en el orden del archivo.
                errores.sort(Comparator.comparingInt(FilaEstadoInvalida::getFila));

                if (!errores.isEmpty()) {
                        try {
                                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                        } catch (org.springframework.transaction.NoTransactionException e) {
                        }
                        exitosos = 0;
                }

                return CargaMasivaEstadoResponse.builder()
                                .procesados(parseResult.getProcesados())
                                .exitosos(exitosos)
                                .fallidos(errores.size())
                                .errores(errores)
                                .build();
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public List<EstadoReproductivoResponse> listarEstadosReproductivos(Long animalId, String emailUsuario) {
                Usuario usuario = usuarioRepository.findByEmail(emailUsuario)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                Establecimiento establecimiento = animal.getEstablecimiento();

                boolean tieneAcceso = establecimiento.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(usuario) && v.isActivo())
                                || usuario.getRol().equals(Rol.ADMINISTRADOR);

                if (!tieneAcceso) {
                        throw new AccessDeniedException(
                                        "No tiene acceso a los datos de este animal.");
                }

                List<EstadoReproductivoResponse> historial = new ArrayList<>();

                animal.getEstadosReproductivos().forEach(e -> historial.add(EstadoReproductivoResponse.builder()
                                .id(e.getId())
                                .animalId(animal.getId())
                                .estado(e.getEstado() != null ? e.getEstado().name() : null)
                                .fechaUltimoParto(e.getFechaUltParto())
                                .fechaUltimaInseminacion(e.getFechaUltInseminacion())
                                .origen(e.getOrigen() != null ? e.getOrigen().name() : null)
                                .fechaRegistro(e.getFechaRegistro())
                                .registradoPor(formatNombreUsuario(e.getUsuarioRegistrador()))
                                .build()));

                historial.sort(java.util.Comparator.comparing(
                                EstadoReproductivoResponse::getFechaRegistro,
                                java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())));

                return historial;
        }

        private String formatNombreUsuario(Usuario usuario) {
                if (usuario == null) {
                        return null;
                }
                String nombre = usuario.getNombre();
                if (usuario.getApellido() != null && !usuario.getApellido().isEmpty()) {
                        nombre = (nombre != null ? nombre : "") + " " + usuario.getApellido();
                }
                if (nombre == null || nombre.isBlank()) {
                        nombre = usuario.getEmail();
                }
                return nombre;
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public List<IntervencionResponse> listarIntervenciones(Long animalId,
                        String emailUsuario) {
                Usuario usuario = usuarioRepository.findByEmail(emailUsuario)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                Establecimiento establecimiento = animal.getEstablecimiento();

                boolean tieneAcceso = establecimiento.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(usuario) && v.isActivo())
                                || usuario.getRol().equals(Rol.ADMINISTRADOR);

                if (!tieneAcceso) {
                        throw new AccessDeniedException(
                                        "No tiene acceso a los datos de este animal.");
                }

                return intervencionRepository.findByAnimalIdOrderByFechaHoraDesc(animalId).stream()
                                .map(this::toIntervencionResponse)
                                .collect(Collectors.toList());
        }

        /**
         * Registra una intervención sobre un animal sin alerta asociada. No genera
         * estados derivados (a diferencia de intervenir una alerta).
         */
        @Override
        @Transactional
        @SuppressWarnings("null")
        public IntervencionResponse registrarIntervencion(Long animalId, String emailUsuario,
                        IntervencionRequest request) {
                Usuario usuario = usuarioRepository.findByEmail(emailUsuario)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                validarAccesoEstablecimiento(usuario, animal.getEstablecimiento());

                if (animal.getEstadoActual() == EstadoAnimal.INACTIVO) {
                        throw new IllegalArgumentException(
                                        "No se pueden registrar intervenciones en animales inactivos.");
                }

                if (request.getTipo() == null) {
                        throw new IllegalArgumentException("El tipo de intervención es obligatorio.");
                }
                if (request.getTipo() == TipoIntervencion.INSEMINACION) {
                        throw new IllegalArgumentException(
                                        "Las inseminaciones no se registran como intervención manual.");
                }

                String descripcion = request.getDescripcion() != null ? request.getDescripcion().trim() : "";
                if (descripcion.isEmpty()) {
                        throw new IllegalArgumentException("La descripción es obligatoria.");
                }
                if (descripcion.length() > 1000) {
                        throw new IllegalArgumentException("La descripción no puede superar los 1000 caracteres.");
                }

                LocalDateTime ahora = LocalDateTime.now();
                // 1 min de tolerancia por diferencias de reloj entre navegador y servidor.
                if (request.getFechaHora() != null && request.getFechaHora().isAfter(ahora.plusMinutes(1))) {
                        throw new IllegalArgumentException("La fecha y hora de la intervención no puede ser futura.");
                }

                Intervencion intervencion = new Intervencion();
                intervencion.setAnimal(animal);
                intervencion.setInterventor(usuario);
                intervencion.setTipo(request.getTipo());
                intervencion.setDescripcion(descripcion);
                intervencion.setFechaHora(request.getFechaHora() != null ? request.getFechaHora() : ahora);

                return toIntervencionResponse(intervencionRepository.save(intervencion));
        }

        private IntervencionResponse toIntervencionResponse(Intervencion i) {
                String interventorStr = i.getInterventor().getNombre();
                if (i.getInterventor().getApellido() != null
                                && !i.getInterventor().getApellido().isEmpty()) {
                        interventorStr += " " + i.getInterventor().getApellido();
                }
                if (interventorStr == null || interventorStr.isBlank()) {
                        interventorStr = i.getInterventor().getEmail();
                }

                return IntervencionResponse.builder()
                                .id(i.getId())
                                .alertaId(i.getAlerta() != null ? i.getAlerta().getId() : null)
                                .animalId(i.getAnimal().getId())
                                .interventor(interventorStr)
                                .descripcion(i.getDescripcion())
                                .fechaHora(i.getFechaHora())
                                .tipo(i.getTipo())
                                .build();
        }

        private AlertaResponse alertaToAlertaResponse(Alerta alerta,
                        Map<Long, List<AnimalAisladoResponse>> aisladosPorAlerta) {
                boolean aplicaAviso = datoDesactualizadoEvaluator.aplica(alerta.getDisparador(), alerta.getTipo(),
                                alerta.getEstado());
                LocalDateTime ultimaSenial = aplicaAviso && alerta.getAnimal() != null
                                && alerta.getAnimal().getCaravana() != null
                                                ? alerta.getAnimal().getCaravana().getUltimaSenial()
                                                : null;
                return AlertaResponse.builder()
                                .id(alerta.getId())
                                .tipo(alerta.getTipo())
                                .subtipo(alerta.getTipo())
                                .animalId(alerta.getAnimal() != null ? alerta.getAnimal().getId() : null)
                                .animalIdentificador(alerta.getAnimal() != null ? alerta.getAnimal().getIdCaravanaOficial() : null)
                                .animalAlias(alerta.getAnimal() != null ? alerta.getAnimal().getAlias() : null)
                                .tsGeneracion(alerta.getTsGeneracion())
                                .latitud(alerta.getLatitud())
                                .longitud(alerta.getLongitud())
                                .estado(alerta.getEstado())
                                .severidad(alerta.getSeveridad().name())
                                .caravanaUltimaSenial(ultimaSenial)
                                .datoPosiblementeDesactualizado(datoDesactualizadoEvaluator.esDatoDesactualizado(
                                                alerta.getDisparador(), alerta.getTipo(), alerta.getEstado(),
                                                ultimaSenial))
                                .horasUmbralDatoDesactualizado(datoDesactualizadoEvaluator.getHorasUmbral())
                                .animalesAislados(alerta.getDisparador() == DisparadorAlerta.AISLAMIENTO_SOCIAL
                                                ? aisladosPorAlerta.getOrDefault(alerta.getId(), List.of())
                                                : null)
                                .build();
        }

        /**
         * Alertas pendientes de cada animal del mapa: las propias y las de aislamiento que lo listan (aunque ya haya
         * vuelto), ALTA primero. Dos consultas para todo el listado.
         */
        private Map<Long, List<Alerta>> alertasPendientesPorAnimal(Collection<Long> animalIds) {
                if (animalIds.isEmpty()) {
                        return Map.of();
                }
                Map<Long, Map<Long, Alerta>> porAnimal = new HashMap<>();
                for (Alerta alerta : alertaRepository.findPendientesDeAnimales(animalIds)) {
                        porAnimal.computeIfAbsent(alerta.getAnimal().getId(), id -> new LinkedHashMap<>())
                                        .put(alerta.getId(), alerta);
                }
                for (AlertaAnimalAislado listado : alertaAnimalAisladoRepository
                                .findListadosEnAlertasPendientes(animalIds)) {
                        porAnimal.computeIfAbsent(listado.getAnimal().getId(), id -> new LinkedHashMap<>())
                                        .putIfAbsent(listado.getAlerta().getId(), listado.getAlerta());
                }
                Comparator<Alerta> porSeveridad = Comparator.comparingInt(a -> a.getSeveridad() == SeveridadAlerta.ALTA
                                ? 1
                                : a.getSeveridad() == SeveridadAlerta.MEDIA ? 2 : 3);
                Map<Long, List<Alerta>> resultado = new HashMap<>();
                porAnimal.forEach((animalId, alertas) -> resultado.put(animalId,
                                alertas.values().stream().sorted(porSeveridad).toList()));
                return resultado;
        }

        /** Animales aislados de cada alerta de aislamiento del mapa, en una sola consulta. */
        private Map<Long, List<AnimalAisladoResponse>> animalesAisladosPorAlerta(
                        Map<Long, List<Alerta>> alertasPorAnimal) {
                Map<Long, Alerta> aislamientos = new HashMap<>();
                alertasPorAnimal.values().forEach(alertas -> alertas.stream()
                                .filter(a -> a.getDisparador() == DisparadorAlerta.AISLAMIENTO_SOCIAL)
                                .forEach(a -> aislamientos.putIfAbsent(a.getId(), a)));
                if (aislamientos.isEmpty()) {
                        return Map.of();
                }
                return alertaAnimalAisladoRepository.findByAlerta_IdInOrderBySegundosFueraDesc(aislamientos.keySet())
                                .stream()
                                .collect(Collectors.groupingBy(episodio -> episodio.getAlerta().getId(),
                                                Collectors.mapping(episodio -> AnimalAisladoResponse.from(episodio,
                                                                aislamientos.get(episodio.getAlerta().getId())
                                                                                .getValorUmbral()),
                                                                Collectors.toList())));
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public List<AnimalMetricaResponse> getMetricasAnimal(Long animalId, String emailUsuario) {
                Usuario usuario = usuarioRepository.findByEmail(emailUsuario)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                Establecimiento establecimiento = animal.getEstablecimiento();

                boolean tieneAcceso = establecimiento.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(usuario) && v.isActivo());

                if (!tieneAcceso) {
                        throw new AccessDeniedException(
                                        "No tiene acceso a los datos de este animal.");
                }

                List<AnimalMetricaResponse> result = new java.util.ArrayList<>();
                LocalDate hoy = LocalDate.now();
                LocalDate hace7Dias = hoy.minusDays(6);

                if (animal.getCaravana() == null) {
                        for (int i = 0; i < 7; i++) {
                                result.add(AnimalMetricaResponse.builder()
                                                .fecha(hace7Dias.plusDays(i))
                                                .sinDatos(true)
                                                .build());
                        }
                        return result;
                }

                // La telemetría es de la caravana: lo anterior a su asignación puede ser de otro animal. Con el
                // cambio de caravana arranca un período nuevo y esos días quedan sin datos.
                LocalDate fechaAsignacion = animal.getCaravana().getFechaAsignacion();
                LocalDateTime desde = fechaAsignacion != null && fechaAsignacion.isAfter(hace7Dias)
                                ? fechaAsignacion.atStartOfDay()
                                : hace7Dias.atStartOfDay();
                LocalDateTime hasta = hoy.atTime(23, 59, 59);

                List<Telemetria> telemetrias = telemetriaRepository
                                .findByCaravanaAndFechaHoraBetweenOrderByFechaHoraAsc(animal.getCaravana(), desde,
                                                hasta);

                Map<LocalDate, List<Telemetria>> agrupadoPorDia = telemetrias.stream()
                                .collect(Collectors.groupingBy(t -> t.getFechaHora().toLocalDate()));

                for (int i = 0; i < 7; i++) {
                        LocalDate fecha = hace7Dias.plusDays(i);
                        List<Telemetria> telemetriasDia = agrupadoPorDia.getOrDefault(fecha,
                                        Collections.emptyList());

                        if (telemetriasDia.isEmpty()) {
                                result.add(AnimalMetricaResponse.builder()
                                                .fecha(fecha)
                                                .sinDatos(true)
                                                .build());
                        } else {
                                OptionalDouble optActividad = telemetriasDia.stream()
                                                .filter(t -> t.getMoveState() != null)
                                                .mapToDouble(Telemetria::getMoveState)
                                                .average();
                                Double avgActividad = optActividad.isPresent() ? optActividad.getAsDouble() : null;

                                OptionalDouble optLat = telemetriasDia.stream()
                                                .filter(t -> t.getLatitud() != null)
                                                .mapToDouble(Telemetria::getLatitud)
                                                .average();
                                Double avgLat = optLat.isPresent() ? optLat.getAsDouble() : null;

                                OptionalDouble optLon = telemetriasDia.stream()
                                                .filter(t -> t.getLongitud() != null)
                                                .mapToDouble(Telemetria::getLongitud)
                                                .average();
                                Double avgLon = optLon.isPresent() ? optLon.getAsDouble() : null;

                                boolean sinDatos = (avgActividad == null && avgLat == null && avgLon == null);

                                result.add(AnimalMetricaResponse.builder()
                                                .fecha(fecha)
                                                .actividadMotora(avgActividad)
                                                .latitud(avgLat)
                                                .longitud(avgLon)
                                                .sinDatos(sinDatos)
                                                .build());
                        }
                }
                return result;
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public EstadoSaludResponse registrarEstadoSalud(Long animalId, String emailUsuario,
                        EstadoSaludRequest request) {
                Usuario usuario = usuarioRepository.findByEmail(emailUsuario)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                Establecimiento establecimiento = animal.getEstablecimiento();

                boolean perteneceAEstablecimiento = establecimiento.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(usuario) && v.isActivo());

                if (!perteneceAEstablecimiento && !usuario.getRol().equals(Rol.ADMINISTRADOR)) {
                        throw new AccessDeniedException("No tiene acceso a este establecimiento");
                }

                if (animal.getEstadoActual().equals(EstadoAnimal.INACTIVO)) {
                        throw new IllegalArgumentException(
                                        "No se pueden registrar estados de salud en animales inactivos.");
                }

                EstadoSalud estadoSalud = new EstadoSalud();
                estadoSalud.setAnimal(animal);
                estadoSalud.setUsuarioVeterinario(usuario);
                estadoSalud.setFechaRevision(request.getFecha() != null ? request.getFecha() : LocalDate.now());
                estadoSalud.setEstado(request.getEstado());
                estadoSalud.setDiagnosticoNotas(request.getDiagnosticoNotas());
                estadoSalud.setTratamientoIndicado(request.getTratamientoIndicado());
                estadoSalud.setOrigen(OrigenEstado.MANUAL);
                estadoSalud.setFechaRegistro(LocalDateTime.now());

                EstadoSalud savedEstado = estadoSaludRepository.save(estadoSalud);

                return mapToEstadoSaludResponse(savedEstado);
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public List<EstadoSaludResponse> listarEstadosSalud(Long animalId, String emailUsuario) {
                Usuario usuario = usuarioRepository.findByEmail(emailUsuario)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                Establecimiento establecimiento = animal.getEstablecimiento();

                boolean tieneAcceso = establecimiento.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(usuario) && v.isActivo())
                                || usuario.getRol().equals(Rol.ADMINISTRADOR);

                if (!tieneAcceso) {
                        throw new AccessDeniedException(
                                        "No tiene acceso a los datos de este animal.");
                }

                return estadoSaludRepository.findByAnimalIdOrderByFechaRegistroDesc(animalId).stream()
                                .map(this::mapToEstadoSaludResponse)
                                .collect(Collectors.toList());
        }

        private EstadoSaludResponse mapToEstadoSaludResponse(EstadoSalud estadoSalud) {
                return EstadoSaludResponse.builder()
                                .id(estadoSalud.getId())
                                .animalId(estadoSalud.getAnimal() != null ? estadoSalud.getAnimal().getId() : null)
                                .estado(estadoSalud.getEstado() != null ? estadoSalud.getEstado().name() : null)
                                .fechaRevision(estadoSalud.getFechaRevision())
                                .diagnosticoNotas(estadoSalud.getDiagnosticoNotas())
                                .tratamientoIndicado(estadoSalud.getTratamientoIndicado())
                                .origen(estadoSalud.getOrigen() != null ? estadoSalud.getOrigen().name() : null)
                                .fechaRegistro(estadoSalud.getFechaRegistro())
                                .registradoPor(formatNombreUsuario(estadoSalud.getUsuarioVeterinario()))
                                .build();
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public RegistroPesoResponse registrarPeso(Long animalId, String email, RegistroPesoRequest request) {
                Usuario usuario = usuarioRepository.findByEmail(email)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                validarAccesoEstablecimiento(usuario, animal.getEstablecimiento());

                if (animal.getEstadoActual().equals(EstadoAnimal.INACTIVO)) {
                        throw new IllegalArgumentException("No se pueden registrar pesos en animales inactivos.");
                }

                RegistroPeso registro = new RegistroPeso();
                registro.setAnimal(animal);
                registro.setFecha(request.getFecha() != null ? request.getFecha() : LocalDate.now());
                registro.setValorKg(request.getValorKg());
                registro.setUnidad(request.getUnidad());
                registro.setFechaRegistro(LocalDateTime.now());

                return mapToRegistroPesoResponse(registroPesoRepository.save(registro));
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public RegistroPesoResponse editarPeso(Long animalId, Long pesoId, String email, RegistroPesoRequest request) {
                Usuario usuario = usuarioRepository.findByEmail(email)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                validarAccesoEstablecimiento(usuario, animal.getEstablecimiento());

                RegistroPeso registro = registroPesoRepository.findById(pesoId)
                                .orElseThrow(() -> new IllegalArgumentException("Registro de peso no encontrado."));

                if (!registro.getAnimal().getId().equals(animalId)) {
                        throw new IllegalArgumentException("El registro de peso no corresponde a este animal.");
                }

                registro.setFecha(request.getFecha() != null ? request.getFecha() : registro.getFecha());
                registro.setValorKg(request.getValorKg());
                registro.setUnidad(request.getUnidad());

                return mapToRegistroPesoResponse(registroPesoRepository.save(registro));
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public void eliminarPeso(Long animalId, Long pesoId, String email) {
                Usuario usuario = usuarioRepository.findByEmail(email)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                validarAccesoEstablecimiento(usuario, animal.getEstablecimiento());

                RegistroPeso registro = registroPesoRepository.findById(pesoId)
                                .orElseThrow(() -> new IllegalArgumentException("Registro de peso no encontrado."));

                if (!registro.getAnimal().getId().equals(animalId)) {
                        throw new IllegalArgumentException("El registro de peso no corresponde a este animal.");
                }

                registroPesoRepository.delete(registro);
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public List<RegistroPesoResponse> listarHistorialPesos(Long animalId, String email) {
                Usuario usuario = usuarioRepository.findByEmail(email)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                validarAccesoEstablecimiento(usuario, animal.getEstablecimiento());

                return registroPesoRepository.findByAnimalIdOrderByFechaDesc(animalId).stream()
                                .map(this::mapToRegistroPesoResponse)
                                .collect(Collectors.toList());
        }

        private void validarAccesoEstablecimiento(Usuario usuario, Establecimiento establecimiento) {
                boolean tieneAcceso = establecimiento.getEmpleados().stream()
                                .anyMatch(e -> e.getUsuario().equals(usuario) && e.isActivo())
                                || usuario.getRol().equals(Rol.ADMINISTRADOR);
                if (!tieneAcceso) {
                        throw new AccessDeniedException("No tiene acceso a este establecimiento.");
                }
        }

        private RegistroPesoResponse mapToRegistroPesoResponse(RegistroPeso registro) {
                return RegistroPesoResponse.builder()
                                .id(registro.getId())
                                .animalId(registro.getAnimal() != null ? registro.getAnimal().getId() : null)
                                .fecha(registro.getFecha())
                                .valorKg(registro.getValorKg())
                                .unidad(registro.getUnidad())
                                .fechaRegistro(registro.getFechaRegistro())
                                .build();
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public AnimalIndicadoresSaludResponse getIndicadoresSalud(Long animalId, String emailProductor) {
                Usuario usuario = usuarioRepository.findByEmail(emailProductor)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                Establecimiento establecimiento = animal.getEstablecimiento();

                boolean tieneAcceso = establecimiento.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(usuario) && v.isActivo())
                                || usuario.getRol().equals(Rol.ADMINISTRADOR);

                if (!tieneAcceso) {
                        throw new AccessDeniedException(
                                        "No tiene acceso a los datos de este animal.");
                }

                List<IndicadorResponse> indicadores = new ArrayList<>();
                indicadores.add(calcularIndicadorMovimiento(animal));
                indicadores.add(calcularIndicadorReproductivo(animal));
                indicadores.add(calcularIndicadorEstadoSalud(animal));

                return AnimalIndicadoresSaludResponse.builder()
                                .animalId(animal.getId())
                                .caravana(animal.getCaravana() != null ? animal.getCaravana().getCodigo() : null)
                                .indicadores(indicadores)
                                .build();
        }

        private IndicadorResponse calcularIndicadorMovimiento(Animal animal) {
                PerfilReferencia perfilAnimal = animal.getPerfilReferencia();

                Optional<Telemetria> ultimaTelemetria = animal.getCaravana() != null
                                ? telemetriaRepository.findFirstByCaravanaOrderByFechaHoraDesc(animal.getCaravana())
                                : Optional.empty();

                if (ultimaTelemetria.isEmpty() || perfilAnimal == null) {
                        return IndicadorResponse.builder()
                                        .nombre("Estado de movimiento")
                                        .descripcion(descripcionMovimiento("SIN DATOS"))
                                        .valor("0")
                                        .estado("SIN DATOS")
                                        .build();
                }

                Telemetria telemetria = ultimaTelemetria.get();

                if (telemetriaDesactualizada(telemetria)) {
                        return IndicadorResponse.builder()
                                        .nombre("Estado de movimiento")
                                        .descripcion(descripcionSinDatosPorCaravanaDesactualizada())
                                        .valor(String.valueOf(telemetria.getMoveState()))
                                        .estado("SIN DATOS")
                                        .build();
                }

                Gson gson = new Gson();
                JsonObject jsonPerfil = gson.fromJson(perfilAnimal.getPerfilJson(), JsonObject.class);
                Float meanMov = jsonPerfil.get("mean_moveState_mean").getAsFloat();
                Float stdMov = jsonPerfil.get("mean_moveState_std").getAsFloat();

                String estado = getEstadoSalud(telemetria.getMoveState(), meanMov, stdMov);

                return IndicadorResponse.builder()
                                .nombre("Estado de movimiento")
                                .descripcion(descripcionMovimiento(estado))
                                .valor(String.valueOf(telemetria.getMoveState()))
                                .estado(estado)
                                .build();
        }

        private boolean telemetriaDesactualizada(Telemetria telemetria) {
                Duration antiguedad = Duration.between(telemetria.getFechaHora(), LocalDateTime.now());
                return antiguedad.compareTo(Duration.ofHours(HORAS_SIN_DATOS_MOVIMIENTO)) > 0;
        }

        private String descripcionSinDatosPorCaravanaDesactualizada() {
                return "La caravana no transmitió datos en las últimas " + HORAS_SIN_DATOS_MOVIMIENTO
                                + " horas; no se puede calcular el estado de movimiento actual.";
        }

        private IndicadorResponse calcularIndicadorReproductivo(Animal animal) {
                Optional<EstadoReproductivo> estadoReproductivo = estadoReproductivoRepository
                                .findFirstByAnimalIdOrderByFechaRegistroDesc(animal.getId());

                if (estadoReproductivo.isEmpty()) {
                        return IndicadorResponse.builder()
                                        .nombre("Estado reproductivo")
                                        .descripcion(descripcionReproductivo("SIN DATOS"))
                                        .valor("SIN DATOS")
                                        .estado("SIN DATOS")
                                        .build();
                }

                EstadoReproductivo estadoRep = estadoReproductivo.get();
                String estado = getEstadoReproductivo(estadoRep);

                return IndicadorResponse.builder()
                                .nombre("Estado reproductivo")
                                .descripcion(descripcionReproductivo(estado))
                                .valor(estadoRep.getEstado().name())
                                .estado(estado)
                                .build();
        }

        private IndicadorResponse calcularIndicadorEstadoSalud(Animal animal) {
                Optional<EstadoSalud> estadoSalud = estadoSaludRepository
                                .findFirstByAnimalIdOrderByFechaRegistroDesc(animal.getId());

                if (estadoSalud.isEmpty()) {
                        return IndicadorResponse.builder()
                                        .nombre("Estado de salud")
                                        .descripcion(descripcionEstadoSaludRegistrado("SIN DATOS"))
                                        .valor("SIN DATOS")
                                        .estado("SIN DATOS")
                                        .build();
                }

                EstadoSalud es = estadoSalud.get();
                String estado = getEstadoSaludRegistrado(es);

                return IndicadorResponse.builder()
                                .nombre("Estado de salud")
                                .descripcion(descripcionEstadoSaludRegistrado(estado))
                                .valor(es.getEstado().name())
                                .estado(estado)
                                .build();
        }

        private String getEstadoSalud(Integer valor, Float mean, Float std) {
                if ((mean - SIGMA_AMARILLO_MOVIMIENTO * std) < valor
                                && valor < (mean + SIGMA_AMARILLO_MOVIMIENTO * std)) {
                        return "VERDE";
                } else if ((mean - SIGMA_ROJO_MOVIMIENTO * std) < valor
                                && valor < (mean + SIGMA_ROJO_MOVIMIENTO * std)) {
                        return "AMARILLO";
                } else {
                        return "ROJO";
                }
        }

        private static final List<TipoReproductivo> ESTADOS_REPRODUCTIVOS_OK = Arrays.asList(
                        TipoReproductivo.GESTANTE, TipoReproductivo.PARIDA, TipoReproductivo.VACIA,
                        TipoReproductivo.INSEMINADA);

        private String getEstadoReproductivo(EstadoReproductivo estadoRep) {
                if (ESTADOS_REPRODUCTIVOS_OK.contains(estadoRep.getEstado())) {
                        return "VERDE";
                } else if (estadoRep.getEstado().equals(TipoReproductivo.POSIBLE_CELO)) {
                        return "AMARILLO";
                } else {
                        return "ROJO";
                }
        }

        private String getEstadoSaludRegistrado(EstadoSalud estadoSalud) {
                switch (estadoSalud.getEstado()) {
                        case SANO:
                                return "VERDE";
                        case EN_OBSERVACION:
                                return "AMARILLO";
                        default:
                                return "ROJO";
                }
        }

        private String descripcionMovimiento(String estado) {
                switch (estado) {
                        case "VERDE":
                                return "Actividad dentro del rango normal para este animal.";
                        case "AMARILLO":
                                return "Actividad fuera del rango normal, dentro de un margen leve.";
                        case "ROJO":
                                return "Actividad muy alejada del rango normal para este animal.";
                        default:
                                return "No hay datos de telemetría o perfil de referencia suficientes para calcular este indicador.";
                }
        }

        private String descripcionReproductivo(String estado) {
                switch (estado) {
                        case "VERDE":
                                return "Estado reproductivo dentro de lo esperado.";
                        case "AMARILLO":
                                return "Estado reproductivo a seguir de cerca (posible celo).";
                        case "ROJO":
                                return "Estado reproductivo que requiere atención.";
                        default:
                                return "No hay registros de estado reproductivo cargados para este animal.";
                }
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public AnimalResponse vincularCaravana(Long animalId, Long caravanaId, String emailUsuario) {
                Usuario usuario = usuarioRepository.findByEmail(emailUsuario)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                validarPermisoGestionCaravana(usuario, animal.getEstablecimiento());

                if (animal.getEstadoActual().equals(EstadoAnimal.INACTIVO)) {
                        throw new IllegalArgumentException("No se puede vincular una caravana a un animal inactivo.");
                }

                asignarCaravanaInterna(animal, caravanaId);
                Animal savedAnimal = animalRepository.save(animal);
                return mapToResponse(savedAnimal);
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public AnimalResponse desvincularCaravana(Long animalId, String emailUsuario) {
                Usuario usuario = usuarioRepository.findByEmail(emailUsuario)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                validarPermisoGestionCaravana(usuario, animal.getEstablecimiento());

                if (animal.getCaravana() != null) {
                        Caravana caravana = animal.getCaravana();
                        caravana.setEstadoSensor(EstadoSensor.DISPONIBLE);
                        caravana.setActivo(false);
                        caravanaRepository.save(caravana);

                        animal.setCaravana(null);
                        animal = animalRepository.save(animal);
                }

                return mapToResponse(animal);
        }

        /**
         * Empareja al azar las caravanas DISPONIBLES del establecimiento con sus animales activos
         * que todavía no tienen caravana. Si sobran animales, cuáles quedan sin caravana también es al azar.
         * Con {@code rodeoLoteId}, solo considera los animales de ese rodeo/lote; las caravanas siguen
         * saliendo del establecimiento, que es donde viven. Devuelve solo los animales a los que se les
         * asignó una caravana.
         */
        @Override
        @Transactional
        @SuppressWarnings("null")
        public List<AnimalResponse> asignarCaravanasAleatoriamente(Long establecimientoId, Long rodeoLoteId,
                        String emailUsuario) {
                Usuario usuario = usuarioRepository.findByEmail(emailUsuario)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Establecimiento establecimiento = establecimientoRepository.findById(establecimientoId)
                                .orElseThrow(() -> new IllegalArgumentException("Establecimiento no encontrado."));

                validarPermisoGestionCaravana(usuario, establecimiento);

                if (rodeoLoteId != null) {
                        RodeoLote lote = rodeoLoteRepository.findById(rodeoLoteId)
                                        .orElseThrow(() -> new IllegalArgumentException("Rodeo lote no encontrado."));
                        if (!lote.getEstablecimiento().getId().equals(establecimiento.getId())) {
                                throw new AccessDeniedException("El rodeo no pertenece al establecimiento.");
                        }
                }

                List<Animal> animalesSinCaravana = new ArrayList<>(animalRepository.findByEstablecimientoId(establecimientoId)
                                .stream()
                                .filter(a -> a.getCaravana() == null && a.getEstadoActual() != EstadoAnimal.INACTIVO)
                                .filter(a -> rodeoLoteId == null
                                                || (a.getRodeoLote() != null && rodeoLoteId.equals(a.getRodeoLote().getId())))
                                .toList());
                List<Caravana> caravanasDisponibles = new ArrayList<>(caravanaRepository
                                .findAllByEstablecimientoIdAndEstadoSensor(establecimientoId, EstadoSensor.DISPONIBLE));

                Collections.shuffle(animalesSinCaravana);
                Collections.shuffle(caravanasDisponibles);

                int cantidad = Math.min(animalesSinCaravana.size(), caravanasDisponibles.size());
                List<AnimalResponse> asignados = new ArrayList<>(cantidad);
                for (int i = 0; i < cantidad; i++) {
                        Animal animal = animalesSinCaravana.get(i);
                        asignarCaravanaInterna(animal, caravanasDisponibles.get(i).getId());
                        asignados.add(mapToResponse(animalRepository.save(animal)));
                }
                return asignados;
        }

        /**
         * Excel con los animales del establecimiento que tienen caravana vinculada, para colocar los
         * sensores en el campo. Con {@code animalIds} vacío o null exporta todos; si no, solo esos.
         */
        @Override
        @Transactional
        @SuppressWarnings("null")
        public byte[] exportarAsignacionesCaravanas(Long establecimientoId, List<Long> animalIds, String emailUsuario) {
                Usuario usuario = usuarioRepository.findByEmail(emailUsuario)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Establecimiento establecimiento = establecimientoRepository.findById(establecimientoId)
                                .orElseThrow(() -> new IllegalArgumentException("Establecimiento no encontrado."));

                validarPermisoGestionCaravana(usuario, establecimiento);

                Set<Long> filtro = animalIds == null ? Set.of() : new HashSet<>(animalIds);
                List<Animal> delEstablecimiento = animalRepository.findByEstablecimientoId(establecimientoId);
                // Pedir animales de otro establecimiento no se ignora en silencio: es un acceso cruzado.
                Set<Long> propios = delEstablecimiento.stream().map(Animal::getId).collect(Collectors.toSet());
                if (!propios.containsAll(filtro)) {
                        throw new AccessDeniedException("Hay animales que no pertenecen a este establecimiento.");
                }
                List<Animal> conCaravana = delEstablecimiento.stream()
                                .filter(a -> a.getCaravana() != null)
                                .filter(a -> filtro.isEmpty() || filtro.contains(a.getId()))
                                .toList();
                return asignacionCaravanasExcelService.generar(establecimiento.getNombre(), conCaravana);
        }

        @SuppressWarnings("null")
        private void asignarCaravanaInterna(Animal animal, Long caravanaId) {
                Caravana nuevaCaravana = caravanaRepository.findById(caravanaId)
                                .orElseThrow(() -> new IllegalArgumentException("Caravana no encontrada."));

                if (nuevaCaravana.getEstablecimiento() == null ||
                                !nuevaCaravana.getEstablecimiento().getId()
                                                .equals(animal.getEstablecimiento().getId())) {
                        throw new AccessDeniedException(
                                        "La caravana no pertenece al mismo establecimiento que el animal.");
                }

                if (nuevaCaravana.getEstadoSensor() != null
                                && nuevaCaravana.getEstadoSensor().equals(EstadoSensor.INACTIVO)) {
                        throw new IllegalArgumentException(
                                        "La caravana se encuentra inactiva y no puede ser vinculada.");
                }

                Optional<Animal> animalVinculado = animalRepository.findByCaravanaId(nuevaCaravana.getId());
                if (animalVinculado.isPresent() && !animalVinculado.get().getId().equals(animal.getId())) {
                        Animal otroAnimal = animalVinculado.get();
                        throw new IllegalArgumentException("La caravana ya se encuentra vinculada a otro animal ("
                                        + (otroAnimal.getAlias() != null ? otroAnimal.getAlias()
                                                        : otroAnimal.getIdCaravanaOficial())
                                        + "). Debe desvincularla antes de asignarla a otro animal.");
                }

                if (nuevaCaravana.getEstadoSensor() == EstadoSensor.VINCULADO
                                && (animalVinculado.isEmpty()
                                                || !animalVinculado.get().getId().equals(animal.getId()))) {
                        throw new IllegalArgumentException(
                                        "La caravana ya se encuentra vinculada. Debe desvincularla antes de asignarla nuevamente.");
                }

                // Si ya la tiene no cambia nada: ni la fecha de asignación ni la calibración.
                if (animal.getCaravana() != null && animal.getCaravana().getId().equals(nuevaCaravana.getId())) {
                        return;
                }

                if (animal.getCaravana() != null) {
                        Caravana caravanaAnterior = animal.getCaravana();
                        caravanaAnterior.setEstadoSensor(EstadoSensor.DISPONIBLE);
                        caravanaAnterior.setActivo(false);
                        caravanaRepository.save(caravanaAnterior);
                }

                animal.setCaravana(nuevaCaravana);
                nuevaCaravana.setEstadoSensor(EstadoSensor.VINCULADO);
                nuevaCaravana.setActivo(true);
                nuevaCaravana.setFechaAsignacion(LocalDate.now());

                caravanaRepository.save(nuevaCaravana);

                // Otra caravana es otro sensor y otra colocación en la oreja: el perfil de salud deja de valer y
                // el worker vuelve a calibrar con los primeros días de esta caravana desde su asignación.
                perfilReferenciaRepository.findByAnimal(animal).ifPresent(perfil -> {
                        animal.setPerfilReferencia(null);
                        perfilReferenciaRepository.delete(perfil);
                });
        }

        private void validarPermisoGestionCaravana(Usuario usuario, Establecimiento establecimiento) {
                if (usuario.getRol().equals(Rol.VETERINARIO)) {
                        throw new AccessDeniedException(
                                        "El rol VETERINARIO no tiene permisos para asignar o desvincular caravanas.");
                }

                boolean tieneAcceso = usuario.getRol().equals(Rol.ADMINISTRADOR) ||
                                (establecimiento != null && establecimiento.getEmpleados().stream()
                                                .anyMatch(v -> v.getUsuario().equals(usuario) && v.isActivo()));

                if (!tieneAcceso) {
                        throw new AccessDeniedException("No tiene permisos sobre este establecimiento.");
                }
        }

        private String descripcionEstadoSaludRegistrado(String estado) {
                switch (estado) {
                        case "VERDE":
                                return "Última revisión veterinaria: animal sano.";
                        case "AMARILLO":
                                return "Última revisión veterinaria: animal en observación.";
                        case "ROJO":
                                return "Última revisión veterinaria: animal enfermo.";
                        default:
                                return "No hay revisiones de estado de salud cargadas para este animal.";
                }
        }

        @Override
        @Transactional
        @SuppressWarnings("null")
        public CohesionResponse obtenerCohesion(String emailUsuario, Long animalId,
                        LocalDateTime desde, LocalDateTime hasta) {
                Usuario usuario = usuarioRepository.findByEmail(emailUsuario)
                                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado."));

                Animal animal = animalRepository.findById(animalId)
                                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));

                Establecimiento establecimiento = animal.getEstablecimiento();
                if (establecimiento == null) {
                        throw new AccessDeniedException("El animal no pertenece a ningún establecimiento.");
                }

                boolean miembroActivo = establecimiento.getEmpleados().stream()
                                .anyMatch(v -> v.getUsuario().equals(usuario) && v.isActivo());
                if (!miembroActivo) {
                        throw new AccessDeniedException(
                                        "El usuario no pertenece al establecimiento del animal o no está activo.");
                }

                // Por defecto, los últimos 7 días calendario incluyendo hoy (lo que muestra la ficha).
                if (hasta == null) {
                        hasta = LocalDateTime.now();
                }
                if (desde == null) {
                        desde = hasta.toLocalDate().minusDays(DIAS_COHESION_POR_DEFECTO - 1).atStartOfDay();
                }
                if (desde.isAfter(hasta)) {
                        throw new IllegalArgumentException("La fecha 'desde' no puede ser posterior a 'hasta'.");
                }

                List<RegistroCohesion> cohesionRegistros = cohesionRepository
                                .findByEstablecimientoIdAndAnimalIdAndFechaBetweenOrderByFechaAsc(
                                                establecimiento.getId(), animalId, desde, hasta);

                LocalDateTime hastaAnterior = desde;
                LocalDateTime desdeAnterior = hastaAnterior.minus(Duration.between(desde, hasta));
                Double promedioPeriodoAnterior = promedio(cohesionRepository
                                .findByEstablecimientoIdAndAnimalIdAndFechaBetweenOrderByFechaAsc(
                                                establecimiento.getId(), animalId, desdeAnterior, hastaAnterior)
                                .stream().map(RegistroCohesion::getIndiceCohesion).toList());

                // Promedio del rodeo del animal en cada análisis (ml-geo mide la cohesión
                // contra su propio rodeo; los animales sin rodeo forman un grupo aparte).
                List<Object[]> promediosRodeo = animal.getRodeoLote() != null
                                ? cohesionRepository.promedioPorFechaDelRodeo(establecimiento.getId(),
                                                animal.getRodeoLote().getId(), desde, hasta)
                                : cohesionRepository.promedioPorFechaSinRodeo(establecimiento.getId(), desde, hasta);

                // Un punto por hora (rangos de hasta 48 h) o por día; los intervalos sin análisis van con null.
                ChronoUnit unidad = Duration.between(desde, hasta).compareTo(Duration.ofHours(48)) <= 0
                                ? ChronoUnit.HOURS
                                : ChronoUnit.DAYS;
                Map<LocalDateTime, List<Double>> animalPorIntervalo = cohesionRegistros.stream()
                                .collect(Collectors.groupingBy(r -> r.getFecha().truncatedTo(unidad),
                                                Collectors.mapping(RegistroCohesion::getIndiceCohesion,
                                                                Collectors.toList())));
                Map<LocalDateTime, List<Double>> rodeoPorIntervalo = promediosRodeo.stream()
                                .collect(Collectors.groupingBy(fila -> ((LocalDateTime) fila[0]).truncatedTo(unidad),
                                                Collectors.mapping(fila -> ((Number) fila[1]).doubleValue(),
                                                                Collectors.toList())));

                List<CohesionPuntoSerie> serie = new ArrayList<>();
                for (LocalDateTime inicio = desde.truncatedTo(unidad); !inicio.isAfter(hasta); inicio = inicio
                                .plus(1, unidad)) {
                        serie.add(new CohesionPuntoSerie(
                                        inicio.atZone(ZoneId.systemDefault()).toOffsetDateTime(),
                                        escalarCohesion(promedio(animalPorIntervalo.get(inicio))),
                                        escalarCohesion(promedio(rodeoPorIntervalo.get(inicio)))));
                }

                Double indiceActual = cohesionRegistros.isEmpty()
                                ? null
                                : cohesionRegistros.get(cohesionRegistros.size() - 1).getIndiceCohesion();

                return CohesionResponse.builder()
                                .actual(escalarCohesion(indiceActual))
                                .promedioRodeo(escalarCohesion(promedio(promediosRodeo.stream()
                                                .map(fila -> ((Number) fila[1]).doubleValue()).toList())))
                                .promedioPeriodoAnterior(escalarCohesion(promedioPeriodoAnterior))
                                .serie(serie)
                                .build();
        }

        /** Promedio de los valores, o null si no hay ninguno (sin datos no es 0). */
        private static Double promedio(List<Double> valores) {
                if (valores == null || valores.isEmpty()) {
                        return null;
                }
                return valores.stream().mapToDouble(Double::doubleValue).average().getAsDouble();
        }

        /** El índice se guarda 0–1; la ficha lo muestra 0–100 con dos decimales. */
        private static Double escalarCohesion(Double indice) {
                return indice == null ? null : redondearDosDecimales(indice * 100);
        }

        private static Double redondearDosDecimales(Double valor) {
                if (valor == null) {
                        return null;
                }
                return BigDecimal.valueOf(valor)
                                .setScale(2, RoundingMode.HALF_UP)
                                .doubleValue();
        }
}
