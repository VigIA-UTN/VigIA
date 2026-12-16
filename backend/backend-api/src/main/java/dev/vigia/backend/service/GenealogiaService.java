package dev.vigia.backend.service;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.vigia.backend.dto.AnimalResponse;
import dev.vigia.backend.dto.ApareamientoResponse;
import dev.vigia.backend.dto.ArbolGenealogicoResponse;
import dev.vigia.backend.dto.ArbolGenealogicoResponse.Completitud;
import dev.vigia.backend.dto.ArbolGenealogicoResponse.Nodo;
import dev.vigia.backend.dto.ExternoRequest;
import dev.vigia.backend.dto.ExternoResponse;
import dev.vigia.backend.dto.GenealogiaRequest;
import dev.vigia.backend.dto.IndividuoResumenResponse;
import dev.vigia.backend.model.Animal;
import dev.vigia.backend.model.Establecimiento;
import dev.vigia.backend.model.EstadoAnimal;
import dev.vigia.backend.model.IndividuoGenealogia;
import dev.vigia.backend.model.Sexo;
import dev.vigia.backend.repository.AnimalRepository;
import dev.vigia.backend.repository.EstablecimientoRepository;
import dev.vigia.backend.repository.IndividuoGenealogiaRepository;
import lombok.RequiredArgsConstructor;

/** Progenitores de los animales y las reglas que los validan (decisión 10 del plan de genealogía). */
@Service
@RequiredArgsConstructor
public class GenealogiaService {

    private final IndividuoGenealogiaRepository individuoRepository;
    private final AnimalRepository animalRepository;
    private final EstablecimientoRepository establecimientoRepository;

