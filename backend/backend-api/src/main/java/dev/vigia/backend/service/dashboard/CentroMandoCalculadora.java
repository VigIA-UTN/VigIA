package dev.vigia.backend.service.dashboard;

import dev.vigia.backend.dto.AlertaResponse;
import dev.vigia.backend.dto.CentroMandoResponse;
import dev.vigia.backend.dto.CentroMandoResponse.AlertasPendientes;
import dev.vigia.backend.dto.CentroMandoResponse.BajoObservacion;
import dev.vigia.backend.dto.CentroMandoResponse.Cobertura;
import dev.vigia.backend.dto.CentroMandoResponse.Embudo;
import dev.vigia.backend.dto.CentroMandoResponse.ItemCola;
import dev.vigia.backend.dto.CentroMandoResponse.Tendencia;
import dev.vigia.backend.dto.CentroMandoResponse.VentanasAbiertas;
import dev.vigia.backend.dto.UmbralesDashboardResponse;
import dev.vigia.backend.dto.VentanaAlertaResponse;
import dev.vigia.backend.dto.VentanaInseminacionResponse;
import dev.vigia.backend.service.dashboard.DashboardDatos.AlertaGenerada;
import dev.vigia.backend.service.dashboard.DashboardDatos.AnimalDashboard;
import dev.vigia.backend.model.DisparadorAlerta;
import dev.vigia.backend.model.TipoEstadoSalud;
import dev.vigia.backend.model.TipoReproductivo;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Cálculos de la pestaña "Centro de mando" (H0043) sobre datos ya cargados y filtrados por rodeo. No consulta nada ni
 * lee el reloj: recibe "ahora", así los tests fijan cada caso.
 */
public final class CentroMandoCalculadora {

    /** Tipos de la tendencia, en el orden en que se grafican. */
    public static final List<DisparadorAlerta> TIPOS_TENDENCIA = List.of(DisparadorAlerta.CELO,
            DisparadorAlerta.SALUD, DisparadorAlerta.FUERA_DE_PERIMETRO);

    static final int SEMANAS_TENDENCIA = 8;

    static final int DIAS_VENTANAS_PERDIDAS = 30;

    private static final String ACTIVA = "ACTIVA";

    // Grupos de la cola de atención, del más urgente al menos.
    private static final int GRUPO_CELO_ABIERTO = 0;
    private static final int GRUPO_PERIMETRO = 1;
    private static final int GRUPO_RESTO = 2;

    private CentroMandoCalculadora() {
    }

    /** @param confirmados celos confirmados sin intervención, con su ventana en {@code ventanasConfirmados} */
    public static CentroMandoResponse calcular(List<AnimalDashboard> animales, List<AlertaResponse> pendientes,
            Map<Long, VentanaInseminacionResponse> ventanasPorAlerta, List<AlertaResponse> confirmados,
            Map<Long, VentanaInseminacionResponse> ventanasConfirmados, List<AlertaGenerada> generadas,
            UmbralesDashboardResponse umbrales, LocalDateTime ahora) {
        Map<Long, AnimalDashboard> porId = animales.stream()
                .collect(Collectors.toMap(AnimalDashboard::id, Function.identity()));

        List<VentanaAlertaResponse> ventanas = DashboardDatos.ventanas(pendientes, ventanasPorAlerta, porId);
        List<VentanaAlertaResponse> porInseminar = DashboardDatos.ventanas(
                confirmados.stream().filter(a -> faltaInseminar(porId.get(a.getAnimalId()))).toList(),
                ventanasConfirmados, porId);
        // Confirmar el celo no cierra la ventana: sigue contando hasta que se carga la inseminación.
        List<VentanaAlertaResponse> todas = Stream.concat(ventanas.stream(), porInseminar.stream()).toList();
        List<AnimalDashboard> aRevisar = animales.stream()
                .filter(a -> a.estadoSalud() == TipoEstadoSalud.ENFERMO
                        || a.estadoSalud() == TipoEstadoSalud.EN_OBSERVACION)
                .toList();

        return CentroMandoResponse.builder()
                .alertasPendientes(AlertasPendientes.builder()
                        .total(pendientes.size())
                        .celo(pendientes.stream().filter(DashboardDatos::esCeloConVentana).count())
                        .anestro(pendientes.stream().filter(DashboardDatos::esAlertaAnestro).count())
                        .salud(contarTipo(pendientes, DisparadorAlerta.SALUD))
                        .perimetro(contarTipo(pendientes, DisparadorAlerta.FUERA_DE_PERIMETRO))
                        .aislamiento(contarTipo(pendientes, DisparadorAlerta.AISLAMIENTO_SOCIAL))
                        .abigeato(contarTipo(pendientes, DisparadorAlerta.ABIGEATO))
                        .build())
                // La lista trae también las que están por abrir; el indicador cuenta solo las abiertas.
                .ventanasAbiertas(VentanasAbiertas.builder()
                        .total(todas.stream().filter(v -> ACTIVA.equals(v.getVentana().getEstado())).count())
                        .porVencer(DashboardDatos.porVencer(todas, umbrales))
                        .perdidasUltimos30Dias(ventanasPerdidas(generadas, ahora))
                        .build())
                .bajoObservacion(BajoObservacion.builder()
                        .total(aRevisar.size())
                        .enfermos(aRevisar.stream().filter(a -> a.estadoSalud() == TipoEstadoSalud.ENFERMO).count())
                        .ids(aRevisar.stream().map(AnimalDashboard::id).toList())
                        .build())
                .cobertura(cobertura(animales, umbrales, ahora))
                .cola(cola(pendientes, ventanasPorAlerta, porInseminar, porId, umbrales))
                .ventanas(ventanas)
                .porInseminar(porInseminar)
                .embudo(DashboardDatos.embudo(animales, umbrales, ahora))
                .tendencia(tendencia(generadas, ahora))
                .umbrales(umbrales)
                .build();
    }

