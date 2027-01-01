package dev.vigia.backend.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Pestaña "Centro de mando" del Dashboard (H0043), ya calculada para el establecimiento y, si se pidió, el rodeo.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CentroMandoResponse {

    private AlertasPendientes alertasPendientes;
    private VentanasAbiertas ventanasAbiertas;
    private BajoObservacion bajoObservacion;
    private Cobertura cobertura;
    /**
     * Hasta {@code umbrales.colaMax}, de lo más urgente a lo menos: alertas pendientes y celos confirmados sin
     * inseminar con la ventana abierta.
     */
    private List<ItemCola> cola;
    /** Ventanas abiertas o por abrir: primero las abiertas, cada grupo por tiempo restante. */
    private List<VentanaAlertaResponse> ventanas;
    /** Celos ya confirmados sin inseminación cargada, hasta que cierra su ventana; en el mismo orden. */
    private List<VentanaAlertaResponse> porInseminar;
    private Embudo embudo;
    private Tendencia tendencia;
    private UmbralesDashboardResponse umbrales;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AlertasPendientes {
        private long total;
        /** Celos detectados, sin los anestros (que también llegan con disparador CELO). */
        private long celo;
        private long anestro;
        private long salud;
        private long perimetro;
        private long aislamiento;
        private long abigeato;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class VentanasAbiertas {
        /** De celos pendientes o confirmados sin inseminar. */
        private long total;
        /** Ventanas ya abiertas que cierran en 3 h o menos. */
        private long porVencer;
        /** Celos de los últimos 30 días cuya ventana cerró sin atenderlos o, ya confirmados, sin inseminar. */
        private long perdidasUltimos30Dias;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BajoObservacion {
        /** Animales enfermos o en observación. */
        private long total;
        private long enfermos;
        /** Enfermos y en observación. */
        private List<Long> ids;
    }

    /**
     * Cada animal activo cae en un solo grupo, en este orden: sin caravana, calibrando (si no dejó de transmitir), sin
     * señal, batería baja, ok. De los grupos con algo por resolver van también los ids, para abrir la lista.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Cobertura {
        private long total;
        private long ok;
        private long calibrando;
        private long sinSenial;
        private long bateriaBaja;
        private long sinCaravana;
        /** Monitoreados sobre el total, redondeado. */
        private int porcentaje;
        private List<Long> idsCalibrando;
        private List<Long> idsSinSenial;
        private List<Long> idsBateriaBaja;
        private List<Long> idsSinCaravana;
    }

    /** Una alerta pendiente o un celo confirmado sin inseminar. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ItemCola {
        private AlertaResponse alerta;
        private AnimalResumenResponse animal;
        /** Solo en los celos con ventana de inseminación. */
        private VentanaInseminacionResponse ventana;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Embudo {
        /** Animales activos de 1 año o más. */
        private long totalReproductivos;
        /** Por estado reproductivo actual, en el orden del embudo; {@code SIN_ESTADO} si no tiene. */
        private Map<String, Long> distribucion;
        /** Promedio, redondeado, desde el último parto de las vacas todavía no preñadas. */
        private long diasAbiertosPromedio;
        private long vacasAbiertas;
        private long inseminadasSinDiagnostico;
    }

    /** Alertas generadas por semana ISO (las 8 últimas, la actual al final) y por tipo. Los anestros no cuentan. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Tendencia {
        /** Claves {@code 2026-W45}. */
        private List<String> semanas;
        private List<String> tipos;
        private Map<String, List<Long>> datos;
    }
}