    /** PUT /animales/{id}/genealogia: productor o veterinario del establecimiento del animal. */
    @Transactional
    public void editarProgenitores(Long animalId, String email, GenealogiaRequest request) {
        Animal animal = animalRepository.findById(animalId)
                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));
        verificarAcceso(email, animal.getEstablecimiento().getId());
        asignarProgenitores(animal, request.getMadreId(), request.getPadreId());
    }

    /**
     * Valida y asigna madre y padre (por individuoId; null = desconocido). El alta y la edición pasan por acá. En el
     * alta se llama antes de guardar el animal, así una regla violada no deja nada a medias.
     */
    @Transactional
    public void asignarProgenitores(Animal hijo, Long madreId, Long padreId) {
        if (hijo.getIndividuo() == null) {
            hijo.setIndividuo(new IndividuoGenealogia(hijo.getEstablecimiento()));
        }
        asignar(hijo.getIndividuo(), hijo.getEstablecimiento().getId(), hijo.getFechaNacimiento(), madreId, padreId);
    }

    /** Las reglas valen igual para un animal del campo y para un externo. */
    private void asignar(IndividuoGenealogia hijo, Long establecimientoId, LocalDate nacimiento, Long madreId,
            Long padreId) {
        hijo.setMadre(progenitor(hijo, establecimientoId, nacimiento, madreId, Sexo.HEMBRA));
        hijo.setPadre(progenitor(hijo, establecimientoId, nacimiento, padreId, Sexo.MACHO));
    }

    private IndividuoGenealogia progenitor(IndividuoGenealogia individuoHijo, Long establecimientoId,
            LocalDate nacimientoHijo, Long individuoId, Sexo sexo) {
        if (individuoId == null) {
            return null;
        }
        boolean esMadre = sexo == Sexo.HEMBRA;
        String rol = esMadre ? "La madre" : "El padre";
        IndividuoGenealogia progenitor = individuoRepository.findById(individuoId)
                .orElseThrow(() -> new IllegalArgumentException(rol + " no existe."));
        // Un animal que se está dando de alta todavía no tiene id: no puede ser su progenitor ni su ancestro.
        boolean esNuevo = individuoHijo.getId() == null;

        if (!esNuevo && progenitor.getId().equals(individuoHijo.getId())) {
            throw new IllegalArgumentException(
                    "Un animal no puede ser su propi" + (esMadre ? "a madre." : "o padre."));
        }
        if (!Objects.equals(idEstablecimiento(progenitor), establecimientoId)) {
            throw new IllegalArgumentException(rol + " es de otro establecimiento.");
        }
        Optional<Animal> animalProgenitor = animalRepository.findByIndividuoId(progenitor.getId());
        Sexo sexoProgenitor = animalProgenitor.map(Animal::getSexo).orElse(progenitor.getSexo());
        if (sexoProgenitor != sexo) {
            throw new IllegalArgumentException(rol + " tiene que ser " + (esMadre ? "hembra." : "macho."));
        }
        LocalDate nacimientoProgenitor = animalProgenitor.map(Animal::getFechaNacimiento)
                .orElse(progenitor.getFechaNacimiento());
        if (nacimientoProgenitor != null && nacimientoHijo != null && !nacimientoProgenitor.isBefore(nacimientoHijo)) {
            throw new IllegalArgumentException(rol + " tiene que haber nacido antes que el animal.");
        }
        if (!esNuevo && esAncestro(individuoHijo, progenitor)) {
            throw new IllegalArgumentException(rol + " no puede ser descendiente del animal.");
        }
        return progenitor;
    }

    /**
     * Si {@code ancestro} aparece subiendo desde {@code desde}. Una consulta por individuo visitado: alcanza para
     * pedigríes de pocas generaciones; el árbol (T12) carga el grafo del establecimiento de una vez.
     */
    private static boolean esAncestro(IndividuoGenealogia ancestro, IndividuoGenealogia desde) {
        Deque<IndividuoGenealogia> pendientes = new ArrayDeque<>(List.of(desde));
        Set<Long> vistos = new HashSet<>();
        while (!pendientes.isEmpty()) {
            IndividuoGenealogia actual = pendientes.pop();
            if (!vistos.add(actual.getId())) {
                continue;
            }
            if (actual.getId().equals(ancestro.getId())) {
                return true;
            }
            if (actual.getMadre() != null) {
                pendientes.push(actual.getMadre());
            }
            if (actual.getPadre() != null) {
                pendientes.push(actual.getPadre());
            }
        }
        return false;
    }

    /** Un animal que ya es madre o padre no cambia de sexo: dejaría inválidos a sus hijos. */
    public void validarCambioDeSexo(Animal animal, Sexo nuevo) {
        validarCambioDeSexo(animal.getIndividuo(), animal.getSexo(), nuevo);
    }

    private void validarCambioDeSexo(IndividuoGenealogia individuo, Sexo actual, Sexo nuevo) {
        if (nuevo != null && actual != null && nuevo != actual
                && individuoRepository.existsByMadreOrPadre(individuo, individuo)) {
            throw new IllegalArgumentException("No se puede cambiar el sexo de un animal que ya es madre o padre.");
        }
    }

    // ── Árbol ────────────────────────────────────────────────────────────────

    public static final int GENERACIONES_MAX = 6;

    /**
     * GET /animales/{id}/genealogia: carga el grafo del establecimiento en dos consultas (individuos y animales) y
     * recorre en memoria. Un ancestro que aparece por dos caminos (consanguinidad) sale dos veces, como en papel.
     */
    @Transactional(readOnly = true)
    public ArbolGenealogicoResponse arbol(Long animalId, String email, int generaciones) {
        if (generaciones < 1 || generaciones > GENERACIONES_MAX) {
            throw new IllegalArgumentException("Las generaciones van de 1 a " + GENERACIONES_MAX + ".");
        }
        Animal animal = animalConAcceso(animalId, email);
        Grafo pedigri = grafo(animal.getEstablecimiento().getId());
        Map<Long, IndividuoGenealogia> grafo = pedigri.individuos();
        Function<IndividuoGenealogia, IndividuoResumenResponse> resumir = pedigri::resumen;

        int[] conocidos = new int[generaciones + 1];
        Nodo raiz = nodo(grafo.get(animal.getIndividuo().getId()), 0, generaciones, grafo, resumir, conocidos);
        List<Completitud> completitud = new ArrayList<>();
        for (int g = 1; g <= generaciones; g++) {
            completitud.add(new Completitud(g, conocidos[g], 1 << g));
        }

        Long raizId = animal.getIndividuo().getId();
        List<IndividuoResumenResponse> descendencia = grafo.values().stream()
                .filter(i -> raizId.equals(idDe(i.getMadre())) || raizId.equals(idDe(i.getPadre())))
                .map(resumir)
                .sorted((x, y) -> x.getNombre().compareToIgnoreCase(y.getNombre()))
                .toList();
        return new ArbolGenealogicoResponse(generaciones, raiz, descendencia, completitud);
    }

    private static Nodo nodo(IndividuoGenealogia individuo, int generacion, int max,
            Map<Long, IndividuoGenealogia> grafo, Function<IndividuoGenealogia, IndividuoResumenResponse> resumir,
            int[] conocidos) {
        if (individuo == null) {
            return null;
        }
        conocidos[generacion]++;
        if (generacion == max) {
            return new Nodo(resumir.apply(individuo), null, null);
        }
        return new Nodo(resumir.apply(individuo),
                nodo(grafo.get(idDe(individuo.getMadre())), generacion + 1, max, grafo, resumir, conocidos),
                nodo(grafo.get(idDe(individuo.getPadre())), generacion + 1, max, grafo, resumir, conocidos));
    }

    private Animal animalConAcceso(Long animalId, String email) {
        Animal animal = animalRepository.findById(animalId)
                .orElseThrow(() -> new IllegalArgumentException("Animal no encontrado."));
        verificarAcceso(email, animal.getEstablecimiento().getId());
        return animal;
    }

    /** El pedigrí entero del establecimiento en dos consultas: individuos y animales, sea cual sea su tamaño. */
    private Grafo grafo(Long establecimientoId) {
        // getId() de un proxy lazy no va a la base: los vínculos se resuelven contra estos mapas.
        Map<Long, IndividuoGenealogia> individuos = individuoRepository.findByEstablecimientoId(establecimientoId)
                .stream().collect(Collectors.toMap(IndividuoGenealogia::getId, Function.identity()));
        Map<Long, Animal> animales = animalRepository.findParaGenealogiaByEstablecimientoId(establecimientoId).stream()
                .collect(Collectors.toMap(a -> a.getIndividuo().getId(), Function.identity()));
        return new Grafo(individuos, animales);
    }

    /** Individuos por id y, de los que son animales del campo, su animal (también por individuoId). */
    private record Grafo(Map<Long, IndividuoGenealogia> individuos, Map<Long, Animal> animales) {

        IndividuoResumenResponse resumen(IndividuoGenealogia individuo) {
            Animal a = animales.get(individuo.getId());
            return a != null ? GenealogiaService.resumen(a) : resumenExterno(individuo);
        }

        Sexo sexo(IndividuoGenealogia individuo) {
            Animal a = animales.get(individuo.getId());
            return a != null ? a.getSexo() : individuo.getSexo();
        }

        Map<Long, ConsanguinidadCalculadora.Progenitores> progenitores() {
            return individuos.values().stream().collect(Collectors.toMap(IndividuoGenealogia::getId,
                    i -> new ConsanguinidadCalculadora.Progenitores(idDe(i.getMadre()), idDe(i.getPadre()))));
        }
    }

    // ── Apareamientos ────────────────────────────────────────────────────────

    /** Edad mínima de un toro del campo para servir (decisión 14). */
    private static final int MESES_MINIMOS_TORO = 12;

    /**
     * GET /animales/{id}/apareamientos: los toros candidatos (machos del campo activos de 12 meses o más, y externos
     * con semen disponible), del menor F de la cría al mayor.
     */
    @Transactional(readOnly = true)
    public List<ApareamientoResponse> ranking(Long animalId, String email) {
        Animal vaca = vacaConAcceso(animalId, email);
        Grafo g = grafo(vaca.getEstablecimiento().getId());
        Map<Long, ConsanguinidadCalculadora.Progenitores> progenitores = g.progenitores();
        LocalDate limite = LocalDate.now().minusMonths(MESES_MINIMOS_TORO);

        return g.individuos().values().stream()
                .filter(i -> {
                    Animal a = g.animales().get(i.getId());
                    if (a == null) {
                        return i.getSexo() == Sexo.MACHO && i.isDisponibleServicio();
                    }
                    // Sin fecha de nacimiento no se sabe si es joven: entra.
                    return a.getSexo() == Sexo.MACHO && a.getEstadoActual() != EstadoAnimal.INACTIVO
                            && (a.getFechaNacimiento() == null || !a.getFechaNacimiento().isAfter(limite));
                })
                .map(toro -> apareamiento(g, progenitores, vaca, toro, false))
                .sorted(Comparator.comparingDouble(ApareamientoResponse::coeficiente)
                        .thenComparing(r -> r.toro().getNombre(), String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /** GET /animales/{id}/apareamientos/{individuoId}: la pareja, con los ancestros comunes. */
    @Transactional(readOnly = true)
    public ApareamientoResponse apareamiento(Long animalId, Long toroId, String email) {
        Animal vaca = vacaConAcceso(animalId, email);
        Grafo g = grafo(vaca.getEstablecimiento().getId());
        IndividuoGenealogia toro = g.individuos().get(toroId);
        if (toro == null) {
            throw new IllegalArgumentException("El toro no existe.");
        }
        if (g.sexo(toro) != Sexo.MACHO) {
            throw new IllegalArgumentException("El toro tiene que ser macho.");
        }
        return apareamiento(g, g.progenitores(), vaca, toro, true);
    }

    private Animal vacaConAcceso(Long animalId, String email) {
        Animal vaca = animalConAcceso(animalId, email);
        if (vaca.getSexo() != Sexo.HEMBRA) {
            throw new IllegalArgumentException("Los apareamientos se evalúan desde una hembra.");
        }
        return vaca;
    }

    private static ApareamientoResponse apareamiento(Grafo g, Map<Long, ConsanguinidadCalculadora.Progenitores> progenitores,
            Animal vaca, IndividuoGenealogia toro, boolean conAncestros) {
        ConsanguinidadCalculadora.Resultado r = ConsanguinidadCalculadora.evaluar(progenitores,
                vaca.getIndividuo().getId(), toro.getId());
        List<ApareamientoResponse.AncestroComun> ancestros = conAncestros
                ? r.ancestrosComunes().stream()
                        .map(c -> new ApareamientoResponse.AncestroComun(g.resumen(g.individuos().get(c.individuoId())),
                                c.generacionesA(), c.generacionesB()))
                        .toList()
                : null;
        return new ApareamientoResponse(g.resumen(toro), r.coeficiente(), r.veredicto().name(), r.relacion(),
                new ApareamientoResponse.Completitud(r.completitudA().conocidos(), r.completitudA().posibles()),
                new ApareamientoResponse.Completitud(r.completitudB().conocidos(), r.completitudB().posibles()),
                r.pedigriIncompleto(), ancestros);
    }

    private static Long idDe(IndividuoGenealogia individuo) {
        return individuo != null ? individuo.getId() : null;
    }

    // ── Registros externos ───────────────────────────────────────────────────

    /** GET /establecimientos/{id}/externos: los del establecimiento, de los dos sexos. */
    @Transactional(readOnly = true)
    public List<ExternoResponse> listarExternos(String email, Long establecimientoId) {
        verificarAcceso(email, establecimientoId);
        return individuoRepository.findExternos(establecimientoId, null).stream().map(this::externo).toList();
    }

    /** POST /establecimientos/{id}/externos: productor o veterinario. */
    @Transactional
    public ExternoResponse crearExterno(String email, Long establecimientoId, ExternoRequest request) {
        verificarAcceso(email, establecimientoId);
        Establecimiento establecimiento = establecimientoRepository.findById(establecimientoId)
                .orElseThrow(() -> new IllegalArgumentException("Establecimiento no encontrado."));
        return guardarExterno(new IndividuoGenealogia(establecimiento), request);
    }

    /** PUT /externos/{id}: productor o veterinario del establecimiento del externo. */
    @Transactional
    public ExternoResponse editarExterno(String email, Long externoId, ExternoRequest request) {
        IndividuoGenealogia externo = individuoRepository.findById(externoId)
                .orElseThrow(() -> new IllegalArgumentException("Registro externo no encontrado."));
        verificarAcceso(email, idEstablecimiento(externo));
        if (animalRepository.findByIndividuoId(externoId).isPresent()) {
            throw new IllegalArgumentException("No es un registro externo: es un animal del establecimiento.");
        }
        validarCambioDeSexo(externo, externo.getSexo(), request.getSexo());
        return guardarExterno(externo, request);
    }

    private ExternoResponse guardarExterno(IndividuoGenealogia externo, ExternoRequest request) {
        Long establecimientoId = idEstablecimiento(externo);
        String naab = IndividuoGenealogia.normalizarNaab(request.getCodigoNaab());
        // Un externo nuevo todavía no tiene id; los ids empiezan en 1.
        if (naab != null && individuoRepository.existsByEstablecimientoIdAndCodigoNaabNormalizadoAndIdNot(
                establecimientoId, naab, externo.getId() != null ? externo.getId() : 0L)) {
            throw new IllegalArgumentException("Ya hay un individuo con el código NAAB " + naab + ".");
        }
        externo.setNombre(request.getNombre().trim());
        externo.setCodigoNaab(request.getCodigoNaab());
        externo.setRegistro(request.getRegistro());
        externo.setSexo(request.getSexo());
        externo.setRaza(request.getRaza());
        externo.setFechaNacimiento(request.getFechaNacimiento());
        externo.setDisponibleServicio(request.isDisponibleServicio() && request.getSexo() == Sexo.MACHO);
        asignar(externo, establecimientoId, request.getFechaNacimiento(), request.getMadreId(), request.getPadreId());
        return externo(individuoRepository.save(externo));
    }

    private ExternoResponse externo(IndividuoGenealogia i) {
        return ExternoResponse.builder()
                .id(i.getId())
                .nombre(i.getNombre())
                .codigoNaab(i.getCodigoNaab())
                .registro(i.getRegistro())
                .sexo(i.getSexo())
                .raza(i.getRaza())
                .fechaNacimiento(i.getFechaNacimiento())
                .disponibleServicio(i.isDisponibleServicio())
                .madre(i.getMadre() != null ? resumen(i.getMadre()) : null)
                .padre(i.getPadre() != null ? resumen(i.getPadre()) : null)
                .build();
    }

    /** Completa madre y padre en la respuesta del detalle (los listados no los traen). */
    public AnimalResponse conProgenitores(AnimalResponse response, Animal animal) {
        IndividuoGenealogia individuo = animal.getIndividuo();
        response.setMadre(individuo.getMadre() != null ? resumen(individuo.getMadre()) : null);
        response.setPadre(individuo.getPadre() != null ? resumen(individuo.getPadre()) : null);
        return response;
    }

    /** GET /establecimientos/{id}/genealogia/individuos?sexo=: los posibles progenitores, bajas incluidas. */
    @Transactional(readOnly = true)
    public List<IndividuoResumenResponse> listarIndividuos(String email, Long establecimientoId, Sexo sexo) {
        verificarAcceso(email, establecimientoId);
        List<Animal> animales = sexo != null
                ? animalRepository.findByEstablecimientoIdAndSexoOrderByIdCaravanaOficial(establecimientoId, sexo)
                : animalRepository.findByEstablecimientoIdOrderByIdCaravanaOficial(establecimientoId);
        List<IndividuoResumenResponse> opciones = new ArrayList<>(
                animales.stream().map(GenealogiaService::resumen).toList());
        individuoRepository.findExternos(establecimientoId, sexo).forEach(e -> opciones.add(resumenExterno(e)));
        return opciones;
    }

    private IndividuoResumenResponse resumen(IndividuoGenealogia individuo) {
        return animalRepository.findByIndividuoId(individuo.getId())
                .map(GenealogiaService::resumen)
                .orElseGet(() -> resumenExterno(individuo));
    }

    /** "Nombre (NAAB)" si tiene código: es como aparece en la pajuela. */
    private static IndividuoResumenResponse resumenExterno(IndividuoGenealogia externo) {
        String nombre = externo.getCodigoNaab() != null
                ? externo.getNombre() + " (" + externo.getCodigoNaab() + ")"
                : externo.getNombre();
        return IndividuoResumenResponse.builder()
                .individuoId(externo.getId())
                .nombre(nombre)
                .sexo(externo.getSexo())
                .build();
    }

    private static IndividuoResumenResponse resumen(Animal animal) {
        return IndividuoResumenResponse.builder()
                .individuoId(animal.getIndividuo().getId())
                .animalId(animal.getId())
                .nombre(nombre(animal))
                .sexo(animal.getSexo())
                .activo(animal.getEstadoActual() != EstadoAnimal.INACTIVO)
                .build();
    }

    /** "ID" o "ID · alias", como se ve en el listado de animales. */
    private static String nombre(Animal animal) {
        String id = animal.getIdCaravanaOficial();
        String alias = animal.getAlias();
        if (alias == null || alias.isBlank() || alias.equals(id)) {
            return id;
        }
        return id == null ? alias : id + " · " + alias;
    }

    private static Long idEstablecimiento(IndividuoGenealogia individuo) {
        return individuo.getEstablecimiento() != null ? individuo.getEstablecimiento().getId() : null;
    }

    private void verificarAcceso(String email, Long establecimientoId) {
        boolean pertenece = establecimientoRepository.findActiveEstablecimientoByUsuarioEmail(email).stream()
                .anyMatch(e -> e.getId().equals(establecimientoId));
        if (!pertenece) {
            throw new AccessDeniedException("El usuario no pertenece al establecimiento indicado o no está activo.");
        }
    }
}
