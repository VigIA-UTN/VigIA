package dev.vigia.backend.dto;

import java.util.List;

/**
 * GET /animales/{id}/genealogia: los ancestros hasta {@code generaciones}, la descendencia directa (bajas incluidas)
 * y cuántos ancestros se conocen en cada generación.
 */
public record ArbolGenealogicoResponse(int generaciones, Nodo raiz, List<IndividuoResumenResponse> descendencia,
        List<Completitud> completitud) {

    /** Un individuo del árbol. madre/padre null: desconocido, o más allá de la profundidad pedida. */
    public record Nodo(IndividuoResumenResponse individuo, Nodo madre, Nodo padre) {
    }

    /** Generación 1 = padres (2 lugares), 2 = abuelos (4), y así. */
    public record Completitud(int generacion, int conocidos, int posibles) {
    }
}