    /** Un animal del filtro cuya inseminación tampoco se cargó por otro lado (su ficha u otra alerta). */
    private static boolean faltaInseminar(AnimalDashboard animal) {
        return animal != null && animal.estadoReproductivo() != TipoReproductivo.INSEMINADA
                && animal.estadoReproductivo() != TipoReproductivo.GESTANTE;
    }

    // ── Cola de atención ─────────────────────────────────────────────────────

    /**
     * Las alertas pendientes y los celos confirmados que falta inseminar, de lo más urgente a lo menos. De los
     * confirmados, solo los que tienen la ventana abierta: antes no hay nada para hacer. Las caravanas que no transmiten
     * no son alertas: van en la cobertura.
     */
    static List<ItemCola> cola(List<AlertaResponse> pendientes,
            Map<Long, VentanaInseminacionResponse> ventanasPorAlerta, List<VentanaAlertaResponse> porInseminar,
            Map<Long, AnimalDashboard> porId, UmbralesDashboardResponse umbrales) {
        List<ItemCola> items = new ArrayList<>();
        for (AlertaResponse alerta : pendientes) {
            items.add(ItemCola.builder()
                    .alerta(alerta)
                    .animal(DashboardDatos.resumen(porId.get(alerta.getAnimalId())))
                    .ventana(ventanasPorAlerta.get(alerta.getId()))
                    .build());
        }
        porInseminar.stream()
                .filter(v -> ACTIVA.equals(v.getVentana().getEstado()))
                .map(v -> ItemCola.builder().alerta(v.getAlerta()).animal(v.getAnimal()).ventana(v.getVentana())
                        .build())
                .forEach(items::add);

        return items.stream()
                .sorted(POR_URGENCIA)
                .limit(umbrales.getColaMax())
                .toList();
    }

    /**
     * De la más urgente a la menos: primero los celos con la ventana abierta, por tiempo restante; después las salidas
     * de perímetro; después el resto, por severidad. Dentro de cada grupo, la que espera hace más tiempo va antes (un
     * celo con la ventana todavía cerrada no se puede atender: va con el resto).
     */
    static final Comparator<ItemCola> POR_URGENCIA = Comparator
            .comparingInt(CentroMandoCalculadora::grupo)
            .thenComparingLong(item -> grupo(item) == GRUPO_CELO_ABIERTO
                    ? item.getVentana().getTiempoRestanteSegundos() : 0)
            .thenComparingInt(item -> grupo(item) == GRUPO_RESTO ? severidad(item.getAlerta()) : 0)
            .thenComparing(item -> item.getAlerta().getTsGeneracion(),
                    Comparator.nullsLast(Comparator.naturalOrder()));

    private static int grupo(ItemCola item) {
        String tipo = item.getAlerta().getTipo();
        VentanaInseminacionResponse ventana = item.getVentana();
        if (DisparadorAlerta.CELO.name().equals(tipo) && ventana != null && ACTIVA.equals(ventana.getEstado())) {
            return GRUPO_CELO_ABIERTO;
        }
        return DisparadorAlerta.FUERA_DE_PERIMETRO.name().equals(tipo) ? GRUPO_PERIMETRO : GRUPO_RESTO;
    }

    /** ALTA primero; sin severidad cuenta como BAJA. */
    private static int severidad(AlertaResponse alerta) {
        return "ALTA".equals(alerta.getSeveridad()) ? 0 : "MEDIA".equals(alerta.getSeveridad()) ? 1 : 2;
    }

