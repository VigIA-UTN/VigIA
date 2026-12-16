package dev.vigia.backend.service;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.vigia.backend.dto.AnimalResponse;
import dev.vigia.backend.dto.GenealogiaRequest;
import dev.vigia.backend.dto.IndividuoResumenResponse;
import dev.vigia.backend.model.Animal;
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
        IndividuoGenealogia individuo = hijo.getIndividuo();
        individuo.setMadre(progenitor(hijo, madreId, Sexo.HEMBRA));
        individuo.setPadre(progenitor(hijo, padreId, Sexo.MACHO));
    }

    private IndividuoGenealogia progenitor(Animal hijo, Long individuoId, Sexo sexo) {
        if (individuoId == null) {
            return null;
        }
        boolean esMadre = sexo == Sexo.HEMBRA;
        String rol = esMadre ? "La madre" : "El padre";
        IndividuoGenealogia progenitor = individuoRepository.findById(individuoId)
                .orElseThrow(() -> new IllegalArgumentException(rol + " no existe."));
        IndividuoGenealogia individuoHijo = hijo.getIndividuo();
        // Un animal que se está dando de alta todavía no tiene id: no puede ser su progenitor ni su ancestro.
        boolean esNuevo = individuoHijo.getId() == null;

        if (!esNuevo && progenitor.getId().equals(individuoHijo.getId())) {
            throw new IllegalArgumentException(
                    "Un animal no puede ser su propi" + (esMadre ? "a madre." : "o padre."));
        }
        if (!Objects.equals(idEstablecimiento(progenitor), hijo.getEstablecimiento().getId())) {
            throw new IllegalArgumentException(rol + " es de otro establecimiento.");
        }
        Optional<Animal> animalProgenitor = animalRepository.findByIndividuoId(progenitor.getId());
        if (animalProgenitor.map(Animal::getSexo).orElse(null) != sexo) {
            throw new IllegalArgumentException(rol + " tiene que ser " + (esMadre ? "hembra." : "macho."));
        }
        LocalDate nacimientoProgenitor = animalProgenitor.map(Animal::getFechaNacimiento).orElse(null);
        if (nacimientoProgenitor != null && hijo.getFechaNacimiento() != null
                && !nacimientoProgenitor.isBefore(hijo.getFechaNacimiento())) {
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
        if (nuevo != null && nuevo != animal.getSexo()
                && individuoRepository.existsByMadreOrPadre(animal.getIndividuo(), animal.getIndividuo())) {
            throw new IllegalArgumentException("No se puede cambiar el sexo de un animal que ya es madre o padre.");
        }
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
        return animales.stream().map(GenealogiaService::resumen).toList();
    }

    private IndividuoResumenResponse resumen(IndividuoGenealogia individuo) {
        return animalRepository.findByIndividuoId(individuo.getId())
                .map(GenealogiaService::resumen)
                // ponytail: los externos llegan con T9; hasta entonces todo individuo es de un animal.
                .orElseGet(() -> IndividuoResumenResponse.builder()
                        .individuoId(individuo.getId())
                        .nombre("Individuo #" + individuo.getId())
                        .build());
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
