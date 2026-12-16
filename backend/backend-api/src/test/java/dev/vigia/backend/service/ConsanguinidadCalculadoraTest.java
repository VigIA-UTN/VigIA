package dev.vigia.backend.service;

import dev.vigia.backend.service.ConsanguinidadCalculadora.AncestroComun;
import dev.vigia.backend.service.ConsanguinidadCalculadora.Progenitores;
import dev.vigia.backend.service.ConsanguinidadCalculadora.Resultado;
import dev.vigia.backend.service.ConsanguinidadCalculadora.Veredicto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ConsanguinidadCalculadora — F de la cría = parentesco de los padres (Wright, 6 generaciones)")
class ConsanguinidadCalculadoraTest {

    private Map<Long, Progenitores> grafo;

    @BeforeEach
    void setUp() {
        grafo = new HashMap<>();
    }

    /** Hijo de madre x padre; null = desconocido. Un individuo que no está en el grafo es fundador. */
    private void hijo(long id, Long madre, Long padre) {
        grafo.put(id, new Progenitores(madre, padre));
    }

    private double f(long a, long b) {
        return ConsanguinidadCalculadora.evaluar(grafo, a, b).coeficiente();
    }

    // ── Casos de libro ───────────────────────────────────────────────────────

    @Test
    void padreEHija_25() {
        hijo(3, 2L, 1L);
        assertThat(f(1, 3)).isEqualTo(0.25);
        assertThat(f(3, 1)).isEqualTo(0.25);
    }

    @Test
    void hermanosEnteros_25() {
        hijo(3, 2L, 1L);
        hijo(4, 2L, 1L);
        assertThat(f(3, 4)).isEqualTo(0.25);
    }

    @Test
    void medioHermanos_12coma5() {
        hijo(3, 2L, 1L);
        hijo(5, 4L, 1L);
        Resultado r = ConsanguinidadCalculadora.evaluar(grafo, 3, 5);
        assertThat(r.coeficiente()).isEqualTo(0.125);
        assertThat(r.relacion()).isEqualTo("como medio hermanos");
        assertThat(r.veredicto()).isEqualTo(Veredicto.EVITAR);
        assertThat(r.ancestrosComunes()).containsExactly(new AncestroComun(1, 1, 1));
    }

    @Test
    void abueloYNieta_12coma5() {
        hijo(3, 2L, 1L);
        hijo(5, 3L, 4L);
        assertThat(f(1, 5)).isEqualTo(0.125);
    }

    @Test
    void primosHermanos_6coma25() {
        hijo(3, 2L, 1L);
        hijo(4, 2L, 1L);
        hijo(7, 3L, 5L);
        hijo(8, 6L, 4L);
        Resultado r = ConsanguinidadCalculadora.evaluar(grafo, 7, 8);
        assertThat(r.coeficiente()).isEqualTo(0.0625);
        assertThat(r.relacion()).isEqualTo("como primos hermanos");
        // Los abuelos en común, a 2 generaciones de cada lado, del más cercano al más lejano.
        assertThat(r.ancestrosComunes()).containsExactlyInAnyOrder(new AncestroComun(1, 2, 2), new AncestroComun(2, 2, 2));
    }

    @Test
    void sinParentesco_0() {
        hijo(3, 1L, 2L);
        hijo(6, 4L, 5L);
        Resultado r = ConsanguinidadCalculadora.evaluar(grafo, 3, 6);
        assertThat(r.coeficiente()).isZero();
        assertThat(r.relacion()).isEqualTo("sin parentesco conocido");
        assertThat(r.veredicto()).isEqualTo(Veredicto.APTO);
        assertThat(r.ancestrosComunes()).isEmpty();
        assertThat(r.pedigriIncompleto()).isFalse();
        assertThat(r.completitudA().conocidos()).isEqualTo(2);
        assertThat(r.completitudA().posibles()).isEqualTo(126);
    }

    @Test
    void padresDesconocidos_0_conCompletitudBaja() {
        Resultado r = ConsanguinidadCalculadora.evaluar(grafo, 1, 2);
        assertThat(r.coeficiente()).isZero();
        assertThat(r.completitudA().conocidos()).isZero();
        assertThat(r.completitudB().conocidos()).isZero();
        assertThat(r.pedigriIncompleto()).isTrue();

        // Con un solo progenitor conocido ya no es "incompleto", pero la completitud sigue baja.
        hijo(1, 3L, null);
        hijo(2, null, 4L);
        Resultado conUno = ConsanguinidadCalculadora.evaluar(grafo, 1, 2);
        assertThat(conUno.pedigriIncompleto()).isFalse();
        assertThat(conUno.completitudA().conocidos()).isEqualTo(1);
    }

    // ── Consanguinidad de los ancestros, profundidad y fechas ────────────────

    @Test
    void ancestroComunConsanguineo_subeF() {
        // El toro 5 es hijo de hermanos enteros (F = 25 %): sus hijas medio hermanas tienen 12,5 % x 1,25.
        hijo(3, 2L, 1L);
        hijo(4, 2L, 1L);
        hijo(5, 3L, 4L);
        hijo(7, 6L, 5L);
        hijo(9, 8L, 5L);
        assertThat(f(7, 9)).isEqualTo(0.15625);
    }

