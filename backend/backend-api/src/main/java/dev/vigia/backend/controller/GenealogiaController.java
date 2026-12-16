package dev.vigia.backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import dev.vigia.backend.dto.AnimalResponse;
import dev.vigia.backend.dto.ApareamientoResponse;
import dev.vigia.backend.dto.ArbolGenealogicoResponse;
import dev.vigia.backend.dto.ExternoRequest;
import dev.vigia.backend.dto.ExternoResponse;
import dev.vigia.backend.dto.GenealogiaRequest;
import dev.vigia.backend.dto.IndividuoResumenResponse;
import dev.vigia.backend.model.Sexo;
import dev.vigia.backend.service.AnimalService;
import dev.vigia.backend.service.GenealogiaService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * Genealogía: progenitores de los animales y opciones de los selectores. Los errores los traduce
 * GlobalExceptionHandler (400 por reglas, 403 por establecimiento ajeno).
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class GenealogiaController {

    private final GenealogiaService genealogiaService;
    private final AnimalService animalService;

    /**
     * GET /api/v1/animales/{id}/genealogia?generaciones=1..6 (4 por defecto): el árbol del animal.
     *
     * @return 400 si las generaciones están fuera de 1..6, 403 si el animal es de otro establecimiento
     */
    @GetMapping("/animales/{id}/genealogia")
    @PreAuthorize("hasRole('PRODUCTOR') or hasRole('VETERINARIO') or hasRole('CAMPERO')")
    public ArbolGenealogicoResponse arbol(@PathVariable("id") Long animalId,
            @RequestParam(name = "generaciones", defaultValue = "4") int generaciones, Authentication authentication) {
        return genealogiaService.arbol(animalId, authentication.getName(), generaciones);
    }

    /**
     * GET /api/v1/animales/{id}/apareamientos: los toros candidatos para la vaca, del menor F de la cría al mayor.
     *
     * @return 400 si el animal no es hembra, 403 si es de otro establecimiento
     */
    @GetMapping("/animales/{id}/apareamientos")
    @PreAuthorize("hasRole('PRODUCTOR') or hasRole('VETERINARIO') or hasRole('CAMPERO')")
    public List<ApareamientoResponse> ranking(@PathVariable("id") Long animalId, Authentication authentication) {
        return genealogiaService.ranking(animalId, authentication.getName());
    }

    /**
     * GET /api/v1/animales/{id}/apareamientos/{individuoId}: la vaca con ese toro, con los ancestros comunes.
     *
     * @return 400 si el animal no es hembra o el individuo no es macho, 403 si es de otro establecimiento
     */
    @GetMapping("/animales/{id}/apareamientos/{individuoId}")
    @PreAuthorize("hasRole('PRODUCTOR') or hasRole('VETERINARIO') or hasRole('CAMPERO')")
    public ApareamientoResponse apareamiento(@PathVariable("id") Long animalId,
            @PathVariable("individuoId") Long individuoId, Authentication authentication) {
        return genealogiaService.apareamiento(animalId, individuoId, authentication.getName());
    }

    /**
     * PUT /api/v1/animales/{id}/genealogia
     * <p>
     * Asigna madre y padre (por individuoId; null = desconocido). Aparte de PUT /animales, que es solo del productor:
     * el veterinario también carga genealogía.
     *
     * @return 200 con el animal y sus progenitores, 400 si se viola una regla, 403 si el animal es de otro
     *         establecimiento
     */
    @PutMapping("/animales/{id}/genealogia")
    @PreAuthorize("hasRole('PRODUCTOR') or hasRole('VETERINARIO')")
    public AnimalResponse editarProgenitores(@PathVariable("id") Long animalId,
            @RequestBody GenealogiaRequest request, Authentication authentication) {
        genealogiaService.editarProgenitores(animalId, authentication.getName(), request);
        return animalService.getAnimalById(animalId, authentication.getName());
    }

    /** GET /api/v1/establecimientos/{id}/externos: toros de IA y ancestros de afuera del establecimiento. */
    @GetMapping("/establecimientos/{id}/externos")
    @PreAuthorize("hasRole('PRODUCTOR') or hasRole('VETERINARIO') or hasRole('CAMPERO')")
    public List<ExternoResponse> listarExternos(@PathVariable("id") Long establecimientoId,
            Authentication authentication) {
        return genealogiaService.listarExternos(authentication.getName(), establecimientoId);
    }

    /**
     * POST /api/v1/establecimientos/{id}/externos
     *
     * @return 201 con el externo, 400 si se viola una regla (NAAB repetido, progenitores inválidos), 403 si el
     *         establecimiento es ajeno
     */
    @PostMapping("/establecimientos/{id}/externos")
    @PreAuthorize("hasRole('PRODUCTOR') or hasRole('VETERINARIO')")
    @ResponseStatus(HttpStatus.CREATED)
    public ExternoResponse crearExterno(@PathVariable("id") Long establecimientoId,
            @Valid @RequestBody ExternoRequest request, Authentication authentication) {
        return genealogiaService.crearExterno(authentication.getName(), establecimientoId, request);
    }

    /** PUT /api/v1/externos/{id}: el id es el individuoId del externo. */
    @PutMapping("/externos/{id}")
    @PreAuthorize("hasRole('PRODUCTOR') or hasRole('VETERINARIO')")
    public ExternoResponse editarExterno(@PathVariable("id") Long externoId,
            @Valid @RequestBody ExternoRequest request, Authentication authentication) {
        return genealogiaService.editarExterno(authentication.getName(), externoId, request);
    }

    /**
     * GET /api/v1/establecimientos/{id}/genealogia/individuos?sexo=HEMBRA|MACHO
     * <p>
     * Los posibles progenitores del establecimiento, con las bajas incluidas (a diferencia de GET /animales).
     */
    @GetMapping("/establecimientos/{id}/genealogia/individuos")
    @PreAuthorize("hasRole('PRODUCTOR') or hasRole('VETERINARIO') or hasRole('CAMPERO')")
    public List<IndividuoResumenResponse> listarIndividuos(@PathVariable("id") Long establecimientoId,
            @RequestParam(name = "sexo", required = false) Sexo sexo, Authentication authentication) {
        return genealogiaService.listarIndividuos(authentication.getName(), establecimientoId, sexo);
    }
}
