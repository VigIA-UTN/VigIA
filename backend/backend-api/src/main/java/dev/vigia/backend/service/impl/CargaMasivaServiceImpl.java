package dev.vigia.backend.service.impl;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.multipart.MultipartFile;
import dev.vigia.backend.dto.CargaMasivaResult;
import dev.vigia.backend.model.Animal;
import dev.vigia.backend.model.Caravana;
import dev.vigia.backend.model.Establecimiento;
import dev.vigia.backend.model.EstadoAnimal;
import dev.vigia.backend.model.EstadoSensor;
import dev.vigia.backend.model.IndividuoGenealogia;
import dev.vigia.backend.model.RodeoLote;
import dev.vigia.backend.model.Sexo;
import dev.vigia.backend.repository.AnimalRepository;
import dev.vigia.backend.repository.CaravanaRepository;
import dev.vigia.backend.repository.EstablecimientoRepository;
import dev.vigia.backend.repository.IndividuoGenealogiaRepository;
import dev.vigia.backend.repository.RodeoLoteRepository;
import dev.vigia.backend.service.CargaMasivaService;
import dev.vigia.backend.service.FileParserService;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CargaMasivaServiceImpl implements CargaMasivaService {

    private static final int COLUMNA_SENSOR = 5;
    private static final int COLUMNA_SEXO = 6;
    private static final int COLUMNA_MADRE = 7;
    private static final int COLUMNA_PADRE = 8;

    /** Un animal válido del archivo con su fila: los progenitores se vinculan cuando ya están todos armados. */
    private record Fila(int numero, String[] data, Animal animal) {
    }

    /** Lo que hace falta de un progenitor posible para validarlo con las mismas reglas que el alta. */
    private record Candidato(IndividuoGenealogia individuo, Sexo sexo, LocalDate nacimiento) {
    }

    private final AnimalRepository animalRepository;
    private final EstablecimientoRepository establecimientoRepository;
    private final RodeoLoteRepository rodeoLoteRepository;
    private final CaravanaRepository caravanaRepository;
    private final List<FileParserService> parsers;
    private final IndividuoGenealogiaRepository individuoRepository;

    @Override
    @Transactional
    @SuppressWarnings("null")
    public CargaMasivaResult procesarCargaMasiva(MultipartFile file, Long establecimientoId, String email)
            throws IOException, IllegalArgumentException {

        if (file.isEmpty()) {
            throw new IllegalArgumentException("El archivo está vacío");
        }
        if (file.getSize() > 5 * 1024 * 1024) {
            throw new IllegalArgumentException("El archivo excede el tamaño máximo permitido (5MB)");
        }

        Establecimiento establecimientoSeleccionado = establecimientoRepository.findById(establecimientoId)
                .orElseThrow(() -> new IllegalArgumentException("Establecimiento no encontrado."));

        boolean activoEnEstablecimiento = establecimientoSeleccionado.getEmpleados().stream()
                .anyMatch(v -> v.getUsuario().getEmail().equals(email) && v.isActivo());

        if (!activoEnEstablecimiento) {
            throw new AccessDeniedException(
                    "El productor no pertenece al establecimiento destino o no está activo.");
        }

        String filename = file.getOriginalFilename();
        FileParserService selectedParser = parsers.stream()
                .filter(parser -> parser.supports(filename))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("El archivo debe ser un Excel (.xlsx, .xls) o CSV (.csv)"));

        List<String[]> parsedRows = selectedParser.parse(file);

        Map<String, RodeoLote> rodeosActivos = rodeoLoteRepository.findByEstablecimientoId(establecimientoId).stream()
                .filter(RodeoLote::isActivo)
                .collect(Collectors.toMap(r -> normalizarNombre(r.getNombre()), Function.identity(), (a, b) -> a));

        // Solo se consultan las caravanas si alguna fila trae sensor.
        boolean haySensores = parsedRows.stream().anyMatch(data -> valor(data, COLUMNA_SENSOR) != null);
        List<Caravana> caravanasEstablecimiento = haySensores
                ? caravanaRepository.findAllByEstablecimientoId(establecimientoId)
                : List.of();

        List<Animal> animals = new ArrayList<>();
        List<Fila> filasValidas = new ArrayList<>();
        int procesados = 0;
        int fallidos = 0;
        Set<String> caravanasEnArchivo = new HashSet<>();
        Set<String> aliasEnArchivo = new HashSet<>();
        Set<Long> sensoresEnArchivo = new HashSet<>();
        // Por número de fila: los errores de la segunda pasada (progenitores) quedan en orden con los de la primera.
        Map<Integer, String> errores = new TreeMap<>();

        for (int i = 0; i < parsedRows.size(); i++) {
            String[] data = parsedRows.get(i);
            if (esFilaVacia(data)) {
                continue;
            }
            int fila = i + 2;
            procesados++;
            try {
                String idCaravana = valor(data, 0);
                if (idCaravana == null) {
                    throw new IllegalArgumentException("El IdCaravana es obligatorio.");
                }
                if (!caravanasEnArchivo.add(idCaravana)) {
                    throw new IllegalArgumentException("ID Caravana duplicado en el archivo: " + idCaravana);
                }
                if (animalRepository.existsByIdCaravanaOficialAndEstablecimientoId(idCaravana, establecimientoId)) {
                    throw new IllegalArgumentException("El ID Caravana " + idCaravana + " ya existe en el establecimiento.");
                }

                String alias = valor(data, 1);
                if (alias != null) {
                    if (!aliasEnArchivo.add(alias)) {
                        throw new IllegalArgumentException("Alias duplicado en el archivo: " + alias);
                    }
                    if (animalRepository.existsByAliasAndEstablecimientoId(alias, establecimientoId)) {
                        throw new IllegalArgumentException("El Alias " + alias + " ya existe en el establecimiento.");
                    }
                }

                Animal animal = createAnimalFromData(data, establecimientoSeleccionado, rodeosActivos);

                String sensor = valor(data, COLUMNA_SENSOR);
                if (sensor != null) {
                    Caravana caravana = resolverSensor(sensor, caravanasEstablecimiento);
                    if (!sensoresEnArchivo.add(caravana.getId())) {
                        throw new IllegalArgumentException("Sensor duplicado en el archivo: " + sensor);
                    }
                    // Se marca VINCULADO recién al guardar, si el archivo entero es válido.
                    animal.setCaravana(caravana);
                }

                animals.add(animal);
                filasValidas.add(new Fila(fila, data, animal));
            } catch (Exception e) {
                fallidos++;
                errores.put(fila, "Fila " + fila + ": " + e.getMessage());
            }
        }

        // Segunda pasada: con todas las filas armadas, una madre puede estar más abajo en el archivo.
        boolean hayProgenitores = filasValidas.stream()
                .anyMatch(f -> valor(f.data(), COLUMNA_MADRE) != null || valor(f.data(), COLUMNA_PADRE) != null);
        if (hayProgenitores) {
            Map<String, Candidato> candidatos = candidatos(filasValidas, establecimientoId);
            Set<String> enArchivo = new HashSet<>(caravanasEnArchivo);
            enArchivo.addAll(aliasEnArchivo);
            for (Fila f : filasValidas) {
                try {
                    IndividuoGenealogia hijo = f.animal().getIndividuo();
                    hijo.setMadre(progenitor(f, COLUMNA_MADRE, Sexo.HEMBRA, candidatos, enArchivo));
                    hijo.setPadre(progenitor(f, COLUMNA_PADRE, Sexo.MACHO, candidatos, enArchivo));
                } catch (IllegalArgumentException e) {
                    fallidos++;
                    errores.put(f.numero(), "Fila " + f.numero() + ": " + e.getMessage());
                }
            }
        }

        if (fallidos > 0) {
            try {
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            } catch (org.springframework.transaction.NoTransactionException e) {

            }
            animals.clear();
        }

        List<Animal> saveAnimals = animalRepository.saveAll(animals);
        saveAnimals.stream()
                .map(Animal::getCaravana)
                .filter(Objects::nonNull)
                .forEach(this::marcarVinculada);

        return CargaMasivaResult.builder()
                .procesados(procesados)
                .fallidos(fallidos)
                .animalesExitosos(saveAnimals)
                .errores(new ArrayList<>(errores.values()))
                .build();
    }

    private Animal createAnimalFromData(String[] data, Establecimiento establecimiento,
            Map<String, RodeoLote> rodeosActivos) {
        String fechaStr = valor(data, 2);
        if (fechaStr == null) {
            throw new IllegalArgumentException("La fecha de nacimiento es obligatoria.");
        }
        LocalDate fecha;
        try {
            fecha = LocalDate.parse(fechaStr);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Formato de fecha inválido. Use YYYY-MM-DD.");
        }
        if (fecha.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("La fecha de nacimiento no puede ser futura.");
        }

        String nombreRodeoLote = valor(data, 4);
        if (nombreRodeoLote == null) {
            throw new IllegalArgumentException("El rodeo/lote es obligatorio.");
        }
        RodeoLote rodeo = rodeosActivos.get(normalizarNombre(nombreRodeoLote));
        if (rodeo == null) {
            throw new IllegalArgumentException("El rodeo/lote '" + nombreRodeoLote
                    + "' no existe o no está activo en el establecimiento.");
        }

        Animal animal = new Animal(establecimiento, rodeo);
        animal.setIdCaravanaOficial(valor(data, 0));
        animal.setAlias(valor(data, 1));
        animal.setFechaNacimiento(fecha);
        animal.setRaza(valor(data, 3));
        animal.setSexo(sexo(valor(data, COLUMNA_SEXO)));
        animal.setEstadoActual(EstadoAnimal.ACTIVO);
        animal.setIndividuo(new IndividuoGenealogia(establecimiento));
        return animal;
    }

    private static Sexo sexo(String valor) {
        if (valor == null) {
            return Sexo.HEMBRA;
        }
        return switch (valor.toUpperCase()) {
            case "H", "HEMBRA" -> Sexo.HEMBRA;
            case "M", "MACHO" -> Sexo.MACHO;
            default -> throw new IllegalArgumentException("El sexo tiene que ser H o M.");
        };
    }

    /**
     * Los progenitores posibles por cómo los puede nombrar el archivo: IdCaravana o alias de una fila del archivo o
     * de un animal del campo (en ese orden), o código NAAB (normalizado) o registro de un externo. No crea externos.
     */
    private Map<String, Candidato> candidatos(List<Fila> filas, Long establecimientoId) {
        Map<String, Candidato> candidatos = new HashMap<>();
        filas.forEach(f -> agregar(candidatos, f.animal()));
        animalRepository.findByEstablecimientoIdOrderByIdCaravanaOficial(establecimientoId)
                .forEach(a -> agregar(candidatos, a));
        for (IndividuoGenealogia externo : individuoRepository.findExternos(establecimientoId, null)) {
            Candidato candidato = new Candidato(externo, externo.getSexo(), externo.getFechaNacimiento());
            if (externo.getCodigoNaabNormalizado() != null) {
                candidatos.putIfAbsent(externo.getCodigoNaabNormalizado(), candidato);
            }
            if (externo.getRegistro() != null && !externo.getRegistro().isBlank()) {
                candidatos.putIfAbsent(externo.getRegistro().trim(), candidato);
            }
        }
        return candidatos;
    }

    private static void agregar(Map<String, Candidato> candidatos, Animal animal) {
        Candidato candidato = new Candidato(animal.getIndividuo(), animal.getSexo(), animal.getFechaNacimiento());
        candidatos.putIfAbsent(animal.getIdCaravanaOficial(), candidato);
        if (animal.getAlias() != null) {
            candidatos.putIfAbsent(animal.getAlias(), candidato);
        }
    }

    /** Las reglas de {@code GenealogiaService.asignarProgenitores}, en memoria porque el hijo todavía no existe. */
    private static IndividuoGenealogia progenitor(Fila fila, int columna, Sexo sexo, Map<String, Candidato> candidatos,
            Set<String> enArchivo) {
        String clave = valor(fila.data(), columna);
        if (clave == null) {
            return null;
        }
        boolean esMadre = sexo == Sexo.HEMBRA;
        String rol = esMadre ? "La madre" : "El padre";
        Candidato candidato = candidatos.get(clave);
        if (candidato == null) {
            candidato = candidatos.get(IndividuoGenealogia.normalizarNaab(clave));
        }
        if (candidato == null) {
            if (enArchivo.contains(clave)) {
                return null; // Es una fila del archivo que ya falló: el archivo no se carga y su error ya está.
            }
            throw new IllegalArgumentException(
                    rol + " '" + clave + "' no existe en el establecimiento ni entre los externos.");
        }
        if (candidato.sexo() != sexo) {
            throw new IllegalArgumentException(rol + " tiene que ser " + (esMadre ? "hembra." : "macho."));
        }
        if (candidato.nacimiento() != null && !candidato.nacimiento().isBefore(fila.animal().getFechaNacimiento())) {
            throw new IllegalArgumentException(rol + " tiene que haber nacido antes que el animal.");
        }
        return candidato.individuo();
    }

    /**
     * Busca la caravana por DevEUI, después por código y después por alias (sin distinguir mayúsculas),
     * que es como el usuario la puede tener identificada. Tiene que estar libre.
     */
    private static Caravana resolverSensor(String sensor, List<Caravana> caravanas) {
        List<Function<Caravana, String>> campos = List.of(Caravana::getDevEui, Caravana::getCodigo, Caravana::getAlias);
        for (Function<Caravana, String> campo : campos) {
            List<Caravana> coinciden = caravanas.stream()
                    .filter(c -> campo.apply(c) != null && campo.apply(c).trim().equalsIgnoreCase(sensor))
                    .toList();
            if (coinciden.size() > 1) {
                throw new IllegalArgumentException(
                        "El sensor '" + sensor + "' coincide con varias caravanas. Indicá su DevEUI.");
            }
            if (coinciden.size() == 1) {
                Caravana caravana = coinciden.get(0);
                if (caravana.getEstadoSensor() == EstadoSensor.INACTIVO) {
                    throw new IllegalArgumentException("El sensor '" + sensor + "' está dado de baja.");
                }
                if (caravana.getEstadoSensor() == EstadoSensor.VINCULADO) {
                    throw new IllegalArgumentException("El sensor '" + sensor + "' ya está vinculado a otro animal.");
                }
                return caravana;
            }
        }
        throw new IllegalArgumentException("El sensor '" + sensor + "' no existe en el establecimiento.");
    }

    /** El mismo estado en que deja la caravana AnimalServiceImpl al vincularla a mano. */
    private void marcarVinculada(Caravana caravana) {
        caravana.setEstadoSensor(EstadoSensor.VINCULADO);
        caravana.setActivo(true);
        caravana.setFechaAsignacion(LocalDate.now());
        caravanaRepository.save(caravana);
    }

    private static String valor(String[] data, int index) {
        if (data == null || data.length <= index || data[index] == null) {
            return null;
        }
        String v = data[index].trim();
        return v.isEmpty() ? null : v;
    }

    private static boolean esFilaVacia(String[] data) {
        for (int i = 0; i < (data == null ? 0 : data.length); i++) {
            if (valor(data, i) != null) {
                return false;
            }
        }
        return true;
    }

    private static String normalizarNombre(String nombre) {
        return nombre == null ? "" : nombre.trim().toLowerCase();
    }
}