    /** Celos de los últimos 30 días cuya ventana se perdió (los anestros también se archivan, pero sin ventana). */
    static long ventanasPerdidas(List<AlertaGenerada> generadas, LocalDateTime ahora) {
        LocalDateTime desde = ahora.minusDays(DIAS_VENTANAS_PERDIDAS);
        return generadas.stream()
                .filter(g -> g.disparador() == DisparadorAlerta.CELO && !DashboardDatos.esAnestro(g.tipo()))
                .filter(g -> DashboardDatos.ventanaPerdida(g) && !g.tsGeneracion().isBefore(desde))
                .count();
    }

    // ── Cobertura ────────────────────────────────────────────────────────────

    static Cobertura cobertura(List<AnimalDashboard> animales, UmbralesDashboardResponse umbrales,
            LocalDateTime ahora) {
        long ok = 0;
        List<Long> calibrando = new ArrayList<>();
        List<Long> sinSenial = new ArrayList<>();
        List<Long> bateriaBaja = new ArrayList<>();
        List<Long> sinCaravana = new ArrayList<>();
        for (AnimalDashboard a : animales) {
            // Transmitía y dejó de hacerlo: hay que revisarla aunque esté calibrando.
            boolean callada = a.ultimaSenial() != null
                    && DashboardDatos.horasDesde(a.ultimaSenial(), ahora) > umbrales.getHorasSinSenial();
            if (!a.tieneCaravana()) {
                sinCaravana.add(a.id());
            } else if (a.enCalibracion() && !callada) {
                calibrando.add(a.id());
            } else if (a.ultimaSenial() == null || callada) {
                sinSenial.add(a.id());
            } else if (a.bateria() != null && a.bateria() <= umbrales.getBateriaBajaPorcentaje()) {
                bateriaBaja.add(a.id());
            } else {
                ok++;
            }
        }
        int total = animales.size();
        return Cobertura.builder()
                .total(total)
                .ok(ok)
                .calibrando(calibrando.size())
                .sinSenial(sinSenial.size())
                .bateriaBaja(bateriaBaja.size())
                .sinCaravana(sinCaravana.size())
                .idsCalibrando(calibrando)
                .idsSinSenial(sinSenial)
                .idsBateriaBaja(bateriaBaja)
                .idsSinCaravana(sinCaravana)
                .porcentaje(total == 0 ? 0 : (int) Math.round(100.0 * ok / total))
                .build();
    }

    // ── Tendencia ────────────────────────────────────────────────────────────

    /**
     * Desde cuándo hacen falta las alertas generadas: el lunes de la primera de las 8 semanas (cubre también los 30
     * días de las ventanas perdidas).
     */
    public static LocalDateTime inicioTendencia(LocalDateTime ahora) {
        return ahora.toLocalDate().with(DayOfWeek.MONDAY).minusWeeks(SEMANAS_TENDENCIA - 1L).atStartOfDay();
    }

    static Tendencia tendencia(List<AlertaGenerada> generadas, LocalDateTime ahora) {
        List<String> semanas = new ArrayList<>();
        for (int i = SEMANAS_TENDENCIA - 1; i >= 0; i--) {
            semanas.add(semanaIso(ahora.minusWeeks(i)));
        }
        Map<String, List<Long>> datos = new LinkedHashMap<>();
        for (DisparadorAlerta tipo : TIPOS_TENDENCIA) {
            List<Long> porSemana = new ArrayList<>();
            for (String semana : semanas) {
                porSemana.add(generadas.stream()
                        .filter(g -> g.disparador() == tipo && !DashboardDatos.esAnestro(g.tipo()))
                        .filter(g -> semana.equals(semanaIso(g.tsGeneracion())))
                        .count());
            }
            datos.put(tipo.name(), porSemana);
        }
        return Tendencia.builder()
                .semanas(semanas)
                .tipos(TIPOS_TENDENCIA.stream().map(Enum::name).toList())
                .datos(datos)
                .build();
    }

    /** Semana ISO 8601 ({@code 2026-W45}): de lunes a domingo, la 1 es la que tiene el primer jueves del año. */
    static String semanaIso(LocalDateTime momento) {
        return String.format("%d-W%02d", momento.get(IsoFields.WEEK_BASED_YEAR),
                momento.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    }

    // ── Comunes ──────────────────────────────────────────────────────────────

    private static long contarTipo(List<AlertaResponse> alertas, DisparadorAlerta disparador) {
        return alertas.stream().filter(a -> disparador.name().equals(a.getTipo())).count();
    }
}
