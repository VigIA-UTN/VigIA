package dev.vigia.backend.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Consanguinidad de una cría por nacer (decisiones 4, 11, 12 y 13 del plan de genealogía): su F es el parentesco
 * entre la madre y el padre, por el método recursivo (tabular) de Wright, contando la consanguinidad de los propios
 * ancestros. Pura: recibe el grafo del establecimiento (individuoId -> madre, padre) y no lee fechas, así que los
 * externos sin fecha de nacimiento funcionan igual.
 * <p>
 * Profundidad: 6 generaciones de cada lado. Los padres de un individuo cuentan solo si está a menos de 6 generaciones
 * de alguno de los dos animales; más arriba, el pedigrí se corta.
 */
public final class ConsanguinidadCalculadora {

    public static final int GENERACIONES = 6;
    /** Lugares de un pedigrí de 6 generaciones: 2 + 4 + ... + 64. */
    public static final int LUGARES = (1 << (GENERACIONES + 1)) - 2;

    private static final double UMBRAL_PRECAUCION = 0.03125;
    private static final double UMBRAL_EVITAR = 0.0625;

    /** Parentescos de referencia para leer un F; se elige el más cercano en escala logarítmica. */
    private static final double[] REFERENCIAS = { 0.25, 0.125, 0.0625, 0.03125, 0.015625 };
    private static final String[] RELACIONES = { "como padre e hija o hermanos enteros", "como medio hermanos",
            "como primos hermanos", "como medio primos hermanos", "como primos segundos" };

    private ConsanguinidadCalculadora() {
    }

    /** null = desconocido. */
    public record Progenitores(Long madre, Long padre) {
    }

    public enum Veredicto { APTO, PRECAUCION, EVITAR }

    /** Ancestros conocidos de los 126 lugares de 6 generaciones (un ancestro repetido ocupa varios lugares). */
    public record Completitud(int conocidos, int posibles) {
    }

    /** Un ancestro de los dos, a cuántas generaciones de cada uno (0: es el propio animal). */
    public record AncestroComun(long individuoId, int generacionesA, int generacionesB) {
    }

    public record Resultado(double coeficiente, Veredicto veredicto, String relacion, Completitud completitudA,
            Completitud completitudB, List<AncestroComun> ancestrosComunes, boolean pedigriIncompleto) {
    }

    /** F de la cría de {@code a} x {@code b}, con su veredicto, su lectura, la completitud y los ancestros comunes. */
    public static Resultado evaluar(Map<Long, Progenitores> grafo, long a, long b) {
        Map<Long, Integer> distanciaA = distancias(grafo, a);
        Map<Long, Integer> distanciaB = distancias(grafo, b);
        double f = new Parentesco(grafo, distanciaA, distanciaB).de(a, b);

        List<AncestroComun> comunes = new ArrayList<>();
        distanciaA.forEach((id, da) -> {
            Integer db = distanciaB.get(id);
            if (db != null) {
                comunes.add(new AncestroComun(id, da, db));
            }
        });
        comunes.sort(Comparator.comparingInt((AncestroComun c) -> c.generacionesA() + c.generacionesB())
                .thenComparingLong(AncestroComun::individuoId));

        return new Resultado(f, veredicto(f), relacion(f), completitud(grafo, a), completitud(grafo, b), comunes,
                sinPadres(grafo, a) || sinPadres(grafo, b));
    }

    /** Apto por debajo de 3,125 %; Precaución desde 3,125 % hasta antes de 6,25 %; Evitar desde 6,25 %. */
    public static Veredicto veredicto(double f) {
        if (f >= UMBRAL_EVITAR) {
            return Veredicto.EVITAR;
        }
        return f >= UMBRAL_PRECAUCION ? Veredicto.PRECAUCION : Veredicto.APTO;
    }

    static String relacion(double f) {
        if (f == 0) {
            return "sin parentesco conocido";
        }
        if (f < REFERENCIAS[REFERENCIAS.length - 1] / 2) {
            return "parentesco lejano";
        }
        int cercana = 0;
        for (int i = 1; i < REFERENCIAS.length; i++) {
            if (Math.abs(Math.log(f / REFERENCIAS[i])) < Math.abs(Math.log(f / REFERENCIAS[cercana]))) {
                cercana = i;
            }
        }
        return RELACIONES[cercana];
    }

