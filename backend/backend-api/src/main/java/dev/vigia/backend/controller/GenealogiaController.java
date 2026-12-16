package dev.vigia.backend.controller;

import java.util.List;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import dev.vigia.backend.dto.AnimalResponse;
import dev.vigia.backend.dto.GenealogiaRequest;
import dev.vigia.backend.dto.IndividuoResumenResponse;
import dev.vigia.backend.model.Sexo;
import dev.vigia.backend.service.AnimalService;
import dev.vigia.backend.service.GenealogiaService;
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