    /** Línea de padres desde {@code desde} hacia arriba, con ids nuevos, hasta llegar a {@code tope} en n generaciones. */
    private long linea(long desde, int generaciones, long tope, long primerId) {
        long hijo = desde;
        long id = primerId;
        for (int g = 1; g < generaciones; g++) {
            hijo(hijo, null, id);
            hijo = id++;
        }
        hijo(hijo, null, tope);
        return hijo;
    }

    @Test
    void masAllaDeSeisGeneraciones_seIgnora() {
        // A y B comparten un ancestro a 6 generaciones de cada lado: cuenta.
        linea(1, 6, 999, 100);
        linea(2, 6, 999, 200);
        Resultado seis = ConsanguinidadCalculadora.evaluar(grafo, 1, 2);
        assertThat(seis.coeficiente()).isEqualTo(Math.pow(0.5, 13));
        assertThat(seis.ancestrosComunes()).containsExactly(new AncestroComun(999, 6, 6));

        // A 7 generaciones de cada lado: no.
        grafo.clear();
        linea(1, 7, 999, 100);
        linea(2, 7, 999, 200);
        Resultado siete = ConsanguinidadCalculadora.evaluar(grafo, 1, 2);
        assertThat(siete.coeficiente()).isZero();
        assertThat(siete.ancestrosComunes()).isEmpty();
    }

    @Test
    void externosSinFecha_elOrdenEsTopologicoNoPorId() {
        // El toro externo tiene un id más alto que su hija y no tiene fecha: da igual.
        hijo(1, 50L, 900L);
        hijo(900, null, 901L);
        hijo(2, 51L, 901L);
        assertThat(f(900, 1)).isEqualTo(0.25);
        // 1 es nieta de 901 por 900; 2 es hija de 901: tía y sobrina por medio hermano = 1/16.
        assertThat(f(1, 2)).isEqualTo(0.0625);
    }

    @Test
    void elPropioAnimalEsAncestroComun() {
        hijo(3, 2L, 1L);
        assertThat(ConsanguinidadCalculadora.evaluar(grafo, 1, 3).ancestrosComunes())
                .containsExactly(new AncestroComun(1, 0, 1));
    }

    // ── Bandas ───────────────────────────────────────────────────────────────

    @Test
    void bordesDeLasBandas() {
        assertThat(ConsanguinidadCalculadora.veredicto(0.03125 - 1e-9)).isEqualTo(Veredicto.APTO);
        assertThat(ConsanguinidadCalculadora.veredicto(0.03125)).isEqualTo(Veredicto.PRECAUCION);
        assertThat(ConsanguinidadCalculadora.veredicto(0.0625 - 1e-9)).isEqualTo(Veredicto.PRECAUCION);
        assertThat(ConsanguinidadCalculadora.veredicto(0.0625)).isEqualTo(Veredicto.EVITAR);
    }

    @Test
    void bordesDeLasBandas_conPedigriesReales() {
        // Medio primos hermanos (comparten un abuelo): 3,125 % exacto -> Precaución.
        hijo(3, 2L, 1L);
        hijo(5, 4L, 1L);
        hijo(7, 3L, 6L);
        hijo(9, 5L, 8L);
        Resultado r = ConsanguinidadCalculadora.evaluar(grafo, 7, 9);
        assertThat(r.coeficiente()).isEqualTo(0.03125);
        assertThat(r.veredicto()).isEqualTo(Veredicto.PRECAUCION);
        assertThat(r.relacion()).isEqualTo("como medio primos hermanos");
    }

    @Test
    void semillaDeLaDemo() {
        // El pedigrí de DataInitializer (Task 11): los valores de su comentario.
        long patriarca = 1, centinela = 2, faro = 3, trueno = 4, quijote = 5, duquesa = 6, reina = 7, princesa = 8,
                condesa = 9, lola = 10, bonita = 11, perla = 12, negrita = 13, tosca = 14, bravo = 15;
        hijo(faro, null, patriarca);
        hijo(trueno, null, patriarca);
        hijo(reina, duquesa, centinela);
        hijo(princesa, reina, faro);
        hijo(condesa, princesa, null);
        hijo(lola, condesa, trueno);
        hijo(bonita, condesa, quijote);
        hijo(perla, princesa, quijote);
        hijo(negrita, reina, patriarca);
        hijo(tosca, null, trueno);
        hijo(bravo, tosca, centinela);

        assertThat(ConsanguinidadCalculadora.evaluar(grafo, bonita, bravo).veredicto()).isEqualTo(Veredicto.APTO);
        assertThat(f(bonita, bravo)).isEqualTo(1.953125 / 100);
        assertThat(f(perla, bravo)).isEqualTo(3.90625 / 100);
        assertThat(ConsanguinidadCalculadora.evaluar(grafo, perla, bravo).veredicto()).isEqualTo(Veredicto.PRECAUCION);
        assertThat(f(negrita, faro)).isEqualTo(0.125);
        assertThat(f(lola, trueno)).isEqualTo(0.265625);
        Resultado quijoteConLola = ConsanguinidadCalculadora.evaluar(grafo, lola, quijote);
        assertThat(quijoteConLola.coeficiente()).isZero();
        assertThat(quijoteConLola.pedigriIncompleto()).isTrue();
    }
}
