package dev.vigia.backend.dto;

import java.util.List;

/**
 * Una vaca con un toro: el F de la cría, su veredicto (APTO, PRECAUCION o EVITAR), a qué parentesco equivale y cuánto
 * se conoce del pedigrí de cada uno. Los ancestros comunes vienen solo en el detalle de la pareja (null en el ranking).
 */
public record ApareamientoResponse(IndividuoResumenResponse toro, double coeficiente, String veredicto,
        String relacion, Completitud completitudVaca, Completitud completitudToro, boolean pedigriIncompleto,
        List<AncestroComun> ancestrosComunes) {

    /** Ancestros conocidos de los 126 lugares de 6 generaciones. */
    public record Completitud(int conocidos, int posibles) {
    }

    /** Generaciones hacia atrás desde cada uno (0: es el propio animal). */
    public record AncestroComun(IndividuoResumenResponse individuo, int generacionesVaca, int generacionesToro) {
    }
}