    /** Generaciones desde {@code raiz} hasta cada ancestro, por el camino más corto y hasta 6 (la raíz, 0). */
    private static Map<Long, Integer> distancias(Map<Long, Progenitores> grafo, long raiz) {
        Map<Long, Integer> distancia = new HashMap<>(Map.of(raiz, 0));
        Deque<Long> pendientes = new ArrayDeque<>(List.of(raiz));
        while (!pendientes.isEmpty()) {
            long id = pendientes.poll();
            int d = distancia.get(id);
            Progenitores p = grafo.get(id);
            if (d == GENERACIONES || p == null) {
                continue;
            }
            for (Long padre : new Long[] { p.madre(), p.padre() }) {
                if (padre != null && !distancia.containsKey(padre)) {
                    distancia.put(padre, d + 1);
                    pendientes.add(padre);
                }
            }
        }
        return distancia;
    }

    private static Completitud completitud(Map<Long, Progenitores> grafo, long id) {
        return new Completitud(conocidos(grafo, id, 1), LUGARES);
    }

    private static int conocidos(Map<Long, Progenitores> grafo, Long id, int generacion) {
        Progenitores p = grafo.get(id);
        if (p == null || generacion > GENERACIONES) {
            return 0;
        }
        int n = 0;
        for (Long padre : new Long[] { p.madre(), p.padre() }) {
            if (padre != null) {
                n += 1 + conocidos(grafo, padre, generacion + 1);
            }
        }
        return n;
    }

    private static boolean sinPadres(Map<Long, Progenitores> grafo, long id) {
        Progenitores p = grafo.get(id);
        return p == null || (p.madre() == null && p.padre() == null);
    }

    /**
     * El método recursivo sobre el pedigrí cortado a 6 generaciones. Expande siempre al de mayor rango topológico (un
     * descendiente tiene más rango que todos sus ancestros), así nunca expande a un ancestro del otro.
     * ponytail: memo por pareja; para un ranking de muchos toros, compartir el de la vaca si se vuelve lento.
     */
    private static final class Parentesco {
        private final Map<Long, Progenitores> grafo;
        private final Map<Long, Integer> distanciaA;
        private final Map<Long, Integer> distanciaB;
        private final Map<Long, Integer> rangos = new HashMap<>();
        private final Map<List<Long>, Double> memo = new HashMap<>();

        Parentesco(Map<Long, Progenitores> grafo, Map<Long, Integer> distanciaA, Map<Long, Integer> distanciaB) {
            this.grafo = grafo;
            this.distanciaA = distanciaA;
            this.distanciaB = distanciaB;
        }

        /** Los padres que cuentan: los de un individuo a menos de 6 generaciones de alguno de los dos. */
        private Progenitores padres(long id) {
            int d = Math.min(distanciaA.getOrDefault(id, Integer.MAX_VALUE),
                    distanciaB.getOrDefault(id, Integer.MAX_VALUE));
            Progenitores p = grafo.get(id);
            return d < GENERACIONES && p != null ? p : new Progenitores(null, null);
        }

        private int rango(long id) {
            Integer r = rangos.get(id);
            if (r == null) {
                Progenitores p = padres(id);
                r = 1 + Math.max(p.madre() != null ? rango(p.madre()) : -1, p.padre() != null ? rango(p.padre()) : -1);
                rangos.put(id, r);
            }
            return r;
        }

        double de(Long x, Long y) {
            if (x == null || y == null) {
                return 0;
            }
            if (x.equals(y)) {
                Progenitores p = padres(x);
                return 0.5 * (1 + de(p.madre(), p.padre()));
            }
            List<Long> clave = x < y ? List.of(x, y) : List.of(y, x);
            Double guardado = memo.get(clave);
            if (guardado != null) {
                return guardado;
            }
            long joven = rango(x) >= rango(y) ? x : y;
            long otro = joven == x ? y : x;
            Progenitores p = padres(joven);
            double k = 0.5 * (de(p.madre(), otro) + de(p.padre(), otro));
            memo.put(clave, k);
            return k;
        }
    }
}
