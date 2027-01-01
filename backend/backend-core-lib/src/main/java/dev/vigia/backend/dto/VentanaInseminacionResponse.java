package dev.vigia.backend.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VentanaInseminacionResponse {

    private Long tiempoRestanteSegundos;

    private Double porcentajeTranscurrido;

    private Boolean proximaAVencer;

    /** Con cuántas horas o menos hasta el cierre se la da por próxima a vencer. */
    private Integer horasPorVencer;

    private String estado;
}
